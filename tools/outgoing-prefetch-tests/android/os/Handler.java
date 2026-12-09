package android.os;
import java.util.*;import java.util.concurrent.*;
public class Handler {
 public static final BlockingQueue<Runnable> queue=new LinkedBlockingQueue<>();
 public static final Map<Runnable,Long> timers=new LinkedHashMap<>();
 public static Handler createAsync(Looper looper){return new Handler(looper);}
 public Handler(Looper ignored){}public boolean post(Runnable r){queue.add(r);return true;}
 public boolean postDelayed(Runnable r,long ms){timers.put(r,SystemClock.now+ms);return true;}
 public void removeCallbacks(Runnable r){timers.remove(r);queue.remove(r);}
 public static void advance(long time){SystemClock.now=time;for(Map.Entry<Runnable,Long> e:new ArrayList<>(timers.entrySet()))if(e.getValue()<=time&&timers.remove(e.getKey())!=null)e.getKey().run();}
}
