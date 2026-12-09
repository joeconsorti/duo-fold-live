package org.duofold.live.wallpaperlayer;

/* loaded from: classes3.dex */
public final class HomePhotoPolicy {
    public static long reattachDelay(int failures) {
        if (failures <= 0) {
            return 500L;
        }
        return 500L << Math.min(failures - 1, 2);
    }

    static boolean homeActivity(String pkg,String resolved,String aliasTarget,String topPackage,String topClass) {
        if (resolved == null || topClass == null || !pkg.equals(topPackage)) return false;
        String activity = resolved.startsWith(".") ? pkg + resolved : resolved;
        String target = aliasTarget != null && aliasTarget.startsWith(".") ? pkg + aliasTarget : aliasTarget;
        return topClass.equals(activity) || topClass.equals(target);
    }

    public static boolean accepts(int width, int height, int displayWidth, int displayHeight) {
        return displayWidth > 0 && displayHeight > 0 && width > 0 && height > 0 && width <= displayWidth && height <= displayHeight && ((long) width) * 100 >= ((long) displayWidth) * 90 && ((long) height) * 100 >= ((long) displayHeight) * 80;
    }
}
