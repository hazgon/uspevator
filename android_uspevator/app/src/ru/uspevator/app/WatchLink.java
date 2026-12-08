package ru.uspevator.app;

import android.app.*;
import android.content.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import com.huawei.wearengine.HiWear;
import com.huawei.wearengine.device.Device;
import com.huawei.wearengine.p2p.*;

import org.json.*;

import java.nio.charset.StandardCharsets;

final class WatchLink implements SharedPreferences.OnSharedPreferenceChangeListener {
    static final String ENABLED = "fit3_enabled",
            DEVICE = "fit3_device",
            STATUS = "fit3_status";
    static final String AMBIGUOUS = "Подключено несколько Watch Fit 3. Откройте настройки часов в Успеваторе.";
    static final String BUNDLE = "su.abashkin.uspevator";
    static final String FORM = "fit3_form", FORM_TOKEN = "fit3_form_token";
    private static final int FORM_ID = 44;
    private final Context context;
    private boolean closed;
    private boolean started;
    private SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private P2pClient client;
    private Device device;
    private Receiver receiver;
    private String session = "";
    private long sequence, lastHello;
    private int generation;
    private final Runnable reconnect = this::connect;
    private final Runnable statusPush = () -> sendState("", "");

    static void takeForm(MainActivity activity) {
        SharedPreferences p = PlanStore.preferences(activity);
        String action = p.getString(FORM, "");
        if (action.isEmpty()) return;
        String token = p.getString(FORM_TOKEN, "");
        p.edit().remove(FORM).remove(FORM_TOKEN).apply();
        activity.getSystemService(NotificationManager.class).cancel(FORM_ID);
        PlanState plan = PlanStore.readPlan(activity);
        if ((plan == null ? "" : plan.token).equals(token)) activity.queueWatchForm(action, token);
    }

    WatchLink(Context context) {
        this.context = context;
        prefs = PlanStore.preferences(context);
        prefs.registerOnSharedPreferenceChangeListener(this);
    }

    static boolean available() {
        return !WearBuild.PEER_KEY.isEmpty();
    }

    static boolean enabled(Context context) {
        return available() && PlanStore.preferences(context).getBoolean(ENABLED, false);
    }

    void reconcile() {
        if (started || !enabled(context)) return;
        started = true;
        connect();
    }

