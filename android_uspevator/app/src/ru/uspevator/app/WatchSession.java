package ru.uspevator.app;

import android.content.Context;
import android.os.SystemClock;
import org.json.JSONException;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;

/** One watch conversation on an authenticated transport. Called on the Android main looper. */
final class WatchSession {
    interface Events {
        void onWatchContact();
        void onPlanChanged();
        void openPhoneForm(String action, String token);
    }

    private final Context context;
    private final Events events;
    private String session = "";
    private long sequence, lastHello;

    WatchSession(Context context, Events events) {
        this.context = context;
        this.events = events;
    }

    void disconnect() {
        session = "";
    }

    byte[] current() throws JSONException {
        return reply("", "");
    }

    private boolean active() {
        return !session.isEmpty() && SystemClock.elapsedRealtime() - lastHello <= 25000;
    }

    private byte[] reply(String ack, String result) throws JSONException {
        if (!active()) return null;
        sequence = Math.max(sequence + 1, SystemClock.elapsedRealtime());
        return WatchProtocol.snapshot(context, session, sequence, ack, result);
    }

    byte[] receive(byte[] data) throws JSONException {
        if (data == null || data.length > WatchProtocol.LIMIT) return null;
        JSONObject in = new JSONObject(new String(data, StandardCharsets.UTF_8));
        String kind = in.optString("type"), sid = in.optString("session"), id = in.optString("id");
        if (in.optInt("v") != 1 || !WatchProtocol.id(sid)) return null;
        if ("get".equals(kind)) {
            if (!id.isEmpty() && !WatchProtocol.id(id)) return null;
            session = sid;
            lastHello = SystemClock.elapsedRealtime();
            events.onWatchContact();
            return reply(id, id.isEmpty() ? "" : (PlanStore.watchReceipt(context, id) ? "ok" : "unknown"));
        }
        if (!"cmd".equals(kind) || !WatchProtocol.id(id) || !sid.equals(session) || !active())
            return null;
        String action = in.optString("action"), token = in.optString("token");
        long revision = in.getLong("rev");
        String result;
        if ("add".equals(action) || "choose-template".equals(action)
                || "new-plan".equals(action) || "remaining".equals(action)) {
            synchronized (PlanStore.class) {
                PlanState plan = PlanStore.readPlan(context);
                if (revision != PlanStore.preferences(context).getLong(PlanStore.REVISION, 0)
                        || !(plan == null ? "" : plan.token).equals(token)) result = "stale";
                else if (!WatchProtocol.formAllowed(action, plan == null
                        ? new PlanState.Snapshot() : plan.snapshot(System.currentTimeMillis())))
                    result = "unavailable";
                else {
                    events.openPhoneForm(action, token);
                    result = "phone";
                }
            }
        } else {
            result = PlanStore.fromWatch(context, revision, token, action, id);
            if ("ok".equals(result)) events.onPlanChanged();
        }
        return reply(id, result);
    }
}
