package android.os;
/** The fake clock: it moves only when a step moves it. */
public final class SystemClock {
    public static long elapsedRealtime() { return fake.Device.now.clock; }
    public static long uptimeMillis() { return fake.Device.now.clock; }
}
