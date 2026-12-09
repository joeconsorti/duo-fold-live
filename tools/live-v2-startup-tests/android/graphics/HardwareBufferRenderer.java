package android.graphics;

import android.hardware.HardwareBuffer;
import android.hardware.SyncFence;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

// The test independently releases the GPU callback and the compositor callbacks.
public class HardwareBufferRenderer {
    public static final BlockingQueue<Runnable> draws = new LinkedBlockingQueue<>();
    public static volatile SyncFence nextFence;
    public static final Map<HardwareBuffer,Bitmap> pixels = new ConcurrentHashMap<>();
    private final HardwareBuffer target;
    private RenderNode node;
    public HardwareBufferRenderer(HardwareBuffer target) { this.target = target; }
    public void setContentRoot(RenderNode node) { this.node = node; }
    public RenderRequest obtainRenderRequest() { return new RenderRequest(); }
    public class RenderRequest {
        public RenderRequest setColorSpace(ColorSpace space) { return this; }
        public void draw(Executor executor, Consumer<RenderResult> consumer) {
            if (node.canvas.drawn == null) throw new AssertionError("no source bitmap recorded");
            draws.add(() -> {
                pixels.put(target, node.canvas.drawn);
                executor.execute(() -> consumer.accept(new RenderResult()));
            });
        }
    }
    public static class RenderResult {
        public static final int SUCCESS = 0;
        public SyncFence getFence() { SyncFence fence=nextFence; nextFence=null; return fence==null?new SyncFence(true):fence; }
        public int getStatus() { return SUCCESS; }
    }
    public void close() { pixels.remove(target); }
}
