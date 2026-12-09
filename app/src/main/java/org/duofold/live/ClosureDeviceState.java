package org.duofold.live;
import android.os.*;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
/** Read-only shell-side base state shared by motion admission and diagnostics. */
final class ClosureDeviceState {
 private Object service;private Method read;private long next,lastSample,gap;private String previous="",state="unavailable";
 private int base=-1,current=-1,nativePrimarySlot=-1;
 private final ArrayDeque<String> events=new ArrayDeque<>();
 private int endpointLatch;
 void departureObserved(){if(lastSample>0)next=0;}
 int refresh(long now,float raw,long stamp,float open,float closed,boolean jitter){
  if(Float.isFinite(raw)&&stamp>0&&stamp<=now&&now-stamp<250){
   boolean departed=endpointLatch==1&&(jitter?raw>=ClosedHingeGate.startAngle(closed):raw>closed)
      ||endpointLatch==2&&(jitter?raw<=OpenHingeGate.startAngle(open):raw<open);
   if(departed){
    endpointLatch=0;
    if(lastSample>0)next=now;
   }
   // Re-arm only at the endpoint, so noise around 4 or 169 degrees cannot
   // turn every wallpaper reply into a system posture query.
   if(raw<=closed)endpointLatch=1;
   else if(raw>=open)endpointLatch=2;
  }
  return refresh(now);
 }
 int refresh(long now){
  if(now<next)return base;
  next=now+100;gap=lastSample==0?0:now-lastSample;
  long identity=Binder.clearCallingIdentity();
  try{
   if(service==null){IBinder b=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"device_state");service=Class.forName("android.hardware.devicestate.IDeviceStateManager$Stub").getMethod("asInterface",IBinder.class).invoke(null,b);read=Class.forName("android.hardware.devicestate.IDeviceStateManager").getMethod("getDeviceStateInfo");}
   Object info=read.invoke(service),physical=info.getClass().getField("baseState").get(info);
   Object active=info.getClass().getField("currentState").get(info);
   int newBase=identifier(physical),newCurrent=identifier(active);
   if(newBase!=base||newCurrent!=current||lastSample==0)state="base="+label(physical)+" current="+label(active);
   if(newBase!=base)nativePrimarySlot=primarySlot(physical,newBase);
   base=newBase;current=newCurrent;lastSample=SystemClock.elapsedRealtime();
  }catch(Exception e){base=current=nativePrimarySlot=-1;lastSample=0;service=null;state="DEVICE_STATE_UNAVAILABLE "+e.getClass().getSimpleName();next=now+1000;}
  finally{Binder.restoreCallingIdentity(identity);}
  return base;
 }
 // These are properties of the physical base, independent of an app-owned concurrent request.
 static int primarySlot(Object physical,int base){
  try{
   Method property=physical.getClass().getMethod("hasProperty",int.class);
   boolean cover=(boolean)property.invoke(physical,11),inner=(boolean)property.invoke(physical,12);
   if(cover!=inner)return inner?1:0;
  }catch(ReflectiveOperationException unavailable){ /* Older Samsung state descriptions only expose an ID. */ }
  // The single-primary SM-F971U traces identify CLOSED/TENT as cover and OPENED as inner.
  return base==0||base==1?0:base==3?1:-1;
 }
 int nativePrimarySlot(){return nativePrimarySlot;}
 long sampledAt(){return lastSample;}
 boolean nativePosture(){return base>=0&&base==current;}
 String state(){return state;}
 void sample(float raw,float filtered,boolean fresh,String route,boolean unlocked){
  String value="route="+route+" "+state+" unlocked="+unlocked;
  if(!value.equals(previous)){previous=value;add(SystemClock.elapsedRealtime()+" ms DEVICE_STATE "+value+" raw="+raw+" filtered="+filtered+" fresh="+fresh+" sampleGapMs="+gap);}
 }
 private int identifier(Object state)throws Exception{return state instanceof Number?((Number)state).intValue():(int)state.getClass().getMethod("getIdentifier").invoke(state);}
 private String label(Object state)throws Exception{return state instanceof Number?state.toString():identifier(state)+":"+state.getClass().getMethod("getName").invoke(state);}
 private synchronized void add(String s){events.addLast(s);while(events.size()>80)events.removeFirst();}
 synchronized String report(){return "Base/current fold state (100 ms target; CLOSED vetoes wallpaper motion; callback/poll times are not optical timing):\n"+String.join("\n",events);}
}
