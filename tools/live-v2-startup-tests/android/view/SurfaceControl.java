package android.view;

import android.graphics.Bitmap;
import android.graphics.HardwareBufferRenderer;
import android.hardware.HardwareBuffer;
import android.hardware.SyncFence;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Executor;
import java.util.ArrayList;
import java.util.List;

public class SurfaceControl {
    public static volatile SurfaceControl latest;
    public int width, height, z;
    public float alpha=1f;
    public volatile boolean visible, released;
    public volatile boolean fenced;
    public static final BlockingQueue<Runnable> commits = new LinkedBlockingQueue<>();
    public volatile SurfaceControl parent;
    public volatile Bitmap posted;

    public void release() { released = true; }

    public static class Builder {
        private final SurfaceControl layer = new SurfaceControl();
        public Builder setName(String name) { return this; }
        public Builder setBufferSize(int w, int h) { layer.width = w; layer.height = h; return this; }
        public Builder setFormat(int format) { return this; }
        public Builder setHidden(boolean hidden) { layer.visible = !hidden; return this; }
        public SurfaceControl build() { latest = layer; return layer; }
    }

    public interface TransactionCommittedListener { void onTransactionCommitted(); }

    public static class Transaction implements java.io.Closeable {
        private final List<Runnable> writes = new ArrayList<>();
        public Transaction setAlpha(SurfaceControl layer, float alpha) {
            writes.add(() -> layer.alpha=alpha);
            return this;
        }
        public Transaction setLayer(SurfaceControl layer, int z) {
            writes.add(() -> layer.z = z);
            return this;
        }
        public Transaction reparent(SurfaceControl layer, SurfaceControl parent) {
            writes.add(() -> layer.parent = parent);
            return this;
        }
        public Transaction setVisibility(SurfaceControl layer, boolean visible) {
            writes.add(() -> layer.visible = visible);
            return this;
        }
        private Runnable callback;
        public Transaction addTransactionCommittedListener(Executor executor, TransactionCommittedListener listener) {
            callback = () -> executor.execute(listener::onTransactionCommitted);
            return this;
        }
        public Transaction setBuffer(SurfaceControl layer, HardwareBuffer buffer, SyncFence fence) {
            if (buffer == null || buffer.closed || fence == null || fence.closed)
                throw new AssertionError("live buffer and GPU fence required");
            writes.add(() -> { layer.posted = HardwareBufferRenderer.pixels.get(buffer); layer.fenced = true; });
            return this;
        }
        public Transaction setBuffer(SurfaceControl layer, HardwareBuffer buffer) {
            if (buffer != null) throw new AssertionError("an acquire fence is required for startup");
            writes.add(() -> layer.posted = null);
            return this;
        }
        public Transaction setDataSpace(SurfaceControl layer, int space) { return this; }
        public void apply() {
            writes.forEach(Runnable::run);
            if (callback != null) commits.add(callback);
        }
        public void close() {}
    }
}
