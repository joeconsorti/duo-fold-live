package org.duofold.live;

/** Hinge travel required to leave a stationary V2 hold. Endpoints release separately. */
public final class V2Settle {
    private V2Settle() {}
    public static int holdMillis(int configured) { return 1100; }
    public static boolean resume(float parkedAngle, float angle) {
        return Math.abs(angle - parkedAngle) >= 20f;
    }
}
