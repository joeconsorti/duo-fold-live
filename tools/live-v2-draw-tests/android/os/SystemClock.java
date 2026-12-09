package android.os;
public class SystemClock {
    public static long now = 1000, nanos;
    public static long elapsedRealtime() { return now; }
    public static long elapsedRealtimeNanos() { return nanos; }
}
