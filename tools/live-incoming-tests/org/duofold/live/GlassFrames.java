package org.duofold.live;
 import kotlin.Unit;import kotlin.jvm.functions.Function2;import kotlin.jvm.functions.Function1;
public class GlassFrames {
 public static final GlassFrames INSTANCE=new GlassFrames();public static Function2<GlassFrame,String,Unit> callback;public static int calls,side;
 public static boolean outgoing;
 public static GlassFrame current,prior;
 public static kotlin.jvm.functions.Function0<Boolean> needed;
 public static Function1<GlassFrame,Unit> acquired;
 public static java.util.Set<Object> exclusions=new java.util.HashSet<>();
 public void surface(Object key,android.view.SurfaceControl control){
  if(control==null)exclusions.remove(key);else exclusions.add(key);
 }
 public static int primaryRefreshes;
 public void refreshPrimaryRenderer(){primaryRefreshes++;}
 public void listen(kotlin.jvm.functions.Function0<Unit> listener){}
 public void unlisten(kotlin.jvm.functions.Function0<Unit> listener){}
 public void primaryChanged(android.view.Display display){}
 public GlassFrame getFrame(){return current;}
 public void liveDisplay(String physical,int maxSide,boolean nativeOutgoing,Function1<GlassFrame,Unit> raw,GlassFrame previous,kotlin.jvm.functions.Function0<Boolean> wanted,Function2<GlassFrame,String,Unit> done){prior=previous;needed=wanted;liveDisplay(physical,maxSide,nativeOutgoing,raw,done);}
 public void liveDisplay(String physical,int maxSide,boolean nativeOutgoing,Function1<GlassFrame,Unit> raw,Function2<GlassFrame,String,Unit> done){outgoing=nativeOutgoing;acquired=raw;liveDisplay(physical,maxSide,done);}
 public void liveDisplay(String physical,int maxSide,Function2<GlassFrame,String,Unit> done){if(callback!=null)throw new AssertionError("overlapping live captures");calls++;side=maxSide;callback=done;}
 public static void deliver(GlassFrame image){Function2<GlassFrame,String,Unit> done=callback;callback=null;done.invoke(image,"fake live pixels");}
}