    private Notification notification(String title, PendingIntent open) {
        return new Notification.Builder(context, PlanNotification.CHANNEL)
                .setSmallIcon(R.drawable.notification_icon)
                .setContentTitle("Успеватор · Fit 3")
                .setContentText(title)
                .setOnlyAlertOnce(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setContentIntent(open)
                .build();
    }

    private void status(String msg) {
        if (!msg.equals(prefs.getString(STATUS, ""))) prefs.edit().putString(STATUS, msg).apply();
    }

    private void retry(int g, String reason) {
        if (closed || g != generation) return;
        status(reason);
        ui.removeCallbacks(reconnect);
        ui.postDelayed(reconnect, 20000);
    }

    private void detach() {
        ui.removeCallbacks(reconnect);
        if (client != null && receiver != null) {
            try {
                client.unregisterReceiver(receiver);
            } catch (RuntimeException ignored) {
            }
        }
        device = null;
        client = null;
        receiver = null;
        session = "";
    }

    private void connect() {
        detach();
        int g = ++generation;
        try {
            HiWear.getDeviceClient(context)
                    .getBondedDevices()
                    .addOnSuccessListener(
                            list -> {
                                if (g != generation || closed) return;
                                java.util.ArrayList<Device> fits = new java.util.ArrayList<>();
                                if (list != null) {
                                    for (Device d : list) {
                                        if (d != null && d.isConnected() && isFit3(d)) fits.add(d);
                                    }
                                }
                                if (fits.isEmpty()) {
                                    retry(g, "Ждём подключения Watch Fit 3 в Huawei Health");
                                    return;
                                }
                                String preferred = prefs.getString(DEVICE, "");
                                for (Device d : fits) {
                                    if (preferred.equals(d.getUuid())) {
                                        register(d, g);
                                        return;
                                    }
                                }
                                if (fits.size() == 1) {
                                    prefs.edit().putString(DEVICE, fits.get(0).getUuid()).apply();
                                    return;
                                }
                                retry(g, AMBIGUOUS);
                            })
                    .addOnFailureListener(e -> retry(g, "Не удалось связаться с Huawei Health. Повторим автоматически."));
        } catch (RuntimeException e) {
            retry(g, "Huawei Health пока недоступен. Повторим автоматически.");
        }
    }

    static boolean isFit3(Device device) {
        String name = ((device.getName() + " " + device.getModel()).toUpperCase(java.util.Locale.ROOT))
                .replace("-", "").replace("_", "").replace(" ", "");
        return name.contains("FIT3") || name.contains("SLOB09") || name.contains("SLOB19");
    }

    private void register(Device d, int g) {
        try {
            device = d;
            client = HiWear.getP2pClient(context);
            client.setPeerPkgName(BUNDLE);
            client.setPeerFingerPrint(BUNDLE + "_" + WearBuild.PEER_KEY);
            receiver =
                    message -> {
                        if (message == null) return;
                        byte[] bytes = message.getData();
                        if (bytes != null && bytes.length <= WatchProtocol.LIMIT)
                            ui.post(
                                    () -> {
                                        if (g == generation && !closed) receive(bytes);
                                    });
                    };
            client.registerReceiver(d, receiver)
                    .addOnSuccessListener(
                            n -> {
                                if (g == generation && !closed) {
                                    status("Приём включён. Откройте Успеватор на часах.");
                                    // Rebind after a Health/service disconnect that supplies no
                                    // callback.
                                    ui.removeCallbacks(reconnect);
                                    ui.postDelayed(reconnect, 90000);
                                }
                            })
                    .addOnFailureListener(
                            e -> retry(g, "Часы пока не ответили. Повторим автоматически."));
        } catch (RuntimeException e) {
            retry(g, "Не удалось подключиться к часам. Повторим автоматически.");
        }
    }

    private void receive(byte[] data) {
        try {
            JSONObject in = new JSONObject(new String(data, StandardCharsets.UTF_8));
            String kind = in.optString("type"),
                    sid = in.optString("session"),
                    id = in.optString("id");
            if (in.optInt("v") != 1 || !WatchProtocol.id(sid)) return;
            if ("get".equals(kind)) {
                session = sid;
                lastHello = SystemClock.elapsedRealtime();
                ui.removeCallbacks(reconnect);
                ui.postDelayed(reconnect, 90000);
                status("На связи · " + device.getName());
                sendState(
                        id,
                        WatchProtocol.id(id)
                                ? (PlanStore.watchReceipt(context, id) ? "ok" : "unknown")
                                : "");
                return;
            }
            if (!"cmd".equals(kind)
                    || !WatchProtocol.id(id)
                    || !sid.equals(session)
                    || SystemClock.elapsedRealtime() - lastHello > 25000) return;
            String action = in.optString("action"), token = in.optString("token");
            String result;
            synchronized (PlanStore.class) {
                if ("add".equals(action)
                        || "choose-template".equals(action)
                        || "new-plan".equals(action)
                        || "remaining".equals(action)) {
                    PlanState p = PlanStore.readPlan(context);
                    if (in.getLong("rev") != prefs.getLong(PlanStore.REVISION, 0)
                            || !(p == null ? "" : p.token).equals(token)) result = "stale";
                    else if (!WatchProtocol.formAllowed(
                            action,
                            p == null
                                    ? new PlanState.Snapshot()
                                    : p.snapshot(System.currentTimeMillis())))
                        result = "unavailable";
                    else {
                        Notification n =
                                notification(
                                        "Откройте приложение, чтобы продолжить",
                                        PlanWidget.open(context, FORM_ID, action, token));
                        if (PlanNotification.permissionGranted(context))
                            context.getSystemService(NotificationManager.class).notify(FORM_ID, n);
                        prefs.edit().putString(FORM, action).putString(FORM_TOKEN, token).apply();
                        result = "phone";
                    }
                } else result = PlanStore.fromWatch(context, in.getLong("rev"), token, action, id);
            }
            if ("ok".equals(result)) {
                PlanWidget.updateAll(context);
                TimerService.reconcile(context, true);
            }
            sendState(id, result);
        } catch (JSONException | RuntimeException e) {
            Log.w("UspevatorFit", "Invalid watch command", e);
        }
    }

    private void sendState(String ack, String result) {
        if (client == null
                || device == null
                || session.isEmpty()
                || SystemClock.elapsedRealtime() - lastHello > 25000) return;
        try {
            sequence = Math.max(sequence + 1, SystemClock.elapsedRealtime());
            byte[] data = WatchProtocol.snapshot(context, session, sequence, ack, result);
            int g = generation;
            client.send(
                            device,
                            new Message.Builder().setPayload(data).build(),
                            new SendCallback() {
                                public void onSendProgress(long progress) {}

                                public void onSendResult(int code) {
                                    if (code != 207)
                                        ui.post(
                                                () -> {
                                                    if (g == generation)
                                                        status("Не удалось доставить ответ на часы");
                                                });
                                }
                            })
                    .addOnFailureListener(
                            e -> {
                                if (g == generation) status("Часы не получили ответ");
                            });
        } catch (JSONException | RuntimeException e) {
            status("Часы не получили ответ");
        }
    }

    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (DEVICE.equals(key) && started && !closed) {
            ui.post(() -> { if (!closed) connect(); });
        } else if (PlanStore.PLAN_KEY.equals(key)) {
            ui.removeCallbacks(statusPush);
            ui.post(statusPush);
        }
    }

    void close() {
        closed = true;
        generation++;
        detach();
        ui.removeCallbacksAndMessages(null);
        prefs.unregisterOnSharedPreferenceChangeListener(this);
    }
}
