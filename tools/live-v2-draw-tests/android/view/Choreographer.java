package android.view;

import java.util.LinkedHashSet;
import java.util.Set;

public class Choreographer {
    public interface FrameCallback { void doFrame(long frameTimeNanos); }
    private static final Choreographer instance=new Choreographer();
    private final Set<FrameCallback> pending=new LinkedHashSet<>();
    public static Choreographer getInstance() { return instance; }
    public void postFrameCallback(FrameCallback cb) { pending.add(cb); }
    public void removeFrameCallback(FrameCallback cb) { pending.remove(cb); }
    public void tick(long now) {
        var frame=Set.copyOf(pending);
        pending.clear();
        frame.forEach(cb -> cb.doFrame(now));
    }
}
