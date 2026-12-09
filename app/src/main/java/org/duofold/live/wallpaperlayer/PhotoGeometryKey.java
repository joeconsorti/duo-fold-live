package org.duofold.live.wallpaperlayer;

/* loaded from: classes3.dex */
final class PhotoGeometryKey {
    final int height;
    final Object parent;
    final Object photo;
    final String physical;
    final int rotation;
    final int stack;
    final int width;

    PhotoGeometryKey(Object parent, Object photo, String physical, int width, int height, int rotation, int stack) {
        this.parent = parent;
        this.photo = photo;
        this.physical = physical;
        this.width = width;
        this.height = height;
        this.rotation = rotation;
        this.stack = stack;
    }

    boolean matches(Object parent, Object photo, String physical, int width, int height, int rotation, int stack) {
        return this.parent == parent && this.photo == photo && this.physical.equals(physical) &&
                this.width == width && this.height == height && this.rotation == rotation && this.stack == stack;
    }
}
