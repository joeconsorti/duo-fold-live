package android.os;
import java.util.concurrent.ConcurrentLinkedQueue;
public class Handler {
 public static volatile boolean barrier,holdAsync;
 private static final ConcurrentLinkedQueue<Runnable> blocked=new ConcurrentLinkedQueue<>(),async=new ConcurrentLinkedQueue<>();
 private final boolean asynchronous;
 public Handler(Looper l){this(false);}
 private Handler(boolean asynchronous){this.asynchronous=asynchronous;}
 public static Handler createAsync(Looper l){return new Handler(true);}
 public boolean post(Runnable r){
  if(asynchronous&&holdAsync)async.add(r);
  else if(!asynchronous&&barrier)blocked.add(r);
  else r.run();
  return true;
 }
 public static boolean hasAsync(){return !async.isEmpty();}
 public static void drainAsync(){Runnable r;while((r=async.poll())!=null)r.run();}
 public static void removeBarrier(){barrier=false;Runnable r;while((r=blocked.poll())!=null)r.run();}
}
