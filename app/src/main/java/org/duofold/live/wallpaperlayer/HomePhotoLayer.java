package org.duofold.live.wallpaperlayer;

import android.app.UiAutomation;
import android.app.KeyguardManager;
import android.content.*;
import android.content.pm.ResolveInfo;
import android.graphics.*;
import android.hardware.HardwareBuffer;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import java.lang.reflect.Method;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.*;

/** Own surfaces only: a negative-Z anchor under Home, and an opaque photo relative to it. */
final class HomePhotoLayer {
 final Context context;final UiAutomation automation;final Handler main;final Consumer<String> note;
 final ExecutorService worker=Executors.newSingleThreadExecutor();final AtomicBoolean querying=new AtomicBoolean();
 final Map<Integer,Entry> entries=new HashMap<>();final Map<Integer,Entry> pending=new HashMap<>();
 final IntFunction<SurfaceControl> photoParent;final WindowAttachment attachment;final Method relative,layerStack;
 final Map<Integer,Integer> attempts=new HashMap<>();
 volatile boolean closed;volatile String status="Home photo waiting for launcher";
 final Map<Integer,Long> retryAt=new HashMap<>();
 long windowRevision,nextHeartbeat;boolean refreshAgain;
 final Map<Integer,Entry> bridges=new HashMap<>();final Map<Integer,Long> homeSeen=new HashMap<>();final Set<Integer> bridgeDisplays=new HashSet<>();
 volatile long bridgeEpoch;final WakeBridgePolicy bridgePolicy=new WakeBridgePolicy();boolean bridgeTickQueued,bridgeExpiryQueued;long bridgePollUntil;
 final Map<Integer,Target> activeHomeWindows=new HashMap<>();long unlockedAt=-1;
 boolean homeVerified(Entry e){return WakeHomeHandoffPolicy.ready(e.home.ready(bridgeEpoch,false),homeSeen.getOrDefault(e.target.display,-1L),SystemClock.elapsedRealtime())&&unlockedAt>=0&&homeSeen.getOrDefault(e.target.display,-1L)>=unlockedAt&&e.target.equals(activeHomeWindows.get(e.target.display));}
 volatile boolean prepareBeforeUnlock;long homeWaitStarted=-1;boolean homeRetryQueued;String lastWakeSnapshot="";
 void syncWakeTest(){
  boolean selected=WakePreparationTest.enabled(context);if(selected==prepareBeforeUnlock)return;
  prepareBeforeUnlock=selected;resetBridges();
  if(selected){
   // A previous debug OFF cycle may leave an attachment tied to a retired Home surface.
   // Rebuild our own Home layers; callbacks for retired entries are ignored by identity.
   for(Entry e:pending.values())e.close();pending.clear();
   for(Entry e:entries.values())e.close();entries.clear();
   attempts.clear();retryAt.clear();activeHomeWindows.clear();
   note.accept("Wake photo Home attachments reset on re-enable");requestRefresh();
  }
  note.accept("Wake preparation test "+(selected?"ON; go Home, lock, then wake":"OFF; test bridge removed"));
 }
 volatile boolean secondaryParked;
 void setSecondaryParked(boolean park){
  if(secondaryParked==park)return;
  secondaryParked=park;
  // Invalidate any worker sample that began before the change. Retiring our
  // D1 entries also cancels every pending attachment or compositor callback.
  windowRevision++;
  if(park){
   Entry pendingHome=pending.remove(1);
   if(pendingHome!=null){attempts.remove(pendingHome.target.window);pendingHome.close();}
   Entry home=entries.remove(1);
   if(home!=null){attempts.remove(home.target.window);home.close();}
   finishBridge(1,"secondary parked");
   retryAt.remove(1);bridgeAttempts.remove(1);homeSeen.remove(1);
   activeHomeWindows.remove(1);preparedHomeWindows.remove(1);
  }
  requestRefresh();
 }
 boolean keyguardLocked(){return context.getSystemService(KeyguardManager.class).isKeyguardLocked();}
 void finishBridge(int display,String reason){
  bridgeDisplays.remove(display);Entry e=bridges.remove(display);if(e!=null){e.close();note.accept("Wake photo bridge removed: "+reason+" display="+display);}
 }
 void resetBridges(){preparedHomeWindows.clear();bridgeAttempts.clear();bridgeEpoch++;unlockedAt=-1;homeWaitStarted=-1;homeRetryQueued=false;lastWakeSnapshot="";main.removeCallbacks(bridgeTick);bridgeTickQueued=false;bridgeExpiryQueued=false;for(Entry e:bridges.values())e.close();bridges.clear();bridgeDisplays.clear();bridgePolicy.reset();}
 void pollBridge(){
  if(closed||bridgeTickQueued||bridgeDisplays.isEmpty())return;bridgePollUntil=SystemClock.elapsedRealtime()+2000;bridgeTickQueued=true;
  main.post(bridgeTick);
 }
 final Runnable bridgeTick=new Runnable(){public void run(){
  bridgeTickQueued=false;if(closed||bridgeDisplays.isEmpty()||(!context.getSystemService(PowerManager.class).isInteractive()&&!keyguardLocked()))return;
  long now=SystemClock.elapsedRealtime();boolean locked=keyguardLocked();
  if(!locked&&unlockedAt<0)unlockedAt=now;
  WakeBridgePolicy.State bridgeState=bridgePolicy.observe(locked,now,prepareBeforeUnlock);
  if(bridgeState==WakeBridgePolicy.State.SHOW&&!bridgeExpiryQueued){
   bridgeExpiryQueued=true;long epoch=bridgeEpoch;
   main.postDelayed(()->endBridgeHold(epoch),WakeBridgePolicy.HOLD_MS);
  }
  if(bridgeState==WakeBridgePolicy.State.EXPIRED){endBridgeHold(bridgeEpoch);return;}
  for(Entry e:new ArrayList<>(bridges.values()))if(e.bridgeReady&&!e.released){
   boolean show=bridgeState==WakeBridgePolicy.State.SHOW||bridgeState==WakeBridgePolicy.State.PRELOCK_SHOW;
   if(show!=e.bridgeShown)try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
    geometry(tx,e);tx.setVisibility(e.photo,show);
    final boolean beforeUnlock=locked;final long epoch=bridgeEpoch;
    tx.addTransactionCommittedListener(command->main.post(command),()->{if(!closed&&epoch==bridgeEpoch)note.accept("Wake photo bridge transaction committed; show="+show+"; submittedWhileLocked="+beforeUnlock+"; display="+e.target.display+"; not optical proof");});
    tx.apply();e.bridgeShown=show;if(show&&!locked)bridgePolicy.shown(SystemClock.elapsedRealtime());note.accept("Wake photo bridge "+(show?"shown":"hidden")+" display="+e.target.display+"; locked="+locked);
   }catch(Throwable error){retryBridge(e.target.display,"placement failed: "+failure(error));}
  }
  if(now<bridgePollUntil&&(!locked||context.getSystemService(PowerManager.class).isInteractive())){bridgeTickQueued=true;main.postDelayed(this,32);}
 }};
 final Map<Integer,Integer> bridgeAttempts=new HashMap<>();
 void retryBridge(int display,String reason){
  Entry previous=bridges.remove(display);if(previous!=null)previous.close();
  long epoch=bridgeEpoch;
  if(prepareBeforeUnlock&&keyguardLocked()&&bridgeAttempts.getOrDefault(display,0)<2){
   main.postDelayed(()->{if(!closed&&epoch==bridgeEpoch&&keyguardLocked())requestRefresh();},64);
  }
  // A missing lock window cannot disqualify the independently attached Home photo.
  noteWakeSnapshot("lock bridge waiting: "+reason+"; display="+display);
 }
 void prepareBridge(Target target){
  if(closed||(secondaryParked&&target.display==1)||!bridgeDisplays.contains(target.display)||!keyguardLocked())return;
  Entry old=bridges.get(target.display);
  if(old!=null){
   if(old.target.equals(target))return;
   // A new SystemUI window cannot reuse the previous lock anchor.
   bridges.remove(target.display);old.close();
  }
  if(bridgeAttempts.getOrDefault(target.display,0)>=2)return;
  Entry e=null;
  try{
   SurfaceControl parent=photoParent.apply(target.display);if(parent==null||!parent.isValid()){if(prepareBeforeUnlock)noteWakeSnapshot("preparation waiting: native photo parent unavailable; display="+target.display);return;}
   bridgeAttempts.merge(target.display,1,Integer::sum);
   e=new Entry(target,new SurfaceControl.Builder().setName("Duo wake bridge anchor").setBufferSize(1,1).setHidden(true).build());
   bridges.put(target.display,e);
   e.photo=new SurfaceControl.Builder().setName("Duo wake bridge photo").setParent(parent).setBufferSize(hardware.getWidth(),hardware.getHeight()).setOpaque(true).setHidden(true).build();
   try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){tx.setLayer(e.anchor,-1).setVisibility(e.anchor,true);relative.invoke(tx,e.photo,e.anchor,1);tx.setBuffer(e.photo,buffer);geometry(tx,e);tx.apply();}
   Entry next=e;long epoch=bridgeEpoch;
   main.postDelayed(()->bridgeReply(next,epoch,next.request.timeout(SystemClock.elapsedRealtime())),5000);
   attachment.request(target.window,e.anchor,main,result->bridgeReply(next,epoch,next.request.reply(SystemClock.elapsedRealtime(),result)));
  }catch(Throwable error){retryBridge(target.display,failure(error));}
 }
 void bridgeReply(Entry e,long epoch,AttachmentRequest.Result outcome){
  if(outcome==AttachmentRequest.Result.IGNORED)return;
  if(closed||epoch!=bridgeEpoch||bridges.get(e.target.display)!=e){e.close();return;}
  if(outcome!=AttachmentRequest.Result.SUCCESS){retryBridge(e.target.display,"attachment "+outcome);return;}
  e.bridgeReady=true;note.accept("Wake photo bridge prepared hidden below SystemUI; display="+e.target.display+" window="+e.target.window);
  // Do not wait for a pending 32 ms poll to show the pre-unlock photo.
  main.removeCallbacks(bridgeTick);bridgeTickQueued=false;pollBridge();
 }
 void endBridgeHold(long epoch){
  if(closed||epoch!=bridgeEpoch)return;
  long remaining=bridgePolicy.remaining(SystemClock.elapsedRealtime());
  if(remaining>0){main.postDelayed(()->endBridgeHold(epoch),remaining);return;}
  for(int display:new ArrayList<>(bridgeDisplays)){
   Entry home=entries.get(display);
   if(!keyguardLocked()&&home!=null&&home.home.ready(epoch,false)&&(!prepareBeforeUnlock||homeVerified(home)))homeReady(home);
   else if(prepareBeforeUnlock){
    long now=SystemClock.elapsedRealtime();if(homeWaitStarted<0)homeWaitStarted=now;
    if(now-homeWaitStarted>=WakeHomeHandoffPolicy.MAX_EXTRA_WAIT_MS)finishBridge(display,"bounded Home readiness timeout; no verified handoff");
    else {noteWakeSnapshot("Home handoff waiting; display="+display+"; home="+(home!=null)+"; committedThisWake="+(home!=null&&home.home.ready(epoch,false))+"; locked="+keyguardLocked());requestRefresh();queueHomeRetry(epoch);}
   }else finishBridge(display,"1000 ms hold complete; Home unavailable");
  }
 }
 void noteWakeSnapshot(String text){if(!text.equals(lastWakeSnapshot)){lastWakeSnapshot=text;note.accept("Wake photo "+text);}}
 void queueHomeRetry(long epoch){if(homeRetryQueued)return;homeRetryQueued=true;main.postDelayed(()->{if(closed||epoch!=bridgeEpoch)return;homeRetryQueued=false;endBridgeHold(epoch);},500);}
 void commitHome(Entry e){
  if(e.released||closed||!canAttachHome(e.target))return;
  long epoch=bridgeEpoch;
  boolean locked=keyguardLocked();
  if(!e.home.bound(epoch,locked))return;
  if(e.home.ready(epoch,locked)){if(!locked)homeReady(e);return;}
  if(e.commitEpoch!=epoch||e.commitLocked!=locked){
   e.commitEpoch=epoch;e.commitLocked=locked;e.commitAttempts=0;e.commitPending=false;
  }
  if(e.commitPending||e.commitAttempts>=3)return;
  int attempt=++e.commitAttempts;
  e.commitPending=true;
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   geometry(tx,e);relative.invoke(tx,e.photo,e.anchor,1);tx.setAlpha(e.photo,1f).setVisibility(e.photo,true);
   tx.addTransactionCommittedListener(command->main.post(command),()->{
    if(closed||epoch!=bridgeEpoch||e.released||entries.get(e.target.display)!=e||e.commitAttempts!=attempt||e.commitEpoch!=epoch||e.commitLocked!=locked)return;
    e.commitPending=false;
    if(keyguardLocked()!=locked||!canAttachHome(e.target))return;
    e.home.committed(epoch,locked);
    note.accept("Wake photo Home transaction committed; epoch="+epoch+"; display="+e.target.display+"; window="+e.target.window+"; locked="+keyguardLocked());
    homeReady(e);
   });
   tx.apply();
  }catch(Throwable error){note.accept("Wake photo Home commit failed: "+failure(error));}
  main.postDelayed(()->{
   if(closed||e.released||epoch!=bridgeEpoch||entries.get(e.target.display)!=e||
     !e.commitPending||e.commitEpoch!=epoch||e.commitLocked!=locked||e.commitAttempts!=attempt)return;
   e.commitPending=false;
   commitHome(e);
  },HomePhotoPolicy.reattachDelay(attempt));
 }
 void homeReady(Entry e){
  if(keyguardLocked()||!bridgeDisplays.contains(e.target.display))return;
  if(prepareBeforeUnlock){
   long seen=homeSeen.getOrDefault(e.target.display,-1L);
   if(!homeVerified(e)){noteWakeSnapshot("Home readiness pending; display="+e.target.display+"; committedThisWake="+(e.home.ready(bridgeEpoch,false))+"; activeHomeSample="+seen);queueHomeRetry(bridgeEpoch);return;}
  }else e.home.committed(bridgeEpoch,false);
  if(bridgePolicy.remaining(SystemClock.elapsedRealtime())>0){
   Entry held=bridges.get(e.target.display);
   if(held!=null&&held.bridgeReady)try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
    geometry(tx,held);relative.invoke(tx,held.photo,e.anchor,1);tx.setVisibility(held.photo,true).apply();
    if(!held.bridgeShown){held.bridgeShown=true;bridgePolicy.shown(SystemClock.elapsedRealtime());note.accept("Wake photo bridge shown under Home; full 1000 ms hold display="+e.target.display);}
   }catch(Throwable error){note.accept("Wake photo hold parent waiting: "+failure(error));}
   pollBridge();return;
  }
  // Put the Home photo in place and hide the bridge in the same compositor transaction.
  Entry bridge=bridges.get(e.target.display);
  if(bridge!=null&&bridge.handoffPending)return;
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   geometry(tx,e);relative.invoke(tx,e.photo,e.anchor,1);tx.setVisibility(e.photo,true);
   if(bridge!=null&&bridge.photo!=null)tx.setVisibility(bridge.photo,false);
   if(prepareBeforeUnlock&&bridge!=null){
    bridge.handoffPending=true;long epoch=bridgeEpoch;
    tx.addTransactionCommittedListener(command->main.post(command),()->{if(closed||epoch!=bridgeEpoch||bridges.get(e.target.display)!=bridge)return;note.accept("Wake photo atomic Home handoff committed; display="+e.target.display);finishBridge(e.target.display,"Home photo committed and active; atomic handoff committed");});
    tx.apply();main.postDelayed(()->{if(!closed&&epoch==bridgeEpoch&&bridges.get(e.target.display)==bridge)finishBridge(e.target.display,"handoff commit callback timeout; cleanup");},WakeHomeHandoffPolicy.MAX_EXTRA_WAIT_MS);
   }else {tx.apply();finishBridge(e.target.display,"Home handoff after full 1000 ms hold");}
  }catch(Throwable error){
   noteWakeSnapshot("atomic Home handoff failed: "+failure(error));
   if(bridge!=null)bridge.handoffPending=false;
   long now=SystemClock.elapsedRealtime();if(homeWaitStarted<0)homeWaitStarted=now;
   if(now-homeWaitStarted>=WakeHomeHandoffPolicy.MAX_EXTRA_WAIT_MS)finishBridge(e.target.display,"bounded handoff failure cleanup");
   else{requestRefresh();queueHomeRetry(bridgeEpoch);}
  }
 }
 PanelPhotos album;
 Bitmap hardware;HardwareBuffer buffer;PhotoBuffer pixels;
 HomePhotoLayer(Context c,UiAutomation a,Handler h,Consumer<String> n,Bitmap photo,IntFunction<SurfaceControl> parent)throws Exception{
  context=c;automation=a;main=h;note=n;photoParent=parent;
  attachment=new WindowAttachment(a);
  relative=SurfaceControl.Transaction.class.getMethod("setRelativeLayer",SurfaceControl.class,SurfaceControl.class,int.class);
  layerStack=SurfaceControl.Transaction.class.getMethod("setLayerStack",SurfaceControl.class,int.class);
  prepareBeforeUnlock=WakePreparationTest.enabled(context);
  setPhoto(photo);
 }
 long wakeGeneration;volatile long wakePreparationUntil;boolean reattachQueued, recoverLockedHome;
 void start(){
  // The host can restart after SCREEN_OFF. Recover eligibility only if both the
  // current foreground task and its full-size window identify the launcher.
  recoverLockedHome=prepareBeforeUnlock&&keyguardLocked();
  if(recoverLockedHome)refreshWakeWindow();else requestRefresh();
 }
 void windowChanged(){
  windowRevision++;
  if(closed||reattachQueued)return;reattachQueued=true;
  // The launcher can swap its surface in the first unlock frame. During
  // this short window use the alpha.5 immediate callback, not the idle debounce.
  boolean waking=preparingWake();
  main.postDelayed(()->{
   reattachQueued=false;if(closed)return;
   if(waking)refreshAttachments();
   requestRefresh();
  },waking?0:48);
 }
 boolean preparingWake(){
  return prepareBeforeUnlock&&SystemClock.elapsedRealtime()<wakePreparationUntil;
 }
 // A request sent under keyguard can outlive unlock by five seconds.
 // Discard only unfinished work. Keep any committed Home surface visible.
 void discardLockedRequests(){
  if(!prepareBeforeUnlock||keyguardLocked())return;
  for(Entry e:entries.values())if(e.requestedLocked&&e.rebind!=null){
   e.rebind.cancel();e.rebind=null;e.nextRebind=0;
  }
  for(Entry e:new ArrayList<>(pending.values()))if(e.requestedLocked){
   pending.remove(e.target.display);attempts.remove(e.target.window);e.close();
  }
 }
 void refreshAttachments(){
  discardLockedRequests();
  for(Entry e:new ArrayList<>(entries.values()))reattach(e);
  pollBridge();
 }
 void heartbeat(){
  long now=SystemClock.elapsedRealtime();
  if(closed||now<nextHeartbeat||keyguardLocked())return;
  nextHeartbeat=now+(activeHomeWindows.isEmpty()?5000:1000);
  requestRefresh();
 }
 void screenEvent(String action){
  syncWakeTest();
  windowRevision++;
  // A failed rebind while Home had no surface must not delay a new wake by 2 s.
  retryAt.clear();attempts.clear();
  for(Entry e:entries.values()){e.nextRebind=0;e.rebindFailures=0;if(Intent.ACTION_SCREEN_OFF.equals(action)&&e.rebind!=null){e.rebind.cancel();e.rebind=null;}}
  if(Intent.ACTION_SCREEN_OFF.equals(action)){
   Set<Integer> previousEligible=new HashSet<>(bridgeDisplays);
   previousEligible.addAll(activeHomeWindows.keySet());
   // A transient empty window list can precede SCREEN_OFF. Re-check
   // the actual foreground task and the full-size launcher on this wake.
   recoverLockedHome=prepareBeforeUnlock;activeHomeWindows.clear();
   for(Entry e:pending.values())e.close();pending.clear();
   resetBridges();long now=SystemClock.elapsedRealtime();
   bridgeDisplays.addAll(WakeEligibilityPolicy.sleeping(homeSeen,previousEligible,now));
   note.accept("Wake photo sleep eligibility; epoch="+bridgeEpoch+"; displays="+bridgeDisplays+"; recentHome="+homeSeen);
   // Prepare while dark too: waiting for SCREEN_ON can expose Samsung's first frame.
  }
  if(!Intent.ACTION_SCREEN_OFF.equals(action))discardLockedRequests();
  if(Intent.ACTION_SCREEN_ON.equals(action)&&prepareBeforeUnlock&&keyguardLocked())recoverLockedHome=true;
  if(Intent.ACTION_USER_PRESENT.equals(action)){if(unlockedAt<0)unlockedAt=SystemClock.elapsedRealtime();bridgePolicy.unlocked(SystemClock.elapsedRealtime());}
  refreshWakeWindow();
 }
 void refreshWakeWindow(){
  long generation=++wakeGeneration;wakePreparationUntil=SystemClock.elapsedRealtime()+2000;
  pollBridge();requestRefresh();
  // 3.5.5-alpha.5 retried existing attachments at 0/32/100/250/500 ms.
  // Retain the later fallback checks for slow native Home restoration.
  for(int delay:new int[]{0,32,100,250,500,1000,1800})main.postDelayed(()->{
   if(closed||generation!=wakeGeneration)return;
   if(delay>500&&bridgeDisplays.isEmpty()&&!activeHomeWindows.isEmpty())return;
   if(prepareBeforeUnlock)refreshAttachments();
   requestRefresh();
  },delay);
 }
 void reattach(Entry e){
  if(closed||e.released||!canAttachHome(e.target)||boundForWindowState(e)||e.rebind!=null||
      SystemClock.elapsedRealtime()<e.nextRebind)return;
  e.nextRebind=SystemClock.elapsedRealtime()+(preparingWake()?32:HomePhotoPolicy.reattachDelay(0));
  e.requestedLocked=keyguardLocked();
  AttachmentRequest request=new AttachmentRequest(SystemClock.elapsedRealtime());e.rebind=request;
  main.postDelayed(()->rebound(e,request,request.timeout(SystemClock.elapsedRealtime()),-1),5000);
  try{attachment.request(e.target.window,e.anchor,main,result->rebound(e,request,request.reply(SystemClock.elapsedRealtime(),result),result));}
  catch(Throwable error){request.cancel();e.rebind=null;deferReattach(e);status="Home photo reattachment failed: "+failure(error);note.accept(status);}
 }
 void deferReattach(Entry e) {
        e.rebindFailures = Math.min(4, e.rebindFailures + 1);
        e.nextRebind = SystemClock.elapsedRealtime() + (preparingWake()?32L << (e.rebindFailures-1):HomePhotoPolicy.reattachDelay(e.rebindFailures));
    }
 void rebound(Entry e,AttachmentRequest request,AttachmentRequest.Result outcome,int result){
  if(outcome==AttachmentRequest.Result.IGNORED||e.rebind!=request)return;
  e.rebind=null;if(closed||e.released||entries.get(e.target.display)!=e||!canAttachHome(e.target))return;
  if(outcome!=AttachmentRequest.Result.SUCCESS){deferReattach(e);status="Wake photo Home reattachment "+outcome+" ("+result+")";note.accept(status);return;}
  e.rebindFailures=0;e.nextRebind=0;retryAt.remove(e.target.display);attempts.remove(e.target.window);bound(e);refreshGeometry();if(prepareBeforeUnlock)commitHome(e);else homeReady(e);status="Home photo attachment acknowledged; display="+e.target.display+" window="+e.target.window+"; compositor visibility requires trace";note.accept(status);
 }
 // Read the frontmost visible task on each display. Samsung Recents and Home
 // share a package; only the resolved Home activity (including its alias) qualifies.
 private record Foreground(String pkg,boolean home,boolean opaqueApp) {}
 private Map<Integer,Foreground> foregroundTasks(ResolveInfo home){
  Map<Integer,Foreground> result=new HashMap<>();
  Map<Integer,Integer> positions=new HashMap<>();
  try{
   Object manager=Class.forName("android.app.ActivityTaskManager").getMethod("getService").invoke(null);
   Class<?> api=Class.forName("android.app.IActivityTaskManager");
   for(Object root:(List<?>)api.getMethod("getAllRootTaskInfos").invoke(manager)){
    Class<?> type=root.getClass();int id=type.getField("displayId").getInt(root);
    if(id<0||id>1||(secondaryParked&&id==1)||!type.getField("visible").getBoolean(root))continue;
    int position=type.getField("position").getInt(root);
    if(position<=positions.getOrDefault(id,-1))continue;
    positions.put(id,position);
    ComponentName top=(ComponentName)type.getField("topActivity").get(root);
    Object config=type.getField("configuration").get(root);
    Object window=config.getClass().getField("windowConfiguration").get(config);
    int activityType=(int)window.getClass().getMethod("getActivityType").invoke(window);
    boolean atHome=top!=null&&activityType==2&&HomePhotoPolicy.homeActivity(home.activityInfo.packageName,
      home.activityInfo.name,home.activityInfo.targetActivity,top.getPackageName(),top.getClassName());
    boolean opaque=false;
    if(id==0&&top!=null&&activityType==1&&!home.activityInfo.packageName.equals(top.getPackageName())&&
       !"com.android.systemui".equals(top.getPackageName())){
     try{
      opaque=(int)window.getClass().getMethod("getWindowingMode").invoke(window)==1&&
          !type.getField("isTopActivityTransparent").getBoolean(root)&&
          !type.getField("isActivityStackTransparent").getBoolean(root)&&
          !type.getField("isTopActivityNoDisplay").getBoolean(root);
     }catch(ReflectiveOperationException unavailable){/* Leave the photo eligible. */}
    }
    result.put(id,new Foreground(top==null?null:top.getPackageName(),atHome,opaque));
   }
  }catch(ReflectiveOperationException|RuntimeException unavailable){result.clear();}
  return result;
 }
 void requestRefresh(){
  if(closed)return;
  if(!querying.compareAndSet(false,true)){refreshAgain=true;return;}
  final long revision=windowRevision;final boolean recovering=recoverLockedHome;
  try{worker.execute(()->{try{
   if(!context.getSystemService(PowerManager.class).isInteractive()&&!(prepareBeforeUnlock&&keyguardLocked()&&SystemClock.elapsedRealtime()<wakePreparationUntil))return;
   ResolveInfo home=context.getPackageManager().resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
   if(home==null||home.activityInfo==null){main.post(()->status="Home photo: default launcher unavailable");return;}
   String pkg=home.activityInfo.packageName;
   Map<Integer,Foreground> foreground=keyguardLocked()&&!recovering?Collections.emptyMap():foregroundTasks(home);
   Set<String> focusedPrimaryApps=new HashSet<>();
   Map<Integer,Target> sampledHomeWindows=new HashMap<>();ArrayList<Target> targets=new ArrayList<>(),lockTargets=new ArrayList<>();Set<Integer> activeHome=new HashSet<>(),otherActive=new HashSet<>(),ambiguous=new HashSet<>();boolean locked=keyguardLocked();long sampled=SystemClock.elapsedRealtime(),epoch=bridgeEpoch;
   android.util.SparseArray<List<AccessibilityWindowInfo>> windows=automation.getWindowsOnAllDisplays();
   for(int i=0;i<windows.size();i++)for(AccessibilityWindowInfo w:windows.valueAt(i))try{
    if(secondaryParked&&w.getDisplayId()==1)continue;
    if((w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION&&w.getType()!=AccessibilityWindowInfo.TYPE_SYSTEM)||w.getDisplayId()<0||w.getDisplayId()>1)continue;
    boolean app=w.getType()==AccessibilityWindowInfo.TYPE_APPLICATION;
    if(app?(locked?!prepareBeforeUnlock:(!w.isActive()&&!w.isFocused())):(!locked||!w.isFocused()))continue;
    AccessibilityNodeInfo root=w.getRoot(0);if(root==null)continue;
    String windowPackage;try{windowPackage=String.valueOf(root.getPackageName());}finally{root.recycle();}
    if(app&&w.getDisplayId()==0)focusedPrimaryApps.add(windowPackage);
    Foreground front=foreground.get(w.getDisplayId());
    Boolean verified=front==null?null:front.home();
    // The launcher window itself identifies Home during unlock. The task service
    // can still be unavailable even after this window has focus.
    boolean matches=app&&pkg.equals(windowPackage)&&!Boolean.FALSE.equals(verified);
    boolean lockWindow=locked&&w.getType()==AccessibilityWindowInfo.TYPE_SYSTEM&&"com.android.systemui".equals(windowPackage)&&w.isFocused();
    if(!locked&&!matches&&app&&(Boolean.FALSE.equals(verified)||!pkg.equals(windowPackage)))otherActive.add(w.getDisplayId());
    if(!matches&&!lockWindow)continue;
    Rect bounds=new Rect();w.getBoundsInScreen(bounds);
    Display d=context.getSystemService(DisplayManager.class).getDisplay(w.getDisplayId());if(d==null||!d.isValid())continue;
    Point size=new Point();d.getRealSize(size);
    if(!HomePhotoPolicy.accepts(bounds.width(),bounds.height(),size.x,size.y))continue;
    String physical=PhotoDisplay.physical(d);
    if(matches){
     Target target=new Target(w.getId(),w.getDisplayId(),pkg,physical);
     Target previous=sampledHomeWindows.put(target.display,target);
     if(previous!=null&&!previous.equals(target))ambiguous.add(target.display);
     activeHome.add(target.display);targets.add(target);
    }else lockTargets.add(new Target(w.getId(),w.getDisplayId(),windowPackage,physical));
   }finally{w.recycle();}
   ambiguous.addAll(otherActive);
   activeHome.removeAll(ambiguous);
   for(int id:ambiguous)sampledHomeWindows.remove(id);
   targets.removeIf(target->ambiguous.contains(target.display));
   main.post(()->{if(closed||revision!=windowRevision||epoch!=bridgeEpoch||locked!=keyguardLocked())return;
    if(!locked&&!keyguardLocked()&&context.getSystemService(PowerManager.class).isInteractive()){
     recoverLockedHome=false;
     Foreground primary=foreground.get(0);
     if(primary!=null && (primary.home() || focusedPrimaryApps.size()==1 && focusedPrimaryApps.contains(primary.pkg())))
      WallpaperProbeSurfaces.foreground(this,primary.opaqueApp(),sampled);
     else WallpaperProbeSurfaces.uncertainForeground(this,sampled);
     activeHomeWindows.clear();activeHomeWindows.putAll(sampledHomeWindows);
     // An empty accessibility sample during teardown is not evidence of another app.
     // Keep only the timestamp (not active readiness); SCREEN_OFF still bounds its age.
     WakeEligibilityPolicy.remember(homeSeen,activeHome,otherActive,sampled);
     for(int id:otherActive){
      Entry pendingHome=pending.remove(id);if(pendingHome!=null)pendingHome.close();
      Entry previous=entries.remove(id);if(previous!=null)previous.close();
     }
     for(int id:new ArrayList<>(bridgeDisplays))if(otherActive.contains(id)&&!activeHome.contains(id))finishBridge(id,"Another app active");
    }
    if(epoch==bridgeEpoch&&prepareBeforeUnlock&&!bridgeDisplays.isEmpty())noteWakeSnapshot("window sample; epoch="+epoch+"; locked="+locked+"; activeHome="+activeHome+"; otherApp="+otherActive+"; HomeTargets="+targets.size()+"; lockTargets="+lockTargets.size()+"; bridges="+bridges.keySet());
    if(locked){
     preparedHomeWindows.clear();
     for(Target t:targets){
      Foreground front=foreground.get(t.display);
      if(recovering&&front!=null&&front.home())bridgeDisplays.add(t.display);
      if(bridgeDisplays.contains(t.display))preparedHomeWindows.put(t.display,t);
     }
    }
    else preparedHomeWindows.clear();
    if(epoch==bridgeEpoch){for(Target t:lockTargets)prepareBridge(t);for(Target t:targets)ensure(t);}
   });
  }catch(Throwable e){main.post(()->{if(!closed)status="Home photo lookup waiting: "+e.getClass().getSimpleName();});}finally{main.post(()->{querying.set(false);if(refreshAgain){refreshAgain=false;requestRefresh();}});}});}catch(RejectedExecutionException ignored){querying.set(false);}
 }
 final Map<Integer,Target> preparedHomeWindows=new HashMap<>();
 boolean boundForWindowState(Entry e){return e.home.bound(bridgeEpoch,keyguardLocked());}
 void bound(Entry e){
  e.home.attached(bridgeEpoch,e.requestedLocked||keyguardLocked());
 }
 boolean canAttachHome(Target target){
  if(secondaryParked&&target.display==1)return false;
  boolean locked=keyguardLocked();
  Target observed=(locked?preparedHomeWindows:activeHomeWindows).get(target.display);
  return WakeHomeHandoffPolicy.canAttach(locked,prepareBeforeUnlock,bridgeDisplays.contains(target.display),target.equals(observed));
 }
 void ensure(Target target){
  if(closed||!canAttachHome(target)||
     SystemClock.elapsedRealtime()<retryAt.getOrDefault(target.display,0L))return;
  Entry old=entries.get(target.display);
  if(old!=null&&old.target.window==target.window&&old.target.physical.equals(target.physical)){
   if(!boundForWindowState(old))reattach(old);
   else if(prepareBeforeUnlock&&!old.home.ready(bridgeEpoch,keyguardLocked()))commitHome(old);
   else if(bridgeDisplays.contains(target.display))homeReady(old);
   return;
  }
  Entry flight=pending.get(target.display);
  if(flight!=null){
   if(flight.target.window==target.window&&flight.target.physical.equals(target.physical))return;
   pending.remove(target.display);flight.close();
  }
  if(attempts.getOrDefault(target.window,0)>=3)return;
  Entry e=null;
  try{
   SurfaceControl parent=photoParent.apply(target.display);
   if(parent==null||!parent.isValid())return;
   SurfaceControl anchor=new SurfaceControl.Builder().setName("Duo Home wallpaper anchor").setBufferSize(1,1).setHidden(true).build();
   e=new Entry(target,anchor);e.requestedLocked=keyguardLocked();pending.put(target.display,e);
   e.photo=new SurfaceControl.Builder().setName("Duo Home transition photo").setParent(parent).setBufferSize(hardware.getWidth(),hardware.getHeight()).setOpaque(true).setHidden(true).build();
   try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){tx.setLayer(anchor,-1).setVisibility(anchor,true).apply();}
   Entry next=e;
   if(attempts.size()>16)attempts.clear();
   attempts.put(target.window,attempts.getOrDefault(target.window,0)+1);
   status="Home photo attaching: window="+target.window+" display="+target.display;
   main.postDelayed(()->complete(next,next.request.timeout(SystemClock.elapsedRealtime()),-1),5000);
   String sent=attachment.request(target.window,anchor,main,result->complete(next,next.request.reply(SystemClock.elapsedRealtime(),result),result));
   note.accept("Home photo direct attachment sent: "+target.pkg+" "+sent+" display="+target.display);
  }catch(Throwable error){if(e!=null){pending.remove(target.display);e.close();}retryAt.put(target.display,SystemClock.elapsedRealtime()+(preparingWake()?64:5000));status="Home photo unavailable; existing wallpaper retained: "+failure(error);note.accept(status);}
 }
 void complete(Entry e,AttachmentRequest.Result outcome,int result){
  if(outcome==AttachmentRequest.Result.IGNORED)return;
  if(closed||pending.get(e.target.display)!=e){e.close();return;}
  pending.remove(e.target.display);
  if(!canAttachHome(e.target)){e.close();return;}
  if(outcome!=AttachmentRequest.Result.SUCCESS){e.close();retryAt.put(e.target.display,SystemClock.elapsedRealtime()+(preparingWake()?64:5000));status="Home photo "+(outcome==AttachmentRequest.Result.TIMED_OUT?"attachment timed out after 5 seconds":"attach rejected ("+result+")")+"; attempt "+attempts.getOrDefault(e.target.window,0)+"/3; existing wallpaper retained";note.accept(status);return;}
  Entry previous=entries.get(e.target.display);
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){
   tx.setLayer(e.anchor,-1).setVisibility(e.anchor,true);
   // Relative Z inherits hidden state, but not the launcher's alpha or transform.
   relative.invoke(tx,e.photo,e.anchor,1);
   tx.setBuffer(e.photo,buffer).setAlpha(e.photo,1f);geometry(tx,e);tx.setVisibility(e.photo,true);
   if(previous!=null)previous.detach(tx);
   tx.apply();bound(e);entries.put(e.target.display,e);retryAt.remove(e.target.display);attempts.remove(e.target.window);if(previous!=null)previous.release();
   status="Home photo attachment acknowledged; persistent photo parent on display "+e.target.display;
   note.accept(status+"; window="+e.target.window);if(prepareBeforeUnlock)commitHome(e);else homeReady(e);
  }catch(Throwable error){e.close();retryAt.put(e.target.display,SystemClock.elapsedRealtime()+(preparingWake()?64:5000));status="Home photo placement failed; existing wallpaper retained: "+failure(error);note.accept(status);}
 }
 static String failure(Throwable error){while(error instanceof java.lang.reflect.InvocationTargetException&&error.getCause()!=null)error=error.getCause();return error.getClass().getSimpleName()+": "+String.valueOf(error.getMessage());}
 long geometrySkips,geometryUpdates;
