package android.view;

public interface AttachedSurfaceControl {
    SurfaceControl.Transaction buildReparentTransaction(SurfaceControl child);
    default void setTouchableRegion(android.graphics.Region region) {}
}
