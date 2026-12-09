package org.duofold.live.experimental.b8;

import android.graphics.Rect;
import android.os.SystemClock;
import android.view.SurfaceControl;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** A single bufferless, non-input color layer on the physical peer of a settled native D0. */
@android.annotation.TargetApi(35)
final class LiveB8IdleBlack {
 private static final long LEASE_MS=2000;
 private static final ScheduledThreadPoolExecutor watchdog=new ScheduledThreadPoolExecutor(1,r->{
  Thread thread=new Thread(r,"duo-idle-panel-lease");thread.setDaemon(true);return thread;
 });
 static {
  watchdog.setRemoveOnCancelPolicy(true);
  watchdog.setKeepAliveTime(5,TimeUnit.SECONDS);
  watchdog.allowCoreThreadTimeOut(true);
 }
 private final String primary,peer;
 private final int primaryStack,peerStack,extent;
 private final SurfaceControl color;
 final long createdAt;
 private long until;
 private boolean removing,closed;
 private ScheduledFuture<?> alarm;

 private LiveB8IdleBlack(String primary,String peer,int primaryStack,int peerStack,int extent,SurfaceControl color) {
  this.primary=primary;this.peer=peer;this.primaryStack=primaryStack;this.peerStack=peerStack;
  this.extent=extent;this.color=color;createdAt=SystemClock.elapsedRealtime();
 }

 static LiveB8IdleBlack show(LiveB8Power power,String primary,String peer,BooleanSupplier eligible)throws Exception {
  if(!eligible.getAsBoolean())return null;
  Object a=power.info(0),b=power.info(1);
  if(a==null||b==null||!primary.equals(LiveB8Power.physical(a))||!peer.equals(LiveB8Power.physical(b))
      ||LiveB8Power.number(a,"state")!=2||LiveB8Power.number(a,"committedState")!=2)return null;
  int sa=LiveB8Power.number(a,"layerStack"),sb=LiveB8Power.number(b,"layerStack");
  int w=LiveB8Power.number(b,"logicalWidth"),h=LiveB8Power.number(b,"logicalHeight");
  if(!SceneMapping.initial(primary,sa,peer,sb,LiveB8Power.number(a,"logicalWidth"),LiveB8Power.number(a,"logicalHeight"),
      LiveB8Power.number(a,"rotation"),w,h,LiveB8Power.number(b,"rotation")))return null;
  SurfaceControl.Builder builder=new SurfaceControl.Builder().setName("DuoV2SettledIdleBlack-"+peer);
  SurfaceControl.Builder.class.getMethod("setColorLayer").invoke(builder);
  SurfaceControl color=builder.build(); // Builder creates a hidden layer.
  int extent=Math.max(w,h);
  LiveB8IdleBlack guard=new LiveB8IdleBlack(primary,peer,sa,sb,extent,color);
  boolean installed=false;
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   SurfaceControl.Transaction.class.getMethod("setColor",SurfaceControl.class,float[].class).invoke(tx,color,new float[]{0,0,0});
   SurfaceControl.Transaction.class.getMethod("setSkipScreenshot",SurfaceControl.class,boolean.class).invoke(tx,color,true);
   setStack(tx,color,sb);
   tx.setLayer(color,Integer.MAX_VALUE).setOpaque(color,true).setAlpha(color,1f)
     .setCrop(color,new Rect(0,0,extent,extent)).setVisibility(color,true);
   // Window/task verification and surface creation can span a native remap. Read
   // both roles again before making any visible change, including a late resume.
   if(!guard.matches(power.info(0),power.info(1))||!eligible.getAsBoolean())return null;
   tx.apply();
   installed=true;
   guard.renew(SystemClock.elapsedRealtime());
   return guard;
  }finally{if(!installed)color.release();}
 }

 private static void setStack(SurfaceControl.Transaction tx,SurfaceControl layer,int stack)throws Exception{
  SurfaceControl.Transaction.class.getMethod("setLayerStack",SurfaceControl.class,int.class).invoke(tx,layer,stack);
 }
 boolean matches(Object a,Object b)throws Exception {
  return a!=null&&b!=null&&matches(LiveB8Power.physical(a),LiveB8Power.number(a,"layerStack"),
    LiveB8Power.physical(b),LiveB8Power.number(b,"layerStack"),LiveB8Power.number(b,"logicalWidth"),
    LiveB8Power.number(b,"logicalHeight"),LiveB8Power.number(a,"state")==2&&LiveB8Power.number(a,"committedState")==2);
 }
 boolean matches(String active,int activeStack,String other,int otherStack,int w,int h,boolean primaryOn){
  return primaryOn&&primary.equals(active)&&peer.equals(other)&&primaryStack==activeStack&&peerStack==otherStack
      &&w>0&&h>0&&w<=extent&&h<=extent;
 }

 synchronized void renew(long now){
  if(removing)return;
  until=now+LEASE_MS;
  if(alarm==null)alarm=watchdog.schedule(this::expire,LEASE_MS,TimeUnit.MILLISECONDS);
 }
 private synchronized void expire(){
  if(removing)return;
  long left=until-SystemClock.elapsedRealtime();
  if(left>0)alarm=watchdog.schedule(this::expire,left,TimeUnit.MILLISECONDS);
  else close();
 }
 synchronized boolean removing(){return removing;}
 synchronized boolean close(){
  if(removing)return closed;
  removing=true;
  if(alarm!=null)alarm.cancel(false);
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   // Unlike a crop/alpha update, detaching the stack prevents an old black
   // layer from showing on the next primary while compositor roles exchange.
   setStack(tx,color,-1);tx.setVisibility(color,false).reparent(color,null);
   alarm=watchdog.schedule(this::removeTimeout,2,TimeUnit.SECONDS);
   tx.addTransactionCompletedListener(Runnable::run,stats->removed()).apply();
  }catch(Exception failure){if(alarm!=null)alarm.cancel(false);alarm=watchdog.schedule(this::removeTimeout,1,TimeUnit.MILLISECONDS);}
  return closed;
 }
 String placement(){return "primary="+primary+" stack="+primaryStack+"; black peer="+peer+" stack="+peerStack+" extent="+extent;}
 private synchronized void removed(){if(!closed){closed=true;if(alarm!=null)alarm.cancel(false);color.release();}}
 private void removeTimeout(){
  synchronized(this){if(closed)return;}
  // A delayed completed listener must not terminate the shared hinge/capture
  // service. Synchronously retire just this layer on the watchdog thread.
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   setStack(tx,color,-1);tx.setVisibility(color,false).reparent(color,null);
   SurfaceControl.Transaction.class.getMethod("apply",boolean.class).invoke(tx,true);
   removed();
  }catch(Exception unavailable){
   // If the compositor is down the layer cannot be presented. Keep the
   // controller's removal gate closed and retry this exact handle on recovery.
   synchronized(this){if(!closed)alarm=watchdog.schedule(this::removeTimeout,500,TimeUnit.MILLISECONDS);}
  }
 }
}