void invalidateGeometry() {
        for (Entry e : this.entries.values()) {
            e.lastGeometry = null;
        }
        for (Entry e2 : this.bridges.values()) {
            e2.lastGeometry = null;
        }
    }
String geometryReport() {
        return "geometry updates=" + this.geometryUpdates + "; unchanged skipped=" + this.geometrySkips;
    }
void geometry(SurfaceControl.Transaction tx,Entry e)throws Exception{e.lastGeometry=null;
  SurfaceControl parent=photoParent.apply(e.target.display);if(parent==null||!parent.isValid())throw new IllegalStateException("Persistent photo parent unavailable");
  tx.reparent(e.photo,parent);
  Display d=context.getSystemService(DisplayManager.class).getDisplay(e.target.display);
  if(d==null||!d.isValid()||!e.target.physical.equals(PhotoDisplay.physical(d)))throw new IllegalStateException("Physical display changed");
  Point size=new Point();d.getRealSize(size);if(size.x<=0||size.y<=0)throw new IllegalStateException("Empty display");
  int stack=PhotoDisplay.stack(d);layerStack.invoke(tx,e.photo,stack);
  Rect src=new Rect(0,0,hardware.getWidth(),hardware.getHeight());float scale=Math.max((float)size.x/src.width(),(float)size.y/src.height());
  int w=Math.min(src.width(),Math.max(1,Math.round(size.x/scale))),h=Math.min(src.height(),Math.max(1,Math.round(size.y/scale)));
  src.set((hardware.getWidth()-w)/2,(hardware.getHeight()-h)/2,(hardware.getWidth()+w)/2,(hardware.getHeight()+h)/2);
  PanelPhotos.Photo selected=album==null?null:album.forDisplay(d,size.x,size.y);
  if(selected!=null){src=selected.crop(size.x,size.y);tx.setBuffer(e.photo,selected.buffer());}else tx.setBuffer(e.photo,buffer);
  tx.setGeometry(e.photo,src,new Rect(0,0,size.x,size.y),Surface.ROTATION_0);
 }
 void refreshGeometry() {
  if(closed)return;
  syncWakeTest();
  if(entries.isEmpty()&&bridges.isEmpty())return;
  SurfaceControl.Transaction tx=null;
  Map<Entry,PhotoGeometryKey> changed=null;
  try{
   DisplayManager dm=context.getSystemService(DisplayManager.class);
   for(int pass=0;pass<2;pass++)for(Entry e:(pass==0?entries:bridges).values()){
    if(e.photo==null||e.released)continue;
    SurfaceControl parent=photoParent.apply(e.target.display);
    if(parent==null||!parent.isValid())continue;
    Display d=dm.getDisplay(e.target.display);
    if(d==null||!d.isValid()||!e.target.physical.equals(PhotoDisplay.physical(d)))continue;
    Point size=new Point();d.getRealSize(size);
    if(size.x<=0||size.y<=0)continue;
    int stack=PhotoDisplay.stack(d),rotation=d.getRotation();
    Object photo=album==null?null:album.forDisplay(d,size.x,size.y);
    if(photo==null)photo=hardware;
    if(e.lastGeometry!=null&&e.lastGeometry.matches(parent,photo,e.target.physical,size.x,size.y,rotation,stack)){
     geometrySkips++;continue;
    }
    if(tx==null){tx=new SurfaceControl.Transaction();changed=new HashMap<>();}
    geometry(tx,e);
    changed.put(e,new PhotoGeometryKey(parent,photo,e.target.physical,size.x,size.y,rotation,stack));
   }
   if(tx!=null){
    tx.apply();geometryUpdates+=changed.size();
    for(Map.Entry<Entry,PhotoGeometryKey> update:changed.entrySet())update.getKey().lastGeometry=update.getValue();
   }
  }catch(Exception error){status="Home photo geometry waiting: "+error.getClass().getSimpleName();}
  finally{if(tx!=null)tx.close();}
 }
 void setPhoto(Bitmap photo){
  PhotoBuffer old=pixels;
  pixels=PhotoBuffer.acquire(photo);hardware=pixels.hardware;buffer=pixels.buffer;
  try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){for(Entry e:entries.values()){tx.setBuffer(e.photo,buffer);geometry(tx,e);}for(Entry e:bridges.values())if(e.photo!=null){tx.setBuffer(e.photo,buffer);geometry(tx,e);}tx.apply();}catch(Exception e){status="Home photo update failed: "+e.getClass().getSimpleName();}finally{if(old!=null)old.close();}
 }
 void close(){if(closed)return;closed=true;resetBridges();main.removeCallbacks(bridgeTick);worker.shutdown();for(Entry e:pending.values())e.close();pending.clear();for(Entry e:entries.values())e.close();entries.clear();if(pixels!=null){pixels.close();pixels=null;buffer=null;}hardware=null;}
 record Target(int window,int display,String pkg,String physical){}
 static final class Entry{final Target target;final SurfaceControl anchor;final AttachmentRequest request=new AttachmentRequest(SystemClock.elapsedRealtime());SurfaceControl photo;PhotoGeometryKey lastGeometry;int rebindFailures,commitAttempts;final WakeHomeHandoffPolicy.Attachment home=new WakeHomeHandoffPolicy.Attachment();boolean commitPending,commitLocked,requestedLocked;AttachmentRequest rebind;long nextRebind,commitEpoch=-1;boolean bridgeReady,bridgeShown,released,handoffPending;Entry(Target t,SurfaceControl a){target=t;anchor=a;}void detach(SurfaceControl.Transaction tx){if(photo!=null)tx.setVisibility(photo,false).reparent(photo,null);tx.setVisibility(anchor,false).reparent(anchor,null);}void release(){if(released)return;released=true;if(photo!=null)photo.release();anchor.release();}void close(){request.cancel();if(rebind!=null)rebind.cancel();if(released)return;try(SurfaceControl.Transaction tx=new SurfaceControl.Transaction()){detach(tx);tx.apply();}catch(RuntimeException ignored){}finally{release();}}}
}
