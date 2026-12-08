package android.os;

public class SystemClock {
    public static long ms = 100000;

    public static long elapsedRealtime() {
        return ms;
    }
}
