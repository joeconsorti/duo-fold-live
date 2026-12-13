package org.duofold.live.experimental.b8;

import android.os.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.Executor;

/** Token-owned live session. No timed recipe or process-kill timer. */
final class LiveB8Power {
 static final int ON_LEASE_MS=10000;
 private final IBinder[] tokens={new Binder(),new Binder()};
 private final boolean[] held={false,false};
 private final Object displays,states;
 private final Class<?> dc,sc;
 private final Method override,cancel,displayInfo;
 private volatile boolean owned;
 private volatile int generation;private int expected=-1,lastRequested=-1;
 volatile boolean canceled;
 private Object coverRequest;
 Object coverOwner(){return owned&&!canceled?coverRequest:null;}
 LiveB8Power()throws Exception{
  displays=FrameworkServices.service("display","android.hardware.display.IDisplayManager");
  dc=Class.forName("android.hardware.display.IDisplayManager");
  displayInfo=dc.getMethod("getDisplayInfo",int.class);
  override=dc.getMethod("setDisplayStateOverrideWithDisplayId",IBinder.class,int.class,int.class,int.class);
  sc=Class.forName("android.hardware.devicestate.DeviceStateManager");states=sc.getConstructor().newInstance();cancel=sc.getMethod("cancelStateRequest");
 }
 Object info(int id)throws Exception{return displayInfo.invoke(displays,id);}
 static int number(Object o,String name)throws Exception{return o.getClass().getField(name).getInt(o);}
 static String physical(Object o)throws Exception{return String.valueOf(o.getClass().getField("uniqueId").get(o));}
 int primary()throws Exception{return primary(info(0));}
 static int primary(Object i)throws Exception{int w=number(i,"logicalWidth"),h=number(i,"logicalHeight");return Math.min(w,h)/(float)Math.max(w,h)>.7f?1:2;}
 void on()throws Exception{onWhile(()->true);}
 void holdOn(int id)throws Exception{
  held[id]=true;override.invoke(displays,tokens[id],2,id,ON_LEASE_MS);
 }
 boolean onWhile(java.util.function.BooleanSupplier eligible)throws Exception{
  return onWhile(eligible,0);
 }
 boolean onWhile(java.util.function.BooleanSupplier eligible,int first)throws Exception{
  for(int index=0;index<2;index++){
   if(!eligible.getAsBoolean())return false;
   holdOn(index==0?first:1-first);
  }
  return eligible.getAsBoolean();
 }
 void park()throws Exception{
  // The selected source is D0. Let its normal power policy run, and stop the
  // unused panel with a short renewable token lease, not a persistent setting.
  if(held[0]){override.invoke(displays,tokens[0],0,0,-1);held[0]=false;}
  held[1]=true;override.invoke(displays,tokens[1],1,1,1000);
 }
 void request(int primary)throws Exception{
  String name=primary==1?"CONCURRENT_INNER_DEFAULT":"CONCURRENT_OUTER_DEFAULT";int id=-1;
  for(Object s:(List<?>)sc.getMethod("getSupportedDeviceStates").invoke(states))if(name.equals(s.getClass().getMethod("getName").invoke(s)))id=(int)s.getClass().getMethod("getIdentifier").invoke(s);
  if(id<0)throw new IllegalStateException("Unsupported "+name);
  Class<?> rc=Class.forName("android.hardware.devicestate.DeviceStateRequest"),cc=Class.forName("android.hardware.devicestate.DeviceStateRequest$Callback");
  Object builder=rc.getMethod("newBuilder",int.class).invoke(null,id),request=builder.getClass().getMethod("build").invoke(builder);
  coverRequest=primary==2?request:null;
  int gen=++generation;expected=id;lastRequested=id;owned=true;canceled=false;
  Object callback=Proxy.newProxyInstance(cc.getClassLoader(),new Class<?>[]{cc},(p,m,a)->{
   if(m.getName().equals("hashCode"))return System.identityHashCode(p);
   if(m.getName().equals("equals"))return p==a[0];
   if(m.getName().equals("toString"))return "DuoLiveB8#"+gen;
   if(gen==generation&&m.getName().equals("onRequestCanceled")){canceled=true;owned=false;}
   return null;
  });
  sc.getMethod("requestState",rc,Executor.class,cc).invoke(states,request,(Executor)Runnable::run,callback);
 }
 public static boolean primaryOn(String expected){
  try{
   Object dm=FrameworkServices.service("display","android.hardware.display.IDisplayManager");
   Object d=Class.forName("android.hardware.display.IDisplayManager").getMethod("getDisplayInfo",int.class).invoke(dm,0);
   return d!=null&&expected.equals(physical(d))&&number(d,"state")==2&&number(d,"committedState")==2;
  }catch(Exception unavailable){return false;}
 }
 static boolean interactiveUnlocked(){
  try{
   Object pm=FrameworkServices.service("power","android.os.IPowerManager");
   Object wm=FrameworkServices.service("window","android.view.IWindowManager");
   return Boolean.TRUE.equals(Class.forName("android.os.IPowerManager").getMethod("isInteractive").invoke(pm))
       &&Boolean.FALSE.equals(Class.forName("android.view.IWindowManager").getMethod("isKeyguardLocked").invoke(wm));
  }catch(Exception unavailable){return false;}
 }
 static int baseState()throws Exception{return readState(true);}
 int state(boolean base)throws Exception{return readState(base);}
 boolean nativeOrHeldState(int heldState)throws Exception{
  Object info=stateInfo();
  int current=identifier(info,false);
  return current==identifier(info,true)||(heldState>=0&&current==heldState);
 }
 // A source-primary request can briefly report native while it activates.
 boolean sourcePosture(int expected,boolean allowNative)throws Exception{
  Object info=stateInfo();
  int base=identifier(info,true),current=identifier(info,false);
  return base!=0&&(current==expected||allowNative&&current==base);
 }
 private static Object stateInfo()throws Exception{
  Object sm=FrameworkServices.service("device_state","android.hardware.devicestate.IDeviceStateManager");
  return Class.forName("android.hardware.devicestate.IDeviceStateManager").getMethod("getDeviceStateInfo").invoke(sm);
 }
 private static int readState(boolean base)throws Exception{return identifier(stateInfo(),base);}
 private static int identifier(Object i,boolean base)throws Exception{
  Object s=i.getClass().getField(base?"baseState":"currentState").get(i);
  return (int)s.getClass().getMethod("getIdentifier").invoke(s);
 }
 boolean atNativeEndpoint(boolean inner)throws Exception{
  Object i=stateInfo();int endpoint=inner?3:0;
  return identifier(i,true)==endpoint&&identifier(i,false)==endpoint;
 }
 boolean holdsRequestedState()throws Exception{return owned&&!canceled&&state(false)==expected;}
 boolean ready()throws Exception{
  Object a=info(0),b=info(1);
  return a!=null&&b!=null&&!physical(a).equals(physical(b))&&number(a,"state")==2&&number(b,"state")==2&&number(a,"committedState")==2&&number(b,"committedState")==2&&state(false)==expected;
 }
 void nativeRelease()throws Exception{generation++;if(owned){cancel.invoke(states);owned=false;}expected=-1;canceled=false;}
 boolean releaseEndpointOverride(int base,int observed,java.util.function.BooleanSupplier eligible)throws Exception{
  if(observed!=lastRequested||observed==base||owned||!eligible.getAsBoolean()
      ||state(true)!=base||state(false)!=observed||!eligible.getAsBoolean())return false;
  // cancelStateRequest is scoped to this process's existing client token.
  // Never request a new native/concurrent state from the endpoint check.
  cancel.invoke(states);return true;
 }
 boolean clearOnOverrides(){
  boolean ok=true;
  for(int id=0;id<2;id++)if(held[id])try{override.invoke(displays,tokens[id],0,id,-1);held[id]=false;}catch(Exception e){ok=false;}
  return ok;
 }
 boolean close(){
  boolean released=true;try{nativeRelease();}catch(Exception e){released=false;}
  return clearOnOverrides()&&released;
 }
}
