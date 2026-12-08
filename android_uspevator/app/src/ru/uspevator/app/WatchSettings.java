package ru.uspevator.app;

import android.app.*;
import android.content.*;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.*;

import com.huawei.wearengine.HiWear;
import com.huawei.wearengine.auth.*;
import com.huawei.wearengine.device.Device;

import java.io.InputStream;
import java.security.interfaces.ECPublicKey;
import java.util.ArrayList;

public final class WatchSettings extends Activity
        implements SharedPreferences.OnSharedPreferenceChangeListener {
    private SharedPreferences prefs;
    private LinearLayout layout;
    private TextView status;
    private EditText identity;
    private String chosen = "";
    private static final int CERT = 91;

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("Успеватор · Huawei Fit 3");
        prefs = PlanStore.preferences(this);
        chosen = prefs.getString(WatchLink.DEVICE, "");
        ScrollView scroll = new ScrollView(this);
        layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int p = (int) (18 * getResources().getDisplayMetrics().density);
        layout.setPadding(p, p, p, p);
        scroll.addView(layout);
        setContentView(scroll);
        label("Связь с Huawei Watch Fit 3").setTextSize(23);
        label(
                "Установите часовое приложение через Watch Assistant. Выберите часы из Huawei"
                        + " Health и укажите публичный ключ сертификата, которым Assistant подписал"
                        + " приложение.");
        button("1. Выбрать часы в Huawei Health", v -> authorize());
        identity = new EditText(this);
        identity.setSingleLine(true);
        identity.setHint("Публичный EC-ключ часов · Base64");
        identity.setText(prefs.getString(WatchLink.KEY, ""));
        layout.addView(identity);
        button(
                "2. Выбрать подписанный APP/HAP или сертификат",
                v -> {
                    Intent i =
                            new Intent(Intent.ACTION_OPEN_DOCUMENT)
                                    .setType("*/*")
                                    .addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(i, CERT);
                });
        button("3. Включить приём команд", v -> enable());
        button(
                "Отключить связь с Успеватором",
                v -> {
                    prefs.edit()
                            .putBoolean(WatchLink.ENABLED, false)
                            .putString(WatchLink.STATUS, "Связь выключена")
                            .apply();
                    TimerService.reconcile(this, true);
                });
        status = label(prefs.getString(WatchLink.STATUS, "Связь выключена"));
        prefs.registerOnSharedPreferenceChangeListener(this);
        if (!hasAppId())
            label(
                    "В этой сборке не указан зарегистрированный App ID Huawei. Wear Engine требует"
                            + " разрешение DEVICE_MANAGER для пакета ru.uspevator.app. Данные ваших"
                            + " планов доступны в обычном режиме.");
    }

    private boolean hasAppId() {
        try {
            Bundle meta =
                    getPackageManager()
                            .getApplicationInfo(
                                    getPackageName(),
                                    android.content.pm.PackageManager.GET_META_DATA)
                            .metaData;
            return meta != null && meta.containsKey("com.huawei.hms.client.appid");
        } catch (Exception e) {
            return false;
        }
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setPadding(0, 12, 0, 12);
        layout.addView(t);
        return t;
    }

    private void button(String text, View.OnClickListener listener) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setOnClickListener(listener);
        layout.addView(b);
    }

    private void report(String text) {
        if (!isFinishing() && !isDestroyed()) status.setText(text);
    }

    private void authorize() {
        try {
            HiWear.getAuthClient(this)
                    .requestPermission(
                            new AuthCallback() {
                                public void onOk(Permission[] values) {
                                    boolean granted = false;
                                    if (values != null)
                                        for (Permission item : values)
                                            if (item != null
                                                    && Permission.DEVICE_MANAGER
                                                            .getName()
                                                            .equals(item.getName())) granted = true;
                                    if (!granted) {
                                        runOnUiThread(
                                                () ->
                                                        report(
                                                                "Доступ к устройствам не"
                                                                        + " предоставлен."));
                                        return;
                                    }
                                    runOnUiThread(() -> selectDevice());
                                }

                                public void onCancel() {
                                    runOnUiThread(() -> report("Запрос отменён."));
                                }
                            },
                            Permission.DEVICE_MANAGER)
                    .addOnFailureListener(e -> report("Huawei Health: " + e.getMessage()));
        } catch (RuntimeException e) {
            report("Wear Engine: " + e.getMessage());
        }
    }

    private void selectDevice() {
        HiWear.getDeviceClient(this)
                .getBondedDevices()
                .addOnSuccessListener(
                        list -> {
                            if (isFinishing() || isDestroyed()) return;
                            ArrayList<Device> online = new ArrayList<>();
                            if (list != null)
                                for (Device d : list) if (d.isConnected()) online.add(d);
                            if (online.isEmpty()) {
                                report("В Huawei Health нет подключённых часов.");
                                return;
                            }
                            String[] names = new String[online.size()];
                            for (int i = 0; i < names.length; i++)
                                names[i] = online.get(i).getName();
                            new AlertDialog.Builder(this)
                                    .setTitle("Подключённые устройства")
                                    .setItems(
                                            names,
                                            (dialog, n) -> {
                                                chosen = online.get(n).getUuid();
                                                report("Выбрано устройство " + names[n]);
                                            })
                                    .show();
                        })
                .addOnFailureListener(e -> report("Список устройств: " + e.getMessage()));
    }

    private void enable() {
        if (chosen == null || chosen.isEmpty()) {
            report("Сначала выберите часы.");
            return;
        }
        String key = identity.getText().toString().trim().replace(WatchLink.BUNDLE + "_", "");
        try {
            byte[] raw = Base64.decode(key, Base64.DEFAULT);
            if (raw.length != 65 || raw[0] != 4) throw new IllegalArgumentException();
            key = Base64.encodeToString(raw, Base64.NO_WRAP);
        } catch (IllegalArgumentException e) {
            report("Ожидается публичная точка EC P-256. Можно выбрать файл сертификата.");
            return;
        }
        prefs.edit()
                .putString(WatchLink.KEY, key)
                .putString(WatchLink.DEVICE, chosen)
                .putBoolean(WatchLink.ENABLED, true)
                .putString(WatchLink.STATUS, "Подключение…")
                .apply();
        TimerService.reconcile(this, true);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CERT || result != RESULT_OK || data == null || data.getData() == null)
            return;
        android.net.Uri uri = data.getData();
        report("Читаем публичный сертификат…");
        new Thread(
                        () -> {
                            try (InputStream in = getContentResolver().openInputStream(uri)) {
                                ECPublicKey ec = WatchCertificate.read(in);
                                byte[] point = new byte[65];
                                point[0] = 4;
                                coordinate(ec.getW().getAffineX().toByteArray(), point, 1);
                                coordinate(ec.getW().getAffineY().toByteArray(), point, 33);
                                String value = Base64.encodeToString(point, Base64.NO_WRAP);
                                runOnUiThread(
                                        () -> {
                                            if (!isFinishing() && !isDestroyed()) {
                                                identity.setText(value);
                                                report("Публичный ключ считан.");
                                            }
                                        });
                            } catch (Exception e) {
                                runOnUiThread(
                                        () ->
                                                report(
                                                        "Не удалось прочитать сертификат: "
                                                                + e.getMessage()));
                            }
                        },
                        "watch-certificate")
                .start();
    }

    private static void coordinate(byte[] value, byte[] to, int offset) {
        int n = Math.min(32, value.length);
        System.arraycopy(value, value.length - n, to, offset + 32 - n, n);
    }

    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
        if (WatchLink.STATUS.equals(key)) report(p.getString(key, ""));
    }

    @Override
    protected void onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this);
        super.onDestroy();
    }
}
