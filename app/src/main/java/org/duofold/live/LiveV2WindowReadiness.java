package org.duofold.live;

import java.util.Arrays;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.duofold.live.experimental.b8.OutgoingCaptureSource;

/** A single read-only observation. A slow window dump cannot extend a panel power lease. */
public final class LiveV2WindowReadiness {
 private static final AtomicBoolean busy=new AtomicBoolean();
 private static final Executor observer=Executors.newSingleThreadExecutor(r->{
  Thread thread=new Thread(r,"Duo-live-v2-window");thread.setDaemon(true);return thread;
 });
 private LiveV2WindowReadiness(){}

 public static boolean request(String physical,BooleanSupplier current,Consumer<Boolean> done){
  if(!current.getAsBoolean()||!busy.compareAndSet(false,true))return false;
  observer.execute(()->{
   boolean ready=false;
   try{ready=drawn(physical,current);}catch(Exception unavailable){/* The bounded power tail stays in effect. */}
   finally{busy.set(false);done.accept(ready&&current.getAsBoolean());}
  });
  return true;
 }
 private static boolean drawn(String physical,BooleanSupplier current)throws Exception{
  if(!current.getAsBoolean())return false;
  OutgoingCaptureSource before=OutgoingCaptureSource.read(physical);
  if(!current.getAsBoolean())return false;
  String[] windows=EndpointWindowState.blocks(EndpointWindowTrace.dump());
  String state=before.home?HomeWindowEvidence.guard(windows,before.task,0):
      before.workspace?EndpointWindowState.workspaceGuard(windows,before.tasks,0):
                       EndpointWindowState.captureGuard(windows,before.task,0);
  if(!"READY; HAS_DRAWN".equals(state)||!current.getAsBoolean())return false;
  OutgoingCaptureSource after=OutgoingCaptureSource.read(physical);
  return before.task==after.task&&before.home==after.home&&before.workspace==after.workspace&&
      before.key.equals(after.key)&&Arrays.equals(before.tasks,after.tasks);
 }
}
