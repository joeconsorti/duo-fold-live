package org.duofold.live.experimental.b8;

import android.os.*;
import android.view.SurfaceControl;
import java.io.File;
import java.util.concurrent.*;

/** Owned, parentless roots. App-produced buffers keep moving during window remaps.
 * No display capture and no mirror graph. Missing mapping retains both old roots.
 * Guards cover outside the panel buffer; they do not prove correct physical routing.
 */
// The controller selects this implementation only when supported() is true.
@android.annotation.TargetApi(35)
final class LiveB8Scene {
 private final SurfaceControl[] roots=new SurfaceControl[2],guards=new SurfaceControl[2];
 private final String[] ids=new String[2];
 private final int openingPanel;
 private int openingStack=-1;
 private boolean soleDestinationObserved;
 synchronized boolean openingRouteVerified(){
  return openingPanel>=0&&!removing&&mappingReady&&(observationValid||soleDestinationObserved);
 }
 String openingPhysical(){return openingPanel<0?"":ids[openingPanel];}
 private final int[] stacks=new int[2],widths=new int[2],heights=new int[2],rotations=new int[2];
 private final ScheduledExecutorService watchdog=Executors.newSingleThreadScheduledExecutor();
 private final long started=SystemClock.elapsedRealtime();
 private volatile long lease=started;
 private volatile boolean closed;
 private boolean removing,mappingReady,mappingPending,observationValid=true;private long mappingSerial;
 static boolean supported(){return Build.VERSION.SDK_INT>=35;}
 /** Allocate hidden roots while the secondary panel is still waking. A missing
  * or ambiguous pair is retried without creating any compositor resources. */
 static LiveB8Scene prepare(File dir,LiveB8Power power)throws Exception{
  return prepare(dir,power,"");
 }
 static LiveB8Scene prepare(File dir,LiveB8Power power,String frozenSource)throws Exception{
  return prepare(dir,power,frozenSource,false);
 }
 static LiveB8Scene prepare(File dir,LiveB8Power power,String frozenSource,boolean guardDestination)throws Exception{
  Object a=power.info(0),b=power.info(1);
  if(a==null||b==null)return null;
  String x=LiveB8Power.physical(a),y=LiveB8Power.physical(b);
  if(!frozenSource.isEmpty()&&!frozenSource.equals(x)&&!frozenSource.equals(y))return null;
  if(!SceneMapping.initial(x,LiveB8Power.number(a,"layerStack"),y,LiveB8Power.number(b,"layerStack"),
     LiveB8Power.number(a,"logicalWidth"),LiveB8Power.number(a,"logicalHeight"),LiveB8Power.number(a,"rotation"),
     LiveB8Power.number(b,"logicalWidth"),LiveB8Power.number(b,"logicalHeight"),LiveB8Power.number(b,"rotation")))return null;
  // Guard only the non-source physical stack. A transient pair with
  // identical panel shapes cannot authorize wake in either direction.
  if(guardDestination&&(!frozenSource.equals(x)||isCover(a)==isCover(b)))return null;
  return new LiveB8Scene(dir,a,b,frozenSource,guardDestination?1:-1);
 }
 private static boolean isCover(Object info)throws Exception{
  return isCover(LiveB8Power.number(info,"logicalWidth"),LiveB8Power.number(info,"logicalHeight"));
 }
 private static boolean isCover(int w,int h){
  return Math.min(w,h)/(float)Math.max(w,h)<=.7f;
 }
 // Send a seamless preference on both physical stacks before either
 // buffer arrives. A rejected hint must never abort scene creation.
 private static void prefer120(SurfaceControl.Transaction t,SurfaceControl layer){
  try{t.setFrameRate(layer,120f,android.view.Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
        android.view.Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS);}
  catch(RuntimeException ignored){/* A rejected rate vote must not abort scene setup. */}
 }
 private static void stack(SurfaceControl.Transaction t,SurfaceControl s,int stack)throws Exception{
  SurfaceControl.Transaction.class.getMethod("setLayerStack",SurfaceControl.class,int.class).invoke(t,s,stack);
 }
 LiveB8Scene(File unused,LiveB8Power power)throws Exception{
  this(unused,power.info(0),power.info(1),"",-1);
 }
 private LiveB8Scene(File unused,Object first,Object second,String frozenSource,int openingPanel)throws Exception{
  this.openingPanel=openingPanel;
  try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
   for(int n=0;n<2;n++){
    Object i=n==0?first:second;ids[n]=LiveB8Power.physical(i);stacks[n]=LiveB8Power.number(i,"layerStack");
    widths[n]=LiveB8Power.number(i,"logicalWidth");heights[n]=LiveB8Power.number(i,"logicalHeight");rotations[n]=LiveB8Power.number(i,"rotation");
    SurfaceControl.Builder b=new SurfaceControl.Builder().setName("DuoB8MovingRoot_"+n);
    SurfaceControl.Builder.class.getMethod("setContainerLayer").invoke(b);roots[n]=b.build();
    prefer120(t,roots[n]);stack(t,roots[n],stacks[n]);t.setLayer(roots[n],2147483646).setVisibility(roots[n],false);
   }
   if(!SceneMapping.complete(ids[0],stacks[0],ids[1],stacks[1],ids[0],ids[1]))throw new IllegalStateException("Ambiguous initial scene mapping");
   int extent=Math.max(Math.max(widths[0],heights[0]),Math.max(widths[1],heights[1]));
   for(int n=0;n<2;n++){
    boolean opening=n==openingPanel;
    SurfaceControl.Builder b=new SurfaceControl.Builder().setName("DuoB8OpaqueGuard_"+n);
    if(!opening)b.setParent(roots[n]);
    SurfaceControl.Builder.class.getMethod("setColorLayer").invoke(b);guards[n]=b.build();
    prefer120(t,guards[n]);
    SurfaceControl.Transaction.class.getMethod("setColor",SurfaceControl.class,float[].class).invoke(t,guards[n],new float[]{0,0,0});
    // The opening shield is independent of the moving root: a cropped/faded
    // render surface or a pending first GPU buffer cannot reveal the native app.
    if(opening){
     openingStack=stacks[n];stack(t,guards[n],openingStack);
     SurfaceControl.Transaction.class.getMethod("setSkipScreenshot",SurfaceControl.class,boolean.class).invoke(t,guards[n],true);
    }
    t.setCrop(guards[n],new android.graphics.Rect(0,0,extent,extent)).setLayer(guards[n],opening?Integer.MAX_VALUE:0)
     .setOpaque(guards[n],true).setVisibility(guards[n],opening||frozenSource.isEmpty()||frozenSource.equals(ids[n]));
   }
   mappingPending=true;
   t.addTransactionCompletedListener(Runnable::run,stats->{synchronized(this){if(!removing&&mappingSerial==0){mappingReady=true;mappingPending=false;}}}).apply();
  }catch(Exception e){close();throw e;}
  watchdog.scheduleWithFixedDelay(()->{long now=SystemClock.elapsedRealtime();if(now-lease>750||now-started>=30000)close();},100,100,TimeUnit.MILLISECONDS);
 }
 synchronized void refresh(LiveB8Power power)throws Exception{
  if(removing||closed)throw new IllegalStateException("Independent scene lease ended");lease=SystemClock.elapsedRealtime();
  Object a=power.info(0),b=power.info(1);
  soleDestinationObserved=false;
  if(a==null||b==null){
   observationValid=false;
   // At a fast endpoint Samsung can remove D1 before the app has a
   // native frame. Relocate only the black shield to the positively identified
   // destination primary. Two-panel buffers still require a complete mapping.
   if(a!=null&&openingPanel>=0&&ids[openingPanel].equals(LiveB8Power.physical(a))
       &&isCover(a)==isCover(widths[openingPanel],heights[openingPanel])){
    int confirmedStack=LiveB8Power.number(a,"layerStack");
    soleDestinationObserved=confirmedStack>=0;
    if(soleDestinationObserved&&openingStack!=confirmedStack){
     long serial=beginMapping();
     try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
      stack(t,guards[openingPanel],confirmedStack);
      t.addTransactionCompletedListener(Runnable::run,stats->finishMapping(serial)).apply();
     }
     openingStack=confirmedStack;
    }
   }
   return;
  }
  String ai=LiveB8Power.physical(a),bi=LiveB8Power.physical(b);int sa=LiveB8Power.number(a,"layerStack"),sb=LiveB8Power.number(b,"layerStack");
  if(!SceneMapping.complete(ai,sa,bi,sb,ids[0],ids[1])){observationValid=false;return;}
  // Restore alpha.51's identity/stack exchange. Alpha.80's geometry wait can
  // retain the wrong root after physical routing has already changed. DisplayInfo
  // is still not atomic with compositor routing; see the two-order replay.
  observationValid=true;int next0=ids[0].equals(ai)?sa:sb,next1=ids[1].equals(ai)?sa:sb;
  if(next0==stacks[0]&&next1==stacks[1]&&(openingPanel<0||openingStack==(openingPanel==0?next0:next1))){if(!mappingReady&&!mappingPending)submitMapping(next0,next1);return;}
  submitMapping(next0,next1);
 }
 private long beginMapping(){mappingReady=false;mappingPending=true;return ++mappingSerial;}
 private synchronized void finishMapping(long serial){
  if(!removing&&serial==mappingSerial){mappingReady=true;mappingPending=false;}
 }
 private void submitMapping(int a,int b)throws Exception{
  long serial=beginMapping();
  try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
   // Native bar exposure is valid only for the old primary mapping.
   // Re-cover both complete scenes atomically with every layer-stack exchange.
   t.setCrop(roots[0],null).setCrop(roots[1],null);
   stack(t,roots[0],a);stack(t,roots[1],b);
   if(openingPanel>=0){openingStack=openingPanel==0?a:b;stack(t,guards[openingPanel],openingStack);}
   stacks[0]=a;stacks[1]=b;
   t.addTransactionCompletedListener(Runnable::run,stats->finishMapping(serial)).apply();
  }
 }
 synchronized boolean mapped(){return !removing&&mappingReady&&observationValid;}
 synchronized void opacity(float value){
  if(removing||closed)return;
  try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
   for(SurfaceControl root:roots)if(root!=null&&root.isValid())t.setAlpha(root,Math.max(0f,Math.min(1f,value)));
   t.apply();
  }
 }
 synchronized Object handles(){
  if(removing||closed)return null;
  Bundle all=new Bundle();
  for(int n=0;n<2;n++){
   Bundle row=new Bundle();row.putString("physical",ids[n]);row.putInt("width",widths[n]);row.putInt("height",heights[n]);row.putInt("rotation",rotations[n]);
   // Independent parcel reference survives controller cleanup while reply is written.
   row.putParcelable("root",duplicate(roots[n]));
   if(n==openingPanel)row.putParcelable("openingGuard",duplicate(guards[n]));
   all.putBundle("p"+n,row);
  }
  return all;
 }
 private static SurfaceControl duplicate(SurfaceControl surface){
  Parcel p=Parcel.obtain();
  try{p.writeTypedObject(surface,0);p.setDataPosition(0);return p.readTypedObject(SurfaceControl.CREATOR);}
  finally{p.recycle();}
 }
 synchronized boolean closed(){return closed;}
 synchronized void close(){
  if(removing)return;removing=true;mappingReady=false;mappingSerial++;
  try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
   for(SurfaceControl s:roots)if(s!=null&&s.isValid()){stack(t,s,-1);t.setVisibility(s,false).reparent(s,null);}
   // A color guard must never become a visible parentless layer during teardown.
   for(SurfaceControl s:guards)if(s!=null&&s.isValid()){stack(t,s,-1);t.setVisibility(s,false).reparent(s,null);}
   watchdog.schedule(()->{if(!closed)android.os.Process.killProcess(android.os.Process.myPid());},2,TimeUnit.SECONDS);
   t.addTransactionCompletedListener(Runnable::run,stats->{synchronized(this){
    for(SurfaceControl s:guards)if(s!=null)s.release();for(SurfaceControl s:roots)if(s!=null)s.release();closed=true;watchdog.shutdown();
   }}).apply();
  }catch(Exception e){android.os.Process.killProcess(android.os.Process.myPid());}
 }
}
