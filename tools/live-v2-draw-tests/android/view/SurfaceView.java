package android.view;

import android.content.Context;
import android.graphics.Canvas;

// Buffer submission and compositor callbacks advance independently in the replay.
public class SurfaceView extends View {
    public boolean secure;
    public boolean touchThrough;
    private final AttachedSurfaceControl root=new AttachedSurfaceControl() {
        public SurfaceControl.Transaction buildReparentTransaction(SurfaceControl child) { return null; }
        public void setTouchableRegion(android.graphics.Region region) { touchThrough=region.isEmpty(); }
    };
    public final Queue holder=new Queue();
    private SurfaceControl.Transaction next;
    public SurfaceView(Context context) { super(context); }
    public void setSecure(boolean secure) { this.secure=secure; }
    public AttachedSurfaceControl getRootSurfaceControl() { return attached?root:null; }
    public void setZOrderOnTop(boolean top) {}
    public void setSurfaceLifecycle(int mode) {}
    public SurfaceHolder getHolder() { return holder; }
    public void applyTransactionToFrame(SurfaceControl.Transaction transaction) {
        if (next!=null) throw new AssertionError("callback already armed");
        next=transaction;
    }
    public final class Queue implements SurfaceHolder {
        private Callback callback;
        public int width,height,format,posts;
        public boolean rejectPost;
        public Canvas last;
        public void addCallback(Callback cb) { callback=cb; }
        public void removeCallback(Callback cb) { if (callback==cb) callback=null; }
        public void setFormat(int value) { format=value; }
        public void setFixedSize(int w,int h) { width=w; height=h; }
        public void create() { callback.surfaceCreated(this); callback.surfaceChanged(this,format,width,height); }
        public void destroy() { if (callback!=null) callback.surfaceDestroyed(this); }
        public Canvas lockHardwareCanvas() { return new Canvas(width,height); }
        public void unlockCanvasAndPost(Canvas canvas) {
            if (rejectPost) throw new IllegalStateException("lost producer");
            last=canvas;
            posts++;
            if (next!=null) { next.apply(); next=null; }
        }
    }
}
