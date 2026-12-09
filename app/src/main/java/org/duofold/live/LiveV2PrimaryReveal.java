package org.duofold.live;

/** Validate native view and raster dimensions before posting prepared glass. */
final class LiveV2PrimaryReveal {
    static boolean fits(int nativeWidth, int nativeHeight, int viewWidth, int viewHeight,
                        int actualWidth, int actualHeight, int requestedWidth, int requestedHeight) {
        return nativeWidth > 1 && nativeHeight > 1 && viewWidth == nativeWidth && viewHeight == nativeHeight
                && rasterFits(actualWidth, actualHeight, requestedWidth, requestedHeight);
    }

    static boolean rasterFits(int actualWidth, int actualHeight, int requestedWidth, int requestedHeight) {
        return actualWidth > 1 && actualHeight > 1 && actualWidth == requestedWidth && actualHeight == requestedHeight;
    }

}
