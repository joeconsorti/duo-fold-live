package android.os;

import java.util.Map;
import java.util.concurrent.BlockingDeque;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingDeque;

public class Handler {
    public Handler() {}
    public Handler(Looper looper) {}
    public static final BlockingDeque<Runnable> ui = new LinkedBlockingDeque<>();
    public static final Map<Runnable,Long> deadlines = new ConcurrentHashMap<>();
    public static Handler createAsync(Looper looper) { return new Handler(); }
    public boolean post(Runnable work) { return ui.offer(work); }
    public boolean postAtFrontOfQueue(Runnable work) { return ui.offerFirst(work); }
    public boolean postDelayed(Runnable work, long delay) {
        deadlines.put(work, SystemClock.now + delay);
        return true;
    }
    public void removeCallbacks(Runnable work) { deadlines.remove(work); ui.remove(work); }
    public static void expire(long now) {
        SystemClock.now = now;
        deadlines.forEach((work, due) -> {
            if (due <= now && deadlines.remove(work, due)) work.run();
        });
    }
}
