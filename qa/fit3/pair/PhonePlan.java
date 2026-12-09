package ru.uspevator.app;

import android.content.Context;
import org.json.JSONObject;

public final class PhonePlan implements WatchSession.Events {
    private final Context context = new Context();
    private final WatchSession session = new WatchSession(context, this);
    private int changes;

    public PhonePlan(String initial) {
        if (!"ok".equals(PlanStore.compareAndSet(context, null, initial, false))) throw new AssertionError();
    }
    public void onWatchContact() {}
    public void onPlanChanged() { changes++; }
    public void openPhoneForm(String action, String token) {}
    public byte[] receive(byte[] payload) throws Exception { return session.receive(payload); }
    public void disconnect() { session.disconnect(); }
    public byte[] pauseOnPhone() throws Exception {
        if (!PlanStore.widgetAction(context, "pause", PlanStore.readPlan(context).token)) throw new AssertionError();
        return session.current();
    }
    public JSONObject persisted() throws Exception {
        PlanState.Snapshot s = PlanStore.readPlan(context).snapshot(System.currentTimeMillis());
        return new JSONObject().put("phase", s.phase).put("completed", s.completed).put("task", s.task)
                .put("changes", changes).put("archived", new JSONObject(PlanStore.read(context)).getJSONArray("pastRuns").length());
    }
}
