package org.duofold.live;import java.util.concurrent.Executor;import kotlin.Unit;import kotlin.jvm.functions.Function2;
public class GlassFrames {
 public static final GlassFrames INSTANCE=new GlassFrames();public static Function2<GlassFrame,String,Unit> callback;public static int calls;public static int raster;public static String key;
 public static void incoming$default(GlassFrames self,int task,String physical,int display,boolean blur,boolean home,int[] tasks,HomeContentPolicy.Sample reference,boolean opaque,int percent,Executor worker,String sourceKey,Function2<GlassFrame,String,Unit> done,int mask,Object ignored){
  if(display!=0||!blur)throw new AssertionError("outgoing only");calls++;raster=percent;key=sourceKey;callback=done;
 }
}
