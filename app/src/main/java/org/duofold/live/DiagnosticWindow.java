package org.duofold.live;

import android.os.SystemClock;

/** Monotonic expiry shared with the reader over its existing Binder poll. Never persisted. */
public final class DiagnosticWindow {
    private static volatile long until;
    private DiagnosticWindow() {}
    public static void setDeadline(long elapsed) { until = elapsed; }
    public static long deadline() { return until; }
    public static boolean active() {
        long end = until;
        return end > 0 && SystemClock.elapsedRealtime() < end;
    }
}
