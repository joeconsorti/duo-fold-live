package android.os;
import java.util.*;
public final class Handler {
 static final class Work {final Runnable r;final long at;Work(Runnable r,long at){this.r=r;this.at=at;}}
 static final List<Work> queue=new ArrayList<>();
 public Handler(Looper l){}
 public boolean post(Runnable r){return postDelayed(r,0);}
 public boolean postDelayed(Runnable r,long delay){queue.add(new Work(r,SystemClock.now+delay));return true;}
 public void removeCallbacks(Runnable r){queue.removeIf(w->w.r==r);}
 public static void drain(){for(int budget=0;budget<100;budget++){
  Work next=null;for(Work w:queue)if(w.at<=SystemClock.now){next=w;break;}
  if(next==null)return;queue.remove(next);next.r.run();
 }throw new AssertionError("unbounded immediate trace queue");}
 public static void reset(){queue.clear();}
}
