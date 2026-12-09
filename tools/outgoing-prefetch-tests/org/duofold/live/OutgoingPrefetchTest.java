package org.duofold.live;
import android.os.*;import android.content.Context;import android.graphics.Bitmap;
import java.util.*;import java.util.concurrent.TimeUnit;import kotlin.Unit;
import org.duofold.live.wallpaperlayer.WallpaperRestore;

public class OutgoingPrefetchTest {
 static boolean liveV2;
 static int checks,deliveries;static GlassFrame delivered;static Context context=new Context();static long start;
 static void check(boolean result,String message){checks++;if(!result)throw new AssertionError(message);}
 static Bundle source(){Bundle b=new Bundle();b.putBoolean("ok",true);b.putInt("task",7);b.putString("sourceKey","source-identity");b.putBoolean("home",true);b.putIntArray("workspaceTasks",new int[0]);return b;}
 static Bundle scene(){Bundle b=source();b.putLong("session",SystemClock.now);b.putString("source",Context.displays.display.physical);return b;}
 static void observe(float raw,boolean active){Bundle b=new Bundle();b.putLong("last",SystemClock.now);b.putFloat("rawAngle",raw);b.putBoolean("b8Eligible",true);b.putBoolean("clientInteractive",Context.power.interactive);b.putBoolean("clientKeyguardLocked",Context.keyguard.locked);if(active)b.putBundle("b8Presentation",scene());B8OutgoingPrefetch.observe(context,b,liveV2);}
 static void reset(boolean inner){
  liveV2=false;B8OutgoingPrefetch.clear("test reset");Handler.queue.clear();Handler.timers.clear();SystemClock.now+=2000;
  Context.prefs.data.clear();for(String key:new String[]{"enabled","live_b8_enabled","b8_snapshot_test","coordinated_glass_test","closed_hinge_jitter_protection"})Context.prefs.data.put(key,true);
  Context.power.interactive=true;Context.keyguard.locked=false;LiveAngles.effectAllowed=true;AdaptiveResolution.resolution=100;WallpaperRestore.custom=false;
  Context.displays.display.width=inner?2448:1248;Context.displays.display.height=inner?1848:1972;Context.displays.display.rotation=0;Context.displays.display.state=2;Context.displays.display.physical=inner?"local:inner":"local:cover";
  GlassFrames.callback=null;GlassFrames.calls=0;LiveAngles.metadata=source();delivered=null;deliveries=0;
 }
 static void begin(boolean inner)throws Exception{observe(inner?178:0,false);SystemClock.now+=100;start=SystemClock.now;observe(inner?170:3,false);Runnable r=Handler.queue.poll(2,TimeUnit.SECONDS);check(r!=null,"read-only discovery completes");r.run();}
 static GlassFrame frame(){return new GlassFrame(new Bitmap(),Context.displays.display.width,Context.displays.display.height,SystemClock.now,Arrays.asList(new Bitmap()),Context.displays.display.physical,0,Context.displays.display.rotation,"guarded test capture",0,null,null,Collections.emptyList(),SystemClock.now,false,1f);}
 static boolean claim(Bundle info){return B8OutgoingPrefetch.INSTANCE.claim(info,liveV2?50:100,(f,n)->{delivered=f;deliveries++;return Unit.INSTANCE;});}
 static void complete(GlassFrame frame){var cb=GlassFrames.callback;GlassFrames.callback=null;check(cb!=null,"one capture submitted");cb.invoke(frame,"before/after guarded");}
 static boolean recycled(GlassFrame f){return f.getBitmap().isRecycled()&&f.getLevels().stream().allMatch(Bitmap::isRecycled);}
 public static void main(String[] args)throws Exception{
  for(boolean inner:new boolean[]{false,true}){
   reset(inner);begin(inner);check(GlassFrames.calls==1,"one speculative image in either direction");
   GlassFrame f=frame();complete(f);SystemClock.now+=20;check(claim(scene()),"ready cache accepted");
   check(deliveries==1&&delivered==f,"ready image immediately transferred");check(!claim(scene()),"image consumed once");
   B8OutgoingPrefetch.clear("session ends");check(!recycled(f),"published image is owned by presentation, not cache");
  }
  reset(false);begin(false);SystemClock.now+=80;observe(8,true);check(claim(scene()),"join capture already underway");check(deliveries==0,"no pixels before validation");
  GlassFrame f=frame();SystemClock.now+=40;complete(f);check(deliveries==1&&delivered==f&&GlassFrames.calls==1,"in-flight result reused without duplicate request");

  reset(true);begin(true);SystemClock.now+=10;check(claim(scene()),"short closing lead can join");
  Handler.advance(start+190);check(deliveries==0,"measured capture duration is not prematurely timed out");
  f=frame();complete(f);check(deliveries==1&&delivered==f,"190 ms capture with only 10 ms lead still reused");

  reset(false);begin(false);SystemClock.now+=80;check(claim(scene()),"join before bounded timeout");
  Handler.advance(SystemClock.now+250);check(deliveries==1&&delivered==null,"timeout signals immediate ordinary fallback once");
  f=frame();complete(f);check(recycled(f)&&deliveries==1,"late result recycled, cannot replace fallback");

  reset(false);begin(false);f=frame();complete(f);Handler.advance(start+351);check(recycled(f)&&!claim(scene()),"unclaimed cache expires and recycles");
  for(int change=0;change<7;change++){
   reset(false);begin(false);f=frame();complete(f);Bundle info=scene();
   if(change==0)info.putInt("task",8);if(change==1)info.putString("sourceKey","new-activity");if(change==2)Context.displays.display.rotation=1;
   if(change==3)Context.prefs.data.put("blur_strength",0.2f);if(change==4)AdaptiveResolution.resolution=50;
   if(change==5)Context.keyguard.locked=true;if(change==6)Context.displays.display.physical="local:other";
   check(!claim(info)&&recycled(f)&&deliveries==0,"mismatch/lock cannot publish cached pixels: "+change);
  }
  reset(false);begin(false);SystemClock.now+=20;check(claim(scene()),"claim before reversal");observe(2,true);
  check(deliveries==1&&delivered==null,"reversal releases waiting source capture");f=frame();complete(f);check(recycled(f),"reversed late pixels recycled");

  reset(true);begin(true);check(claim(scene()),"claim before reader shutdown");B8OutgoingPrefetch.clear("reader stopped");
  check(deliveries==1&&delivered==null,"reader shutdown cancels claim");f=frame();complete(f);check(recycled(f),"shutdown releases late bitmap");

  reset(false);WallpaperRestore.custom=true;begin(false);check(GlassFrames.calls==0&&!claim(scene()),"custom-wallpaper Home preserves its existing capture pacing");
  reset(false);Context.prefs.data.put("closed_hinge_jitter_protection",false);observe(0,false);SystemClock.now+=100;observe(3,false);
  check(Handler.queue.poll(40,TimeUnit.MILLISECONDS)==null&&GlassFrames.calls==0,"jitter-disabled mode uses normal source capture");
  reset(false);begin(false);complete(null);check(!claim(scene()),"capture rejection leaves ordinary path available");
  reset(false);observe(0,false);SystemClock.now+=100;observe(6,false);check(Handler.queue.poll(40,TimeUnit.MILLISECONDS)==null,"fast fold without early sample has no prefetch delay");
  for(boolean inner:new boolean[]{false,true}){
   for(int settingsPercent:new int[]{50,75,100}){
    reset(inner);liveV2=true;AdaptiveResolution.resolution=settingsPercent;
    int endpoint=inner?180:0;
    observe(endpoint,false);
    for(int i=0;i<60;i++){SystemClock.now+=16;observe(endpoint,false);}
    check(Handler.queue.isEmpty()&&GlassFrames.calls==0,"no work on stationary endpoint repeats");
    SystemClock.now+=16;observe(inner?179:1,false);
    Runnable r=Handler.queue.poll(2,TimeUnit.SECONDS);
    check(r!=null,"first degree starts discovery opening and closing");r.run();
    f=frame();complete(f);
    SystemClock.now+=16;observe(inner?178:2,true);
    check(claim(scene())&&delivered==f,"V2 consumes exact source at the renderer's effective resolution");
    check(GlassFrames.calls==1&&deliveries==1,"one captured image despite repeated endpoint reads");
   }
   reset(inner);liveV2=true;
   int resting=inner?178:1;
   for(int i=0;i<4;i++){SystemClock.now+=16;observe(resting,false);}
   check(GlassFrames.calls==0&&Handler.queue.isEmpty(),"off-nominal native rest stays idle");
   SystemClock.now+=16;observe(resting+(inner?-1:1),false);
   Runnable prepared=Handler.queue.poll(2,TimeUnit.SECONDS);
   check(prepared!=null,"first degree from actual 178/1 degree rest starts preparation");
   prepared.run();f=frame();complete(f);
   SystemClock.now+=16;observe(resting+(inner?-2:2),true);
   check(claim(scene())&&delivered==f,"off-nominal rest uses the ready exact frame");
   reset(inner);liveV2=true;observe(inner?180:0,false);SystemClock.now+=32;observe(inner?165:9,false);
   Runnable r=Handler.queue.poll(2,TimeUnit.SECONDS);
   check(r!=null,"coarse departure can still prepare ahead of controller");r.run();
   SystemClock.now+=16;observe(inner?180:0,false);f=frame();complete(f);
   check(recycled(f)&&!claim(scene()),"reversed coarse departure cannot reuse old source");
  }
  System.out.println("OutgoingPrefetchTest: "+checks+" compiled production ownership, reuse, timeout, invalidation and fallback checks passed (fake Android; no optical claim)");System.exit(0);
 }
}
