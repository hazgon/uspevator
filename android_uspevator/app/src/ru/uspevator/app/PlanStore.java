package ru.uspevator.app;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONException;
import org.json.JSONArray;

import java.util.Objects;

final class PlanStore {
    static final String PLAN_KEY = "plan", KEEP_SCREEN = "keep_screen", SIGNAL_VOLUME = "signal_volume";
    static final String THEME = "theme", SHADE_TIMER = "shade_timer";
    static final int MAX_JSON_BYTES = 8 * 1024 * 1024;
    static final int DEFAULT_VOLUME = 35;
    private static String cachedRaw;
    private static PlanState cachedPlan;
    private static String undoBefore, undoExpected;
    private static long undoUntil, finishAfter;
    static final String REVISION = "plan_revision";
    private static final String WATCH_RECEIPTS = "watch_receipts";

    private PlanStore() {}

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("uspevator", Context.MODE_PRIVATE);
    }

    static String read(Context context) {
        return preferences(context).getString(PLAN_KEY, null);
    }

    static synchronized PlanState readPlan(Context context) {
        String raw = read(context);
        if (Objects.equals(raw, cachedRaw)) return cachedPlan;
        cachedRaw = raw;
        try {
            cachedPlan = PlanState.parse(raw);
        } catch (JSONException error) {
            cachedPlan = null;
            Log.w("Uspevator", "Saved plan cannot be read", error);
        }
        return cachedPlan;
    }

    static synchronized String compareAndSet(Context context, String expected, String next, boolean finish) {
        if (next == null || next.isEmpty() || next.length() > MAX_JSON_BYTES) return "error";
        SharedPreferences prefs = preferences(context);
        String current = prefs.getString(PLAN_KEY, null);
        if (!Objects.equals(expected, current) || (finish && SystemClock.elapsedRealtime() < finishAfter)) return "conflict";
        try {
            PlanState.parse(next);
            return save(prefs, current, next, finish) ? "ok" : "error";
        } catch (JSONException error) {
            Log.w("Uspevator", "Rejected invalid plan", error);
            return "error";
        }
    }

    static synchronized boolean widgetAction(Context context, String action, String token) {
        SharedPreferences prefs = preferences(context);
        String raw = prefs.getString(PLAN_KEY, null);
        try {
            PlanState state = PlanState.parse(raw);
            if (state == null || !state.token.equals(token)) return false;
            if ("undo".equals(action)) return undoFinish(context, raw);
            boolean finish = "finish".equals(action);
            if (finish && SystemClock.elapsedRealtime() < finishAfter) return false;
            return state.apply(action, System.currentTimeMillis()) && save(prefs, raw, state.serialize(), finish);
        } catch (JSONException | ArithmeticException error) {
            Log.w("Uspevator", "Widget action failed", error);
            return false;
        }
    }

    static synchronized boolean canUndoFinish(String expected) {
        if (undoBefore != null && SystemClock.elapsedRealtime() >= undoUntil) clearUndo();
        return undoBefore != null && Objects.equals(undoExpected, expected);
    }

    static synchronized boolean undoFinish(Context context, String expected) {
        if (!canUndoFinish(expected) || !Objects.equals(read(context), expected)) return false;
        return save(preferences(context), expected, undoBefore, false);
    }

    private static void clearUndo() {
        undoBefore = null;
        undoExpected = null;
        undoUntil = 0;
    }

    private static boolean save(SharedPreferences prefs, String before, String next, boolean finish) {
        return save(prefs, before, next, finish, null);
    }

    static synchronized long undoRemaining(Context context) {
        return canUndoFinish(read(context)) ? Math.max(0, undoUntil - SystemClock.elapsedRealtime()) : 0;
    }

    static synchronized boolean watchReceipt(Context context, String id) throws JSONException {
        if (id.isEmpty()) return false;
        JSONArray receipts = new JSONArray(preferences(context).getString(WATCH_RECEIPTS, "[]"));
        for (int i = 0; i < receipts.length(); i++) if (id.equals(receipts.optString(i))) return true;
        return false;
    }

    static synchronized String fromWatch(Context context, long revision, String token, String action, String id) throws JSONException {
        SharedPreferences prefs = preferences(context);
        if (watchReceipt(context, id)) return "ok";
        PlanState plan = readPlan(context);
        String currentToken = plan == null ? "" : plan.token;
        if (revision != prefs.getLong(REVISION, 0) || !currentToken.equals(token)) return "stale";
        if (plan == null) return "unavailable";
        String before = read(context);
        boolean finish = "finish".equals(action);
        String next;
        if ("undo".equals(action)) {
            if (!canUndoFinish(before)) return "expired";
            next = undoBefore;
        } else {
            if (finish && SystemClock.elapsedRealtime() < finishAfter) return "busy";
            if ("resume".equals(action)) {
                if (!PlanState.PAUSED.equals(plan.phase())) return "stale";
                action = "start";
            } else if ("start".equals(action) && !PlanState.IDLE.equals(plan.phase())) return "stale";
            else if (!("start".equals(action) || finish || "pause".equals(action) || "skip".equals(action) || "repeat".equals(action)))
                return "unavailable";
            // The cached plan is shared with the Android UI. Mutate a private copy.
            PlanState change = PlanState.parse(before);
            if (!change.apply(action, System.currentTimeMillis())) return "unavailable";
            next = change.serialize();
        }
        JSONArray journal = new JSONArray(prefs.getString(WATCH_RECEIPTS, "[]"));
        if (journal.length() >= 24) journal.remove(0);
        return save(prefs, before, next, finish, journal.put(id).toString()) ? "ok" : "error";
    }

    private static boolean save(SharedPreferences prefs, String before, String next, boolean finish, String receipts) {
        long rev = prefs.getLong(REVISION, 0);
        String oldReceipts = prefs.getString(WATCH_RECEIPTS, "[]");
        SharedPreferences.Editor change = prefs.edit().putString(PLAN_KEY, next).putLong(REVISION, rev + 1);
        if (receipts != null) change.putString(WATCH_RECEIPTS, receipts);
        if (!change.commit()) {
            prefs.edit().putString(PLAN_KEY, before).putLong(REVISION, rev).putString(WATCH_RECEIPTS, oldReceipts).commit();
            Log.e("Uspevator", "Could not save plan");
            return false;
        }
        clearUndo();
        if (finish) {
            long now = SystemClock.elapsedRealtime();
            undoBefore = before;
            undoExpected = next;
            undoUntil = now + 8000;
            finishAfter = now + 400;
        }
        return true;
    }
}
