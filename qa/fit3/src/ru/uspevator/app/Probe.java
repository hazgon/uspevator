package ru.uspevator.app;

import android.content.Context;
import android.os.SystemClock;

import org.json.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;

public class Probe {
    static int count;

    static void ck(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        count++;
    }

    static String id = "request-1";
    static Context c = new Context();

    static JSONObject snapshot() throws Exception {
        byte[] b = WatchProtocol.snapshot(c, "watch-1", 1500, id, "ok");
        ck(b.length <= 1024, "packet fits");
        return new JSONObject(new String(b, StandardCharsets.UTF_8));
    }

    static String run(String a, String id) throws Exception {
        JSONObject s = snapshot();
        return PlanStore.fromWatch(c, s.getLong("rev"), s.getString("token"), a, id);
    }

    static JSONObject raw() throws Exception {
        return new JSONObject(PlanStore.read(c));
    }

    public static void main(String[] args) throws Exception {
        String original = Files.readString(Path.of(args[0]));
        ck(!snapshot().getBoolean("has"), "installed without plan");
        ck("ok".equals(PlanStore.compareAndSet(c, null, original, false)), "old plan migration");
        JSONObject draft = snapshot();
        ck("ok".equals(run("start", id)), "start from watch");
        long rev = snapshot().getLong("rev");
        ck(
                "ok"
                                .equals(
                                        PlanStore.fromWatch(
                                                c,
                                                draft.getLong("rev"),
                                                draft.getString("token"),
                                                "start",
                                                id))
                        && snapshot().getLong("rev") == rev,
                "replayed start");
        ck(
                "stale"
                        .equals(
                                PlanStore.fromWatch(
                                        c,
                                        draft.getLong("rev"),
                                        draft.getString("token"),
                                        "start",
                                        "different")),
                "stale draft");
        ck("ok".equals(run("pause", "p")), "pause");
        ck("ok".equals(run("skip", "s")), "skip on pause");
        ck(
                "paused".equals(snapshot().getString("phase"))
                        && raw().getJSONArray("tasks")
                                .getJSONObject(1)
                                .getString("id")
                                .equals("first"),
                "deferred to tail");
        ck("ok".equals(run("resume", "r")), "resume");
        ck("ok".equals(run("finish", "f1")), "finish current");
        ck(snapshot().getLong("undo") == 8000, "undo 8s");
        ck("ok".equals(run("undo", "undo")), "undo current");
        ck("busy".equals(run("finish", "too-fast")), "400ms guard");
        SystemClock.ms += 410;
        ck("ok".equals(run("finish", "f2")), "finish again");
        SystemClock.ms += 410;
        ck("ok".equals(run("finish", "f3")), "end plan");
        JSONObject finished = raw(), done = snapshot();
        ck("done".equals(done.getString("phase")), "done");
        ck("unavailable".equals(run("sound", "mute")), "watch cannot mute phone");
        ck("ok".equals(run("repeat", "repeat")), "repeat");
        ck(
                "ok"
                        .equals(
                                PlanStore.fromWatch(
                                        c,
                                        done.getLong("rev"),
                                        done.getString("token"),
                                        "repeat",
                                        "repeat")),
                "duplicate repeat");
        JSONObject repeated = raw();
        ck(
                "idle".equals(snapshot().getString("phase"))
                        && repeated.getJSONArray("pastRuns").length() == 1,
                "only one archive");
        ck(
                repeated.getJSONObject("settings").getBoolean("sound") == false
                        && repeated.getJSONArray("templates").length() == 1,
                "phone prefs and templates");
        Files.writeString(Path.of(args[1]), finished.toString());
        Files.writeString(Path.of(args[2]), repeated.toString());
        ck(
                "stale"
                        .equals(
                                PlanStore.fromWatch(
                                        c,
                                        done.getLong("rev"),
                                        done.getString("token"),
                                        "start",
                                        "old-start")),
                "prior run rejected");
        ck("ok".equals(run("start", "run-2")), "new run from wrist");
        System.out.println("PASS " + count + " native phone protocol checks");
    }
}
