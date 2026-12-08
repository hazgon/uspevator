package ru.uspevator.app;

import android.content.Context;

import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;

final class WatchProtocol {
    static final int LIMIT = 1024;

    private WatchProtocol() {}

    static boolean id(String value) {
        return value != null && value.matches("[a-zA-Z0-9_-]{1,48}");
    }

    static boolean formAllowed(String action, PlanState.Snapshot s) {
        if ("new-plan".equals(action)) return PlanState.DONE.equals(s.phase);
        if ("add".equals(action) || "choose-template".equals(action))
            return PlanState.IDLE.equals(s.phase) && !s.hasPlan;
        return "remaining".equals(action) && s.clock != null && s.clock.guarded <= 0;
    }

    // One lock for the values and the revision used by compare-and-set.
    static byte[] snapshot(
            Context context, String session, long sequence, String ack, String result)
            throws JSONException {
        synchronized (PlanStore.class) {
            long now = System.currentTimeMillis();
            PlanState p = PlanStore.readPlan(context);
            PlanState.Snapshot s = p == null ? new PlanState.Snapshot() : p.snapshot(now);
            JSONObject out =
                    new JSONObject()
                            .put("v", 1)
                            .put("session", session)
                            .put("n", sequence)
                            .put(
                                    "rev",
                                    PlanStore.preferences(context).getLong(PlanStore.REVISION, 0))
                            .put("token", p == null ? "" : p.token)
                            .put("ack", ack)
                            .put("result", result)
                            .put("phase", s.phase)
                            .put("has", s.hasPlan)
                            .put("i", s.completed)
                            .put("total", s.total)
                            .put("risk", s.risk)
                            .put("pos", Math.round(s.riskPosition))
                            .put("promise", s.promise)
                            .put("forecast", s.forecast)
                            .put("end", s.finishedAt)
                            .put("undo", PlanStore.undoRemaining(context))
                            .put("at", now);
            if (s.clock != null) {
                out.put("o", s.clock.optimistic)
                        .put("g", s.clock.guarded)
                        .put("k", PlanState.fingerprint(s.clock.key).substring(0, 20));
            }
            // Bound the final UTF-8 envelope, including JSON escaping and supplementary characters.
            append(out, "title", s.task, 68);
            append(out, "next", s.next, 50);
            append(out, "step", s.step, 54);
            byte[] data = out.toString().getBytes(StandardCharsets.UTF_8);
            if (data.length > LIMIT) throw new JSONException("Watch packet exceeds 1 KiB");
            return data;
        }
    }

    private static void append(JSONObject out, String key, String value, int limit)
            throws JSONException {
        int count = Math.min(limit, value.codePointCount(0, value.length()));
        for (; count >= 0; count--) {
            int end = value.offsetByCodePoints(0, count);
            out.put(
                    key,
                    value.substring(0, end) + (end == value.length() || count == 0 ? "" : "…"));
            if (out.toString().getBytes(StandardCharsets.UTF_8).length <= LIMIT) return;
        }
        out.remove(key);
    }
}
