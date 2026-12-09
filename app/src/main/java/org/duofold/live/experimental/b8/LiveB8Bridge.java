package org.duofold.live.experimental.b8;
import android.os.SystemClock;
import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.*;

/** Independent screenshot shield. No mirrored display/window hierarchy is retained.
 * Owned buffer children have only owned container parents; pixels cannot form graph edges. */
final class LiveB8Bridge {
 private final File dir;
 private final List<Object> surfaces=new ArrayList<>();private final List<Object> bufferLayers=new ArrayList<>();
 private final Map<String,Object> physicalContainers=new HashMap<>();private final Map<String,Integer> physicalStacks=new HashMap<>();
 private final ScheduledExecutorService watchdog=Executors.newScheduledThreadPool(2);
 private Class<?> sc,tc;private volatile boolean committed,submitted,closed;
 private Object sourceGeometry;
 private String peerPhysical;
 private int cleanupAttempts;private boolean revealSubmitted,removalSubmitted;private volatile boolean removalCommitted;private long armedAt,submittedAt;private int captures,handlesClosed;private long estimatedBytes;
 LiveB8Bridge(File dir){this(dir,true);}
 LiveB8Bridge(File dir,boolean freeze){this.dir=dir;if(!freeze)throw new IllegalArgumentException("Screenshot shield required");}
 private synchronized void log(String s){if(dir==null||!org.duofold.live.DiagnosticWindow.active())return;try(FileWriter w=new FileWriter(new File(dir,"live-window-bridge.txt"),true)){w.write(SystemClock.elapsedRealtime()+" "+s+"\n");}catch(IOException ignored){}}
 private static Object call(Object o,String name,Class<?>[] types,Object...args)throws Exception{return o.getClass().getMethod(name,types).invoke(o,args);}
 synchronized boolean ready(){return !removalSubmitted&&!revealSubmitted&&BridgePlan.canPromote(submitted,committed,closed);}
 synchronized boolean readyForExchange(){
  return ready()&&SystemClock.elapsedRealtime()-submittedAt<550;
 }
 synchronized boolean isClosed(){return closed;}
 synchronized void arm()throws Exception{arm(null,()->true,()->true);}
 // A Live V2 picture covers the physical display that supplied it. The incoming
 // display gets its native task as soon as Android makes it primary.
 synchronized void arm(String origin,java.util.function.BooleanSupplier eligible,java.util.function.BooleanSupplier visibleAllowed)throws Exception{
  if(closed||submitted||!surfaces.isEmpty())throw new IllegalStateException("Bridge already used");
  armedAt=SystemClock.elapsedRealtime();
  // Independent of the task/promotion executor; remove even when its tick loop stalls.
  watchdog.schedule(this::close,7,TimeUnit.SECONDS);
  // Separate watchdog thread can exit this worker even if a Binder call holds our monitor.
  watchdog.schedule(()->{if(!closed)android.os.Process.killProcess(android.os.Process.myPid());},9,TimeUnit.SECONDS);
  sc=Class.forName("android.view.SurfaceControl");tc=Class.forName("android.view.SurfaceControl$Transaction");
  Object transaction=null;
  try{
   Object dm=FrameworkServices.service("display","android.hardware.display.IDisplayManager");
   Class<?> dc=Class.forName("android.hardware.display.IDisplayManager");
   transaction=tc.getConstructor().newInstance();
   String focus=origin==null?null:OutgoingCaptureSource.currentKey();
   Object[] infos={dc.getMethod("getDisplayInfo",int.class).invoke(dm,0),dc.getMethod("getDisplayInfo",int.class).invoke(dm,1)};
   if(origin!=null&&(!eligible.getAsBoolean()||infos[0]==null||!origin.equals(infos[0].getClass().getField("uniqueId").get(infos[0]))))
    throw new IllegalStateException("Departing physical display changed");
   if(origin!=null){
    if(infos[1]==null)throw new IllegalStateException("Peer display unavailable");
    peerPhysical=String.valueOf(infos[1].getClass().getField("uniqueId").get(infos[1]));
    if(origin.equals(peerPhysical)||infos[0].getClass().getField("layerStack").getInt(infos[0])==
        infos[1].getClass().getField("layerStack").getInt(infos[1]))throw new IllegalStateException("Ambiguous physical display stacks");
   }
   int panelCount=origin==null?2:1;
   for(int id=0;id<panelCount;id++){
    Object info=infos[id];
    if(info==null)throw new IllegalStateException("D"+id+" absent");
    int stack=info.getClass().getField("layerStack").getInt(info);
    Object builder=Class.forName("android.view.SurfaceControl$Builder").getConstructor().newInstance();
    call(builder,"setName",new Class<?>[]{String.class},"FoldPowerLabBridge_D"+id);
    call(builder,"setContainerLayer",new Class<?>[]{});
    call(builder,"setHidden",new Class<?>[]{boolean.class},true);
    if(origin!=null)call(builder,"setSecure",new Class<?>[]{boolean.class},true);
    Object container=call(builder,"build",new Class<?>[]{});surfaces.add(container);
    call(transaction,"setSkipScreenshot",new Class<?>[]{sc,boolean.class},container,true);
    call(transaction,"setLayerStack",new Class<?>[]{sc,int.class},container,stack);
    call(transaction,"setLayer",new Class<?>[]{sc,int.class},container,2147483646);
    if(origin!=null&&!eligible.getAsBoolean())throw new IllegalStateException("Source power or ownership expired");
    freezeFrame(transaction,container,info,id,origin!=null);
    call(transaction,"show",new Class<?>[]{sc},container);
    String physical=String.valueOf(info.getClass().getField("uniqueId").get(info));
    if(physicalContainers.containsKey(physical)||physicalStacks.containsValue(stack))throw new IllegalStateException("Ambiguous shield display mapping");
    physicalContainers.put(physical,container);physicalStacks.put(physical,stack);
    log("PREPARED D"+id+" physical="+info.getClass().getField("uniqueId").get(info)+" stack="+stack+" z=2147483646; firmware ColorFade z=1073741825; independent buffer layer; no input window");
   }
   if(origin!=null){
    sourceGeometry=infos[0];
    for(int id=0;id<2;id++)
     if(!sameCaptureDisplay(infos[id],dc.getMethod("getDisplayInfo",int.class).invoke(dm,id)))
      throw new IllegalStateException("Display layout changed before shield submission");
    if(!eligible.getAsBoolean()||!visibleAllowed.getAsBoolean()||!focus.equals(OutgoingCaptureSource.currentKey()))
     throw new IllegalStateException("Focus, lock or handoff changed during capture");
    watchdog.scheduleWithFixedDelay(()->{if(!visibleAllowed.getAsBoolean())close();},24,24,TimeUnit.MILLISECONDS);
    watchdog.schedule(this::close,1200,TimeUnit.MILLISECONDS);

   }
   Class<?> listener=Class.forName("android.view.SurfaceControl$TransactionCommittedListener");
   Object callback=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(proxy,method,args)->{
    if(method.getName().equals("onTransactionCommitted")){synchronized(this){if(!closed){committed=true;log("ARM_COMMIT callback; not pixel proof");}}return null;}
    if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
    if(method.getName().equals("equals"))return proxy==args[0];
    return "FoldPowerLabBridgeCommit";
   });
   call(transaction,"addTransactionCommittedListener",new Class<?>[]{Executor.class,listener},(Executor)Runnable::run,callback);
   submittedAt=SystemClock.elapsedRealtime();submitted=true;call(transaction,"apply",new Class<?>[]{});
   log("ARM_SUBMITTED; waiting for commit; seven-second removal watchdog armed");
  }catch(Exception e){log("ARM_REJECTED "+root(e));close();throw e;}
  finally{if(transaction!=null)try{call(transaction,"close",new Class<?>[]{});}catch(Exception ignored){}}
 }
 /** Follow physical panels when Android exchanges logical layer stacks. */
 synchronized void followPhysicalStacks(){
  if(closed||revealSubmitted||removalSubmitted)return;Object transaction=null;
  try{
   Object dm=FrameworkServices.service("display","android.hardware.display.IDisplayManager");Class<?> dc=Class.forName("android.hardware.display.IDisplayManager");
   // Captured pixels always belong to the original physical panel, including after promotion.
   Map<String,Object> containers=physicalContainers;
   Map<String,Integer> stacks=physicalStacks;
   Map<String,Integer> observed=new HashMap<>();
   boolean matchingSize=false;
   for(int id=0;id<2;id++){
    Object info=dc.getMethod("getDisplayInfo",int.class).invoke(dm,id);
    if(info==null)continue;
    String physical=String.valueOf(info.getClass().getField("uniqueId").get(info));
    observed.put(physical,info.getClass().getField("layerStack").getInt(info));
    if(sourceGeometry!=null&&containers.containsKey(physical))matchingSize=sameGeometry(sourceGeometry,info);
   }
   boolean duplicateStack=new HashSet<Integer>(observed.values()).size()!=observed.size();
   if(sourceGeometry!=null){
    // D0 can briefly acquire the new physical ID while retaining the old dimensions.
    // Detach our one image during an ambiguous read, then reattach at its native size.
    if(observed.size()!=2||duplicateStack||!matchingSize||!observed.containsKey(peerPhysical))observed.clear();
   }else if(duplicateStack)return;
   for(String physical:containers.keySet()){
    Integer stack=observed.get(physical);if(stack==null)stack=-1; // Detach a vanished panel's shield.
    if(stack.equals(stacks.get(physical)))continue;
    if(transaction==null)transaction=tc.getConstructor().newInstance();
    call(transaction,"setLayerStack",new Class<?>[]{sc,int.class},containers.get(physical),stack);
   }
   if(transaction!=null){call(transaction,"apply",new Class<?>[]{});
    for(String physical:containers.keySet())stacks.put(physical,observed.containsKey(physical)?observed.get(physical):-1);
    log("SCREENSHOT_RETARGET_SUBMITTED "+stacks+"; sampled mapping, not atomic with Android remap");
   }
  }catch(Exception e){log("FROZEN_RETARGET_PENDING "+root(e));}
  finally{if(transaction!=null)try{call(transaction,"close",new Class<?>[]{});}catch(Exception ignored){}}
 }
 /** Required display screenshot, excluding every layer owned by this bridge. */
 private void freezeFrame(Object transaction,Object container,Object info,int id,boolean live)throws Exception{
  Object shot=null,buffer=null;long began=SystemClock.elapsedRealtime();
  try{
   int w=info.getClass().getField("logicalWidth").getInt(info),h=info.getClass().getField("logicalHeight").getInt(info);
   Class<?> rect=Class.forName("android.graphics.Rect");Object crop=rect.getConstructor(int.class,int.class,int.class,int.class).newInstance(0,0,w,h);
   Class<?> wmType=Class.forName("android.view.IWindowManager");Object wm=FrameworkServices.service("window","android.view.IWindowManager");
   Object excluded=Array.newInstance(sc,surfaces.size());for(int i=0;i<surfaces.size();i++)Array.set(excluded,i,surfaces.get(i));
   DisplayCaptureApi api=DisplayCaptureApi.resolve(Class::forName,wmType,rect,excluded.getClass());
   Object b=api.constructor.newInstance();call(b,"setSourceCrop",new Class<?>[]{rect},crop);call(b,"setFrameScale",new Class<?>[]{float.class},1f);
   call(b,"setExcludeLayers",new Class<?>[]{excluded.getClass()},excluded);
   log("CAPTURE_BEGIN D"+id+" physical="+info.getClass().getField("uniqueId").get(info)+" backend="+api.name+" timeout=500ms excluded="+surfaces.size());
   try(CaptureCompletion<Object> completion=new CaptureCompletion<>(LiveB8Bridge::releaseShot)){
    Object callback=api.statusCallback?(java.util.function.ObjIntConsumer<Object>)completion::accept:(java.util.function.Consumer<Object>)(item->completion.accept(item,0));
    Object listener=api.listenerConstructor.newInstance(callback);
    try{api.capture.invoke(wm,id,call(b,"build",new Class<?>[]{}),listener);shot=completion.await(500);}
    finally{java.lang.ref.Reference.reachabilityFence(callback);java.lang.ref.Reference.reachabilityFence(listener);}
   }
   buffer=call(shot,"getHardwareBuffer",new Class<?>[]{});
   if(buffer==null)throw new IllegalStateException("No frozen buffer");
   if(Boolean.TRUE.equals(call(shot,"containsSecureLayers",new Class<?>[]{})))throw new IllegalStateException("Capture contains protected layers");
   Object dm=FrameworkServices.service("display","android.hardware.display.IDisplayManager");
   Object after=Class.forName("android.hardware.display.IDisplayManager").getMethod("getDisplayInfo",int.class).invoke(dm,id);
   if(after==null||!sameCaptureDisplay(info,after))throw new IllegalStateException("Physical display/geometry/power changed during capture");
   log("CAPTURE_READY D"+id+" elapsed="+(SystemClock.elapsedRealtime()-began)+"ms; screenshot returned, not app freshness or optical proof");
   int bw=(int)call(buffer,"getWidth",new Class<?>[]{}),bh=(int)call(buffer,"getHeight",new Class<?>[]{});
   captures++;estimatedBytes+=(long)bw*bh*4;
   if(bw!=w||bh!=h)throw new IllegalStateException("Frozen buffer geometry mismatch");
   Object colorSpace=call(shot,"getColorSpace",new Class<?>[]{});
   if(live&&!hasContent(buffer,colorSpace))throw new IOException("Source picture is dark, transparent or unreadable");
   stage(transaction,container,buffer,colorSpace,id,w,h,live);
   log("FROZEN_FRAME D"+id+" "+w+"x"+h+"; static shield until reveal, capture is not pixel readiness proof");
  }finally{if(buffer!=null)try{call(buffer,"close",new Class<?>[]{});handlesClosed++;}catch(Exception e){log("BUFFER_CLOSE_FAILED "+e);}}
 }
 // Read only a thumbnail of the source buffer before covering its physical display.
 // Ignore system bars that can remain bright over an otherwise empty surface.
 private static boolean hasContent(Object buffer,Object colorSpace){
  android.graphics.Bitmap hardware=android.graphics.Bitmap.wrapHardwareBuffer((android.hardware.HardwareBuffer)buffer,(android.graphics.ColorSpace)colorSpace);
  if(hardware==null)return false;
  android.graphics.Bitmap thumbnail=null,cpu=null;
  try{
   thumbnail=android.graphics.Bitmap.createScaledBitmap(hardware,40,40,true);
   cpu=thumbnail.copy(android.graphics.Bitmap.Config.ARGB_8888,false);
   if(cpu==null)return false;
   int[] pixels=new int[32*32];cpu.getPixels(pixels,0,32,4,4,32,32);
   return org.duofold.live.DarkFrameEvidence.usableHandoffImage(pixels,32,32);
  }finally{
   if(cpu!=null&&cpu!=thumbnail)cpu.recycle();
   if(thumbnail!=null&&thumbnail!=hardware)thumbnail.recycle();
   hardware.recycle();
  }
 }
 private void stage(Object transaction,Object container,Object buffer,Object colorSpace,int id,
                    int w,int h,boolean secure)throws Exception{
   Object builder=Class.forName("android.view.SurfaceControl$Builder").getConstructor().newInstance();
   call(builder,"setName",new Class<?>[]{String.class},"FoldPowerLabFrozen_D"+id);
   call(builder,"setBufferSize",new Class<?>[]{int.class,int.class},w,h);
   call(builder,"setHidden",new Class<?>[]{boolean.class},true);
   if(secure)call(builder,"setSecure",new Class<?>[]{boolean.class},true);
   Object layer=call(builder,"build",new Class<?>[]{});surfaces.add(layer);bufferLayers.add(layer);
   call(transaction,"reparent",new Class<?>[]{sc,sc},layer,container);
   call(transaction,"setLayer",new Class<?>[]{sc,int.class},layer,1);
   call(transaction,"setBuffer",new Class<?>[]{sc,Class.forName("android.hardware.HardwareBuffer")},layer,buffer);
   call(transaction,"setColorSpace",new Class<?>[]{sc,Class.forName("android.graphics.ColorSpace")},layer,colorSpace);
   // Arm visibility and capture exclusion together. Once ARM_COMMIT arrives,
   // a second show/exclusion transaction adds no coverage or freshness evidence.
   call(transaction,"setSkipScreenshot",new Class<?>[]{sc,boolean.class},layer,true);
   call(transaction,"show",new Class<?>[]{sc},layer);
 }
 /** Explicit visibility transaction before destruction, to test stale composition/damage. */
 synchronized void reveal(){
  if(closed||revealSubmitted)return;
  revealSubmitted=true;Object transaction=null;
  try{
   transaction=tc.getConstructor().newInstance();
   for(Object surface:surfaces)if(Boolean.TRUE.equals(call(surface,"isValid",new Class<?>[]{}))){
    call(transaction,"setAlpha",new Class<?>[]{sc,float.class},surface,0f);
    call(transaction,"hide",new Class<?>[]{sc},surface);
   }
   addCommit(transaction,()->{
    synchronized(this){
     log("REVEAL_COMMIT closed="+closed+"; screenshots hidden; callback not pixel proof");
     if(!closed&&!watchdog.isShutdown())watchdog.execute(this::close);
    }
   });
   call(transaction,"apply",new Class<?>[]{});
   log("REVEAL_SUBMITTED alpha=0 hidden; remove immediately after hide commit; original hard watchdog remains");
  }catch(Exception e){log("REVEAL_REJECTED "+root(e));close();}
  finally{if(transaction!=null)try{call(transaction,"close",new Class<?>[]{});}catch(Exception ignored){}}
 }
 private void addCommit(Object transaction,Runnable action)throws Exception{
  Class<?> listener=Class.forName("android.view.SurfaceControl$TransactionCommittedListener");
  Object callback=Proxy.newProxyInstance(listener.getClassLoader(),new Class<?>[]{listener},(proxy,method,args)->{
   if(method.getName().equals("onTransactionCommitted")){action.run();return null;}
   if(method.getName().equals("hashCode"))return System.identityHashCode(proxy);
   if(method.getName().equals("equals"))return proxy==args[0];
   return "FoldPowerLabRevealCommit";
  });
  call(transaction,"addTransactionCommittedListener",new Class<?>[]{Executor.class,listener},(Executor)Runnable::run,callback);
 }
 synchronized String resources(){return "shieldAgeMs="+(armedAt==0?0:SystemClock.elapsedRealtime()-armedAt)+" ownedHandles="+surfaces.size()+" captures="+captures+" localBufferHandlesClosed="+handlesClosed+" estimatedRGBABytes="+estimatedBytes+" removeSubmitted="+removalSubmitted+" removeCommitted="+removalCommitted+" closed="+closed+"; bytes estimated, not GPU allocation measurement";}
 private synchronized void finishRemoval(){
  if(closed)return;
  // Callback is compositor transaction evidence, not proof of reclaimed GPU memory.
  removalCommitted=true;
  for(Object surface:surfaces)try{call(surface,"release",new Class<?>[]{});}catch(Exception e){log("Handle release: "+e);}
  surfaces.clear();bufferLayers.clear();physicalContainers.clear();physicalStacks.clear();closed=true;
  log("REMOVE_COMMIT "+resources());watchdog.shutdownNow();
 }
 synchronized void close(){
  if(closed||removalSubmitted)return;committed=false;Object transaction=null;
  try{
   if(surfaces.isEmpty()){finishRemoval();return;}
   transaction=tc.getConstructor().newInstance();
   // Detach compositor buffer references in the same removal transaction.
   for(Object layer:bufferLayers)if(Boolean.TRUE.equals(call(layer,"isValid",new Class<?>[]{})))
    call(transaction,"setBuffer",new Class<?>[]{sc,Class.forName("android.hardware.HardwareBuffer")},layer,null);
   for(Object surface:surfaces)if(Boolean.TRUE.equals(call(surface,"isValid",new Class<?>[]{}))){
    call(transaction,"setAlpha",new Class<?>[]{sc,float.class},surface,0f);
    call(transaction,"hide",new Class<?>[]{sc},surface);
    call(transaction,"remove",new Class<?>[]{sc},surface);
   }
   addCommit(transaction,this::finishRemoval);
   removalSubmitted=true;
   call(transaction,"apply",new Class<?>[]{});
   log("REMOVE_SUBMITTED "+resources()+"; next shield blocked until callback");
  }catch(Exception e){
   removalSubmitted=false;log("REMOVE_PENDING "+root(e));
   if(++cleanupAttempts>=10){log("Removal retries exhausted; terminating own shell worker");android.os.Process.killProcess(android.os.Process.myPid());}
   else if(!watchdog.isShutdown())watchdog.schedule(this::close,200,TimeUnit.MILLISECONDS);
  }finally{if(transaction!=null)try{call(transaction,"close",new Class<?>[]{});}catch(Exception ignored){}}
 }
 private static boolean sameGeometry(Object before,Object after)throws Exception{
  for(String field:new String[]{"logicalWidth","logicalHeight","rotation"})
   if(before.getClass().getField(field).getInt(before)!=after.getClass().getField(field).getInt(after))return false;
  return true;
 }
 private static boolean sameCaptureDisplay(Object before,Object after)throws Exception{
  if(after==null||!Objects.equals(before.getClass().getField("uniqueId").get(before),after.getClass().getField("uniqueId").get(after))||
      !sameGeometry(before,after)||before.getClass().getField("layerStack").getInt(before)!=after.getClass().getField("layerStack").getInt(after))return false;
  return after.getClass().getField("state").getInt(after)==2&&after.getClass().getField("committedState").getInt(after)==2;
 }
 private static void releaseShot(Object shot){try{Object b=call(shot,"getHardwareBuffer",new Class<?>[]{});if(b!=null)call(b,"close",new Class<?>[]{});}catch(Exception ignored){}}
 private static Throwable root(Throwable e){while(e.getCause()!=null)e=e.getCause();return e;}
}
