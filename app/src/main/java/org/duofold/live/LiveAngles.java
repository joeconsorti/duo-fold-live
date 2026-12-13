package org.duofold.live;
import android.app.WallpaperManager;
import android.content.*;
import android.graphics.PixelFormat;
import android.os.*;
import android.view.*;
import java.util.*;
import rikka.shizuku.Shizuku;
/** Session-scoped wallpaper commands; Binder reads run off the UI thread. */
public final class LiveAngles {
 public interface Listener { void angle(float value,long nanos); }
 private static final Set<Listener> listeners=new HashSet<>();
 private static Listener[] angleObservers=new Listener[0];
 public interface BaseListener {void base(int value);}
 private static final Set<BaseListener> baseListeners=new HashSet<>();
 private static BaseListener[] baseObservers=new BaseListener[0];
 public static void addBase(BaseListener l){if(baseListeners.add(l))baseObservers=baseListeners.toArray(new BaseListener[0]);l.base(freshPhysicalBase());}
 public static void removeBase(BaseListener l){if(baseListeners.remove(l))baseObservers=baseListeners.toArray(new BaseListener[0]);}
 private static float angle=Float.NaN;
 private static long last=0;
 public static int physicalBase=-1;
 private static long physicalBaseAt;
 public static int freshPhysicalBase(){return physicalBaseAt>0&&SystemClock.elapsedRealtime()-physicalBaseAt<=750?physicalBase:-1;}
 public static boolean dualActive=false;
 public static String screenshotTrace="Screenshot trace idle";
 public static boolean coverPreview=false;
 private static volatile long continuityRequest;
 public static String continuityStatus="Continuity test idle",continuityTrace="No continuity samples";
 public static void startContinuityProbe(){continuityRequest=SystemClock.elapsedRealtime();handoffReady();}
 public static void cancelContinuityProbe(){continuityRequest=0;handoffReady();}
 public static String rotationHold="Rotation hold idle";
 public static String handoffFade="Handoff fade idle";
 public static String bridgeTrace="No bridge";
 public static String expansionStatus="Expansion idle";
 public static String mirrorStatus="Inner live mirror idle";
 public static boolean nativeInner=false,continuityNative=false;
 private static volatile LiveAngles current;
 private static int mirrorSerial;
 public interface MirrorCallback {void ready(boolean ok,String status);}
 public static int attachMirror(SurfaceControl parent,int width,int height,MirrorCallback callback){
  int id=++mirrorSerial;LiveAngles self=current;
  if(self==null||!self.running||self.worker==null){callback.ready(false,"Angle reader unavailable");return id;}
  self.worker.post(()->{
   Parcel p=Parcel.obtain(),r=Parcel.obtain();boolean ok=false;String message;
   try{p.writeInterfaceToken(AngleReader.DESCRIPTOR);p.writeInt(id);p.writeTypedObject(parent,0);p.writeInt(width);p.writeInt(height);p.writeString("");
    IBinder binder=self.reader;if(binder==null||!binder.transact(4,p,r,0))throw new IllegalStateException("Mirror reader unavailable");
    r.readException();Bundle b=r.readBundle(LiveAngles.class.getClassLoader());ok=b.getBoolean("ok");message=b.getString("status");
   }catch(Exception e){message="Mirror error: "+e.getClass().getSimpleName()+": "+e.getMessage();}
   finally{p.recycle();r.recycle();}
   boolean success=ok;String status=message;self.main.post(()->callback.ready(success,status));
  });return id;
 }
 public static void detachMirror(int id){LiveAngles self=current;if(id<=0||self==null||self.worker==null)return;
  self.worker.post(()->{Parcel p=Parcel.obtain(),r=Parcel.obtain();try{p.writeInterfaceToken(AngleReader.DESCRIPTOR);p.writeInt(id);if(self.reader!=null){self.reader.transact(5,p,r,0);r.readException();}}catch(Exception ignored){}finally{p.recycle();r.recycle();}});
 }
 public static void previewCommand(int code,Parcel p,Parcel r)throws Exception{
  LiveAngles self=current;IBinder binder=self==null?null:self.reader;
  if(binder==null || !binder.transact(code,p,r,0))throw new IllegalStateException("Preview helper unavailable");
 }
 public static IBinder captureBinder()throws Exception{
  LiveAngles self=current;IBinder remote=self==null?null:self.reader;
  if(remote==null)throw new IllegalStateException("Shizuku reader unavailable");
  Parcel p=Parcel.obtain(),r=Parcel.obtain();try{p.writeInterfaceToken(AngleReader.DESCRIPTOR);remote.transact(6,p,r,0);r.readException();return r.readStrongBinder();}finally{p.recycle();r.recycle();}
 }
 static Bundle startupPanels(long session)throws Exception{return panelSample(session,false);}
 static Bundle panelSample(long session,boolean mapping)throws Exception{
  Parcel p=Parcel.obtain(),r=Parcel.obtain();
  try{
   p.writeInterfaceToken(AngleReader.DESCRIPTOR);p.writeLong(session);p.writeInt(mapping?1:0);
   previewCommand(AngleReader.STARTUP_PANEL_SAMPLE,p,r);r.readException();
   return r.readBundle(LiveAngles.class.getClassLoader());
  }finally{p.recycle();r.recycle();}
 }
 public static String handoffStatus="Normal display control";
 public static String status="Angle reader off";
 public static String closedHingeReport="Hinge jitter protection: awaiting helper";
 public static float currentAngle(){return angle;}
 public static long ageMs(){return last==0?-1:SystemClock.elapsedRealtime()-last;}
 public static boolean fresh(){return Float.isFinite(angle)&&last>0 && SystemClock.elapsedRealtime()-last<750;}
 private static volatile long livePoseUntil;
 public static long liveV2SessionStart(){LiveAngles self=current;return self==null?0:self.liveCaptureSession;}
 private static long tailSession,tailUntil,hostReturnSession;
 private static volatile long hostReturnUntil;
 // A bounded native return can retain the prepared host after the visual animation finishes.
 private static volatile long endpointPreviewLeg;
 static long previewMappingLeg(){return SystemClock.elapsedRealtime()<hostReturnUntil?Math.abs(endpointPreviewLeg):0;}
 static long nativeHostReturnDeadline(){return hostReturnUntil;}
 static boolean ownsEndpointPreview(long leg,boolean inner){
  return leg>0&&nativeHostReturn()!=0&&endpointPreviewLeg==(inner?leg:-leg);
 }
 static long nativeHostReturn(){return SystemClock.elapsedRealtime()<hostReturnUntil?hostReturnSession:0;}
 static long liveV2RenderSession(){
  long active=liveV2SessionStart();
  return active!=0?active:SystemClock.elapsedRealtime()<tailUntil?tailSession:0;
 }
 public static boolean liveV2InProgress(){return liveV2SessionStart()!=0;}
 // Last accepted pose only. Hinge listeners, pause detection and image-age checks still require their own fresh input.
 public static boolean poseAvailable(){
  if(fresh())return true;
  return liveV2InProgress()&&physicalBase>0&&effectAllowed&&Float.isFinite(angle)&&
      StaleHandoffGrace.ownsPose(last,livePoseUntil,SystemClock.elapsedRealtime());
 }
 public static void add(Listener l){if(listeners.add(l))angleObservers=listeners.toArray(new Listener[0]);if(fresh())l.angle(angle,last*1000000L);}
 public static void remove(Listener l){if(listeners.remove(l))angleObservers=listeners.toArray(new Listener[0]);}
 private final RuntimeSettings settings;
 // Hinge/physical mapping/scene delivery must pass traversal barriers during
 // remaps. State and view access remain serialized on the main looper.
 private final Context context; private final Handler main=Handler.createAsync(Looper.getMainLooper());
 private HandlerThread thread; private Handler worker; private volatile boolean running; private volatile IBinder reader;
 private WindowManager wm; private View anchor;
 private long anchorRetainedAt;
 private WindowManager secondaryWm;private View secondaryAnchor;private Display.Mode anchorMode,secondaryMode; private PrivilegedAccess.UserServiceArgs args;
 private volatile long lastPoll;
 private long statusFormatAt;
 private int deliveredBase=Integer.MIN_VALUE;
 private long visualSession,visualPause;
 private boolean visualAllowed,visualFresh;
 private float visualAngle=Float.NaN;
 private int visualBase=Integer.MIN_VALUE;
 public static volatile boolean effectAllowed=true;
 public static volatile long hingePauseAt;
 public static String hingePauseReport="Hinge pause: waiting for movement";
 public static float pauseFraction(){return HingePausePolicy.fraction(hingePauseAt,SystemClock.elapsedRealtime(),HingePausePolicy.EASE_MS);}
 private long liveCaptureSession,lastSecondaryImage;
 private void liveV2Movement(long session){
  FrameTelemetry.liveSession(session);
  if(liveCaptureSession==session)return;
  boolean wasActive=liveCaptureSession!=0;
  liveCaptureSession=session;
  // The usual glass renderer shares this producer. Begin the first capture on
  // hinge receipt, before secondary window setup and the first composition.
  if(!wasActive&&session!=0){
   GlassFrames.INSTANCE.configure(context);
   GlassFrames.INSTANCE.acquire();
   GlassFrames.INSTANCE.outputReady(LiveV2Outgoing.INSTANCE.getEarlyHandoff());
  }else if(session==0)GlassFrames.INSTANCE.release();
  else GlassFrames.INSTANCE.requestFreshCapture();
 }
 // A screen cycle invalidates even an in-flight reply from before sleep.
 private static long settledInvalidatedAt;
 private long settledLeaseUntil;
 private static final long SETTLED_LEASE_MS=2500;
 private final Runnable settledExpiry=new Runnable(){public void run(){
  if(settledLeaseUntil==0)return;
  long left=settledLeaseUntil-SystemClock.elapsedRealtime();
  if(left>0){main.postDelayed(this,left);return;}
  clearSettledPanels();
 }};
 static void clearSettledPanels(){
  settledInvalidatedAt=SystemClock.elapsedRealtime();
  LiveAngles self=current;
  if(self!=null){self.settledLeaseUntil=0;self.main.removeCallbacks(self.settledExpiry);}
  org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.settledPanels(null,null);
 }
 private void deliverSettledPanels(Bundle reply){
  long now=SystemClock.elapsedRealtime(),settledAt=reply.getLong("settledPanelAt");
  if(settledAt>settledInvalidatedAt&&settledAt<=now&&reply.getBoolean("b8Eligible")
      &&settings.getBoolean("enabled",false)&&FoldingModeSettings.coordinatedLive(settings)){
   Bundle mapping=reply.getBundle("panelIdentity");
   long age=mapping==null?-1:now-mapping.getLong("stamp");
   Bundle primary=mapping==null?null:mapping.getBundle("d0"),peer=mapping==null?null:mapping.getBundle("d1");
   if(age>=0&&age<=PanelIdentityPolicy.MAX_AGE_MS&&primary!=null&&peer!=null){
    if(settledLeaseUntil==0)main.postDelayed(settledExpiry,SETTLED_LEASE_MS);
    settledLeaseUntil=now+SETTLED_LEASE_MS;
    org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.settledPanels(primary.getString("id"),peer.getString("id"));
    return;
   }
  }
  if(settledLeaseUntil!=0){
   settledLeaseUntil=0;main.removeCallbacks(settledExpiry);
   org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.settledPanels(null,null);
  }
 }
 private boolean pollInFlight,urgentPoll;
 private long pollStarted;
 private static long mainDeliveryMs,maxMainDeliveryMs;
 private static long roundTripMs;private static int targetPollMs=4;private long thermalReadAt;private int b8Thermal;
 private static String rateSummary="Collecting polling rates";
 private final PollCadence pollCadence=new PollCadence();
 private long rateStarted;private int ratePolls,rateReplies,rateChanges,rateReceived;
 public static volatile String readerDiagnostics="Not connected";
 public static String latencyReport(){return "Angle poll target period: "+targetPollMs+" ms; last round trip: "+roundTripMs+" ms; "+rateSummary+"; reader main delivery last/max="+mainDeliveryMs+"/"+maxMainDeliveryMs+" ms; async=true";}
 private final Binder startupPulse=new Binder(){
  @Override protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException{
   if(code!=IBinder.FIRST_CALL_TRANSACTION)return super.onTransact(code,data,reply,flags);
   data.enforceInterface(AngleReader.STARTUP_PULSE_DESCRIPTOR);
   main.post(LiveAngles.this::requestPoll);return true;
  }
 };
 private void requestPoll(){
  if(!running||current!=this||reader==null)return;
  if(pollInFlight){urgentPoll=true;return;}
  main.removeCallbacks(poll);main.post(poll);
 }
 public static void handoffReady(){LiveAngles self=current;if(self!=null)self.main.post(self::requestPoll);}

 public boolean stalled(){return running && reader!=null && SystemClock.elapsedRealtime()-lastPoll>6000;}
 private HelperBinding binding; private String action; private int count;
 public LiveAngles(Context c){context=c;settings=RuntimeSettings.get(c);}
 private final ServiceConnection connection=new ServiceConnection(){
  public void onServiceConnected(ComponentName n,IBinder binder){main.post(()->{if(!running)return;reader=binder;lastPoll=SystemClock.elapsedRealtime();RecoveryLog.add("Angle reader connected");readerDiagnostics="Helper connected; initializing wallpaper reader";worker.post(()->{try{call(1);main.post(()->{if(running){readerDiagnostics="Helper initialized; polling wallpaper angles";if(binding!=null)binding.stage("initialized; polling");main.post(poll);}});}catch(Exception e){fail(e);}});});}
  public void onServiceDisconnected(ComponentName n){main.post(()->{if(running){RecoveryLog.add("Angle reader Binder disconnected");status="Angle reader disconnected — reconnecting automatically";stop();}});}
 };
 public boolean isRunning(){return running;}
 public void start(){
  if(running)return;
  if(!RuntimeConsent.ready(context)){status="Review Privacy & controls before enabling animation";return;}
  try{
   if(!PrivilegedAccess.pingBinder()||PrivilegedAccess.checkSelfPermission()!=0)throw new IllegalStateException("Authorize Shizuku or existing root access, then reconnect");
   if(!android.provider.Settings.canDrawOverlays(context))throw new IllegalStateException("Allow display over other apps, then reconnect");
   running=true;current=this;last=0;count=0;mainDeliveryMs=maxMainDeliveryMs=0;action="org.duofold.live.wallpaperprobe.READ_"+SystemClock.elapsedRealtime();
   ensureAnchors();
   thread=new HandlerThread("duofold-angle-ipc");thread.start();worker=new Handler(thread.getLooper());
   args=new PrivilegedAccess.UserServiceArgs(new ComponentName(context,AngleReader.class)).daemon(false).processNameSuffix("fold_angles").version(BuildConfig.VERSION_CODE);
   status="Connecting to angle helper…";readerDiagnostics="Waiting for helper connection callback";
   binding=new HelperBinding(args,"Angle helper",connection,message->{status=message;readerDiagnostics=message;stop();});
   binding.start();
  }catch(Exception e){status=e.getMessage();stop();}
 }
 // The two anchors have fixed logical display IDs. Refresh-rate changes alone
 // never require replacing their wallpaper-command tokens.
 private static boolean sameSize(Display.Mode a,Display.Mode b){
  return a==b || a!=null && b!=null && a.getPhysicalWidth()==b.getPhysicalWidth() && a.getPhysicalHeight()==b.getPhysicalHeight();
 }
 private void ensureAnchors(){
  android.hardware.display.DisplayManager dm=context.getSystemService(android.hardware.display.DisplayManager.class);
  Display primary=dm.getDisplay(0);if(primary==null)return;
  Display.Mode next=primary.getMode();
  boolean resized=!sameSize(next,anchorMode);
  boolean early=(resized||anchorRetainedAt>0)&&FoldingModeSettings.standaloneLiveV2(settings)&&settings.getBoolean(FoldingModeSettings.EARLY_HANDOFF_KEY,true);
  boolean attached=early&&anchor!=null&&anchor.isAttachedToWindow()&&anchor.getWindowToken()!=null&&
      anchor.getDisplay()!=null&&anchor.getDisplay().getDisplayId()==primary.getDisplayId();
  long now=SystemClock.elapsedRealtime();
  if(early&&resized&&attached){
   // The 1x1 wallpaper command target follows logical D0. Replacing its token
   // asks WindowManager to resolve the wallpaper again during the panel swap.
   anchorMode=next;anchorRetainedAt=now;resized=false;
  }
  if(!early||attached&&last>anchorRetainedAt)anchorRetainedAt=0;
  boolean repair=anchorRetainedAt>0&&(!attached||now-anchorRetainedAt>=750);
  if(anchor==null||resized||repair){
   if(anchor!=null)try{wm.removeViewImmediate(anchor);}catch(Exception ignored){}
   Context c=context.createDisplayContext(primary).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
   wm=c.getSystemService(WindowManager.class);anchor=new View(c);wm.addView(anchor,anchorParams());anchorMode=next;anchorRetainedAt=0;
   RecoveryLog.add("Angle anchor attached on primary D0: "+next.getPhysicalWidth()+"x"+next.getPhysicalHeight());
  }
  Display second=dualActive?dm.getDisplay(1):null;
  Display.Mode nextSecond=second==null?null:second.getMode();
  if(secondaryAnchor!=null&&!sameSize(nextSecond,secondaryMode)){try{secondaryWm.removeViewImmediate(secondaryAnchor);}catch(Exception ignored){}secondaryAnchor=null;}
  if(second!=null&&secondaryAnchor==null){
   Context c=context.createDisplayContext(second).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
   secondaryWm=c.getSystemService(WindowManager.class);View v=new View(c);
   try{secondaryWm.addView(v,anchorParams());secondaryAnchor=v;secondaryMode=nextSecond;}catch(Exception e){RecoveryLog.add("Secondary angle anchor unavailable: "+e.getClass().getSimpleName());}
  }
 }
 private WindowManager.LayoutParams anchorParams(){
  WindowManager.LayoutParams p=new WindowManager.LayoutParams(1,1,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
   WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE|WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER,PixelFormat.TRANSLUCENT);
  p.gravity=Gravity.TOP|Gravity.LEFT;p.setTitle("Duo angle source");return p;
 }
 private void sendAngleCommand(View v){if(v!=null&&v.getWindowToken()!=null)WallpaperManager.getInstance(v.getContext()).sendWallpaperCommand(v.getWindowToken(),action,0,0,0,null);}
 public static volatile String b8StartGates="B8 start gates: awaiting reader";
 private String lastB8StartGates="";
 private void recordB8StartGates(Bundle response){
  if(!FoldingModeSettings.coordinated(settings))return;
  String value="B8 start gates: animation="+response.getBoolean("clientAnimation")
   +"; host="+response.getBoolean("clientHost")
   +"; interactive="+response.getBoolean("clientInteractive")
   +"; keyguardLocked="+response.getBoolean("clientKeyguardLocked")
   +"; thermal="+b8Thermal+"; effectAllowed="+response.getBoolean("effectAllowed",false)
   +"; readerEligible="+response.getBoolean("b8Eligible",false)
   +"; physicalBase="+response.getInt("physicalBase",-1)
   +"; fresh="+(response.getLong("last")>0&&SystemClock.elapsedRealtime()-response.getLong("last")<750);
  b8StartGates=value;
  if(!value.equals(lastB8StartGates)){lastB8StartGates=value;RecoveryLog.add(value);}
 }
 private Bundle call(int code)throws Exception{
  IBinder b=reader;if(b==null)throw new IllegalStateException("Reader disconnected");
  if(SystemClock.elapsedRealtime()-thermalReadAt>=1000){thermalReadAt=SystemClock.elapsedRealtime();b8Thermal=context.getSystemService(PowerManager.class).getCurrentThermalStatus();}
  boolean gateHost=StandaloneService.Companion.getInstance()!=null,gateEnabled=settings.getBoolean("enabled",false);
  boolean gateInteractive=code==2&&context.getSystemService(PowerManager.class).isInteractive();
  boolean gateLocked=code==2&&context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked();
  Parcel p=Parcel.obtain(),r=Parcel.obtain();try{p.writeInterfaceToken(AngleReader.DESCRIPTOR);if(code==1){p.writeString(action);p.writeString(context.getApplicationInfo().sourceDir);p.writeStrongBinder(startupPulse);}if(code==2)p.writeInt(gateHost && b8Thermal<3 && gateEnabled && gateInteractive && !gateLocked?1:0);
   if(code==2){
    p.writeInt(settings.getBoolean("dual",false)?1:0);
    android.view.Display display=context.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0);
    android.view.Display.Mode mode=display.getMode();p.writeInt(Math.min(mode.getPhysicalWidth(),mode.getPhysicalHeight())/(float)Math.max(mode.getPhysicalWidth(),mode.getPhysicalHeight())>.7f?1:0);
    StandaloneService host=StandaloneService.Companion.getInstance();p.writeInt(host!=null&&host.secondaryReady()?1:0);p.writeInt(HandoffFrames.readySource());p.writeFloat(settings.getFloat("open_threshold",172f));p.writeInt(settings.getBoolean("cover_preview",true)?1:0);p.writeInt(settings.getBoolean("enabled",false)&&b8Thermal<3?1:0);p.writeFloat(settings.getFloat("closed_threshold",2f));p.writeLong(continuityRequest);p.writeFloat(settings.getFloat("fade_smoothing_ms",FadeSettings.DEFAULT_SMOOTHING));p.writeFloat(settings.getFloat("fade_gradualness",FadeSettings.DEFAULT_GRADUALNESS));p.writeString(settings.getString("animation_mode",AnimationModePolicy.DEFAULT));p.writeInt(AnimationModePolicy.blackFade(settings.getString("animation_mode",AnimationModePolicy.DEFAULT),settings.getBoolean("debug_mode",false))?1:0);p.writeFloat(HandoffSettings.angle(settings.getFloat("handoff_angle",HandoffSettings.DEFAULT)));p.writeInt(settings.getBoolean("screenshot_camera_startup",false)?1:0);p.writeInt(host!=null&&host.screenshotWindowReady()&&host.screenshotFrameReady()?1:0);p.writeInt(settings.getBoolean("screenshot_remap_power_hold",true)?1:0);p.writeInt(0); /* Reserved former closing-power slot; preserve parcel layout. */p.writeInt(settings.getBoolean("closing_app_return",false)?1:0);p.writeInt(settings.getBoolean("closed_hinge_jitter_protection",true)?1:0);p.writeString(AnimationModePolicy.behavior(settings.getString("animation_behavior",AnimationModePolicy.BOTH)));p.writeInt(FoldingModeSettings.coordinated(settings)?1:0);
    p.writeInt(b8Thermal);p.writeBundle(B8Presentation.acknowledgement());p.writeInt(settings.getBoolean(HingePausePolicy.RESUME_MOVEMENT_KEY,false)?1:0);
    p.writeInt(HingePausePolicy.holdDuration(settings.getInt(HingePausePolicy.HOLD_KEY,HingePausePolicy.DEFAULT_HOLD_MS)));
    boolean coordinatedLive=FoldingModeSettings.coordinatedLive(settings);
    p.writeInt(coordinatedLive||FoldingModeSettings.liveIncoming(settings)?1:0);
    p.writeInt(FoldingModeSettings.standaloneLiveV2(settings)?1:0);
    p.writeLong(LiveV2Outgoing.INSTANCE.getHandoffCaptureDone());
    p.writeLong(LiveV2Outgoing.INSTANCE.getCapturedAt());
    LiveV2StartupLayer startup=LiveV2Outgoing.INSTANCE.getPresentation();
    // The early exchange requires the current outgoing glass and its native-sized successor buffer.
    p.writeLong(LiveV2Outgoing.INSTANCE.getEarlyHandoff()?LiveV2Outgoing.INSTANCE.getExchangeReadyAt():
        (startup==null?0:startup.readySession()));
    p.writeLong(startup==null?LiveV2Outgoing.INSTANCE.getUnhostedCaptureAt():startup.needsRootSession());
    p.writeLong(startup==null?0:startup.stagedSession());
    p.writeInt(settings.getBoolean(FoldingModeSettings.EARLY_HANDOFF_KEY,true)?1:0);
    LiveV2Outgoing.INSTANCE.writeDestinationCommit(p);
    p.writeInt(settings.getBoolean(FoldingModeSettings.WAKE_AS_PRIMARY_KEY,true)?1:0);
    // Reserved alpha.45 transfer-preview slot. The coordinated route owns both
    // panels; a second controller must never stage the source on the destination.
    p.writeInt(0);
    p.writeLong(LiveV2Outgoing.INSTANCE.getPeerFrameReadyAt());
    p.writeLong(LiveV2Outgoing.INSTANCE.getPeerFrameCommittedAt());
    p.writeInt(coordinatedLive?1:0);
    p.writeLong(DiagnosticWindow.deadline());
    boolean peerMode=FoldingModeSettings.selectedLiveV3(settings);
    p.writeInt(peerMode?1:0);
    p.writeLong(peerMode?HandoffFrames.peerCommittedSession():0L);
    p.writeLong(peerMode?IncomingAnimationFrame.peerLandingReady():0L);
   }
   if(!b.transact(code,p,r,0))throw new IllegalStateException("Unsupported reader");r.readException();Bundle response=code==2?r.readBundle(getClass().getClassLoader()):null;if(response!=null){PanelIdentity.accept(response.getBundle("panelIdentity"));response.putBoolean("clientAnimation",gateEnabled);response.putBoolean("clientHost",gateHost);response.putBoolean("clientInteractive",gateInteractive);response.putBoolean("clientKeyguardLocked",gateLocked);}return response;
  }finally{p.recycle();r.recycle();}
 }
 private final Runnable poll=new Runnable(){public void run(){
  if(!running||pollInFlight)return;
  pollInFlight=true;pollStarted=SystemClock.elapsedRealtime();
  boolean on=context.getSystemService(PowerManager.class).isInteractive();
  try{if(on){ensureAnchors();sendAngleCommand(anchor);sendAngleCommand(secondaryAnchor);}}
  catch(Exception e){fail(e);return;}
  worker.post(()->{try{Bundle b=call(2);
   if(ReaderRecovery.needsRestart(b.getString("state"))){main.post(()->{if(running){RecoveryLog.add("Expired wallpaper reader lease; paced recovery");stop();status="Reader lease expired — awaiting recovery";}});return;}
   final long deliveredAt=SystemClock.elapsedRealtime();
   main.post(()->{
   if(!running)return;
   mainDeliveryMs=SystemClock.elapsedRealtime()-deliveredAt;maxMainDeliveryMs=Math.max(maxMainDeliveryMs,mainDeliveryMs);
   deliverSettledPanels(b);
   if(DiagnosticWindow.active())recordB8StartGates(b);
   hingePauseAt=b.getLong("hingePauseAt");hingePauseReport=b.getString("hingePauseReport",hingePauseReport);
   String nextHandoff=b.getString("handoff", "Unknown display status");
   if(!nextHandoff.equals(handoffStatus))RecoveryLog.add(nextHandoff);
   handoffStatus=nextHandoff;continuityStatus=b.getString("continuityProbe",continuityStatus);continuityTrace=b.getString("continuityTrace",continuityTrace);
   if(b.containsKey("screenshotTrace"))screenshotTrace=b.getString("screenshotTrace","Screenshot trace idle");
   rotationHold=b.getString("rotationHold",rotationHold);effectAllowed=b.getBoolean("effectAllowed",true);handoffFade=b.getString("handoffFade",handoffFade);dualActive=b.getBoolean("dualActive");coverPreview=b.getBoolean("coverPreview");expansionStatus=b.getString("expansion",expansionStatus);bridgeTrace=b.getString("bridgeTrace",bridgeTrace);
   mirrorStatus=b.getString("mirror",mirrorStatus);nativeInner=b.getBoolean("nativeInner");continuityNative=b.getBoolean("continuityNative");
   boolean v2=FoldingModeSettings.standaloneLiveV2(settings);
   boolean coordinatedV2=FoldingModeSettings.coordinatedLive(settings);
   long previousSession=liveCaptureSession;
   hostReturnUntil=v2&&b.getBoolean("liveV2EarlyHandoff")&&b.getBoolean("clientInteractive")&&
       !b.getBoolean("clientKeyguardLocked")&&b.getBoolean("clientAnimation")?b.getLong("liveV2ReturnUntil"):0;
   long previousEndpointPreview=endpointPreviewLeg;
   endpointPreviewLeg=hostReturnUntil>0?b.getLong("liveV2EndpointPreviewLeg"):0;
   if(hostReturnUntil==0)hostReturnSession=0;
   else if(previousSession!=0)hostReturnSession=previousSession;
   long previousOutgoing=LiveV2Outgoing.INSTANCE.getSession();
   int previousOrigin=LiveV2Outgoing.INSTANCE.getOriginSlot();
   long previousTicket=LiveV2Outgoing.INSTANCE.getCaptureAt();
   long previousDeadline=LiveV2Outgoing.INSTANCE.getWindowUntil();
   boolean renderAllowed=v2&&b.getBoolean("clientInteractive")&&!b.getBoolean("clientKeyguardLocked")&&b.getBoolean("clientAnimation")&&effectAllowed;
   long photoLeg=renderAllowed&&b.getBoolean("liveV2EarlyHandoff")&&b.getBoolean("clientHost")?
       b.getLong("liveV2LegStart"):0;
   LiveV2Outgoing.INSTANCE.update(context,b);
   if(renderAllowed && b.getBoolean("liveV2EarlyHandoff"))
    FoldImageDiagnostic.INSTANCE.liveV2(context,b.getLong("liveV2Session")>0?photoLeg:0,
        b.getInt("liveV2OriginSlot",-1),b.getBundle("panelIdentity"));
   else FoldImageDiagnostic.INSTANCE.stopLiveV2();
   livePoseUntil=b.getLong("liveV2PoseUntil");
   long nextSession=b.getLong("liveV2Session");
   if(nextSession!=0||!renderAllowed){tailSession=0;tailUntil=0;}
   else if(previousSession!=0){
    float endAngle=b.getFloat("angle");
    boolean endpoint=endAngle<=0||endAngle>=FoldThreshold.sanitize(settings.getFloat("open_threshold",172f));
    if(endpoint||hingePauseAt>0){
     tailSession=previousSession;
     tailUntil=hingePauseAt>0?hingePauseAt+HingePausePolicy.EASE_MS:SystemClock.elapsedRealtime()+100;
    }
   }
   liveV2Movement(nextSession);
   StandaloneService host=StandaloneService.Companion.getInstance();
   if(host!=null){
    if(liveCaptureSession!=0)host.onLiveV2PanelMapping(b.getBundle("panelIdentity"));
    if(previousEndpointPreview!=endpointPreviewLeg||previousOrigin!=LiveV2Outgoing.INSTANCE.getOriginSlot()||previousTicket!=LiveV2Outgoing.INSTANCE.getCaptureAt()||
       lastSecondaryImage!=LiveV2Outgoing.INSTANCE.getCapturedAt()||previousOutgoing!=LiveV2Outgoing.INSTANCE.getSession()||LiveV2Outgoing.INSTANCE.getWindowUntil()<previousDeadline)host.refreshSecondary();
    else if(!coordinatedV2&&(!v2||previousSession!=liveCaptureSession||liveCaptureSession!=0&&
       (Float.compare(b.getFloat("angle"),visualAngle)!=0||visualPause!=hingePauseAt)))
     host.requestSecondaryRefresh();
   }
   boolean retainedPreview=endpointPreviewLeg!=0&&nativeHostReturn()!=0;
   long backdropLeg=photoLeg;
   long backdropUntil=Math.min(b.getLong("liveV2PoseUntil"),photoLeg+LiveV2SourcePolicy.STARTUP_LAYER_MS);
   boolean previewReady=true;
   if(b.getBoolean("liveV2FollowNative")||retainedPreview){
    backdropLeg=retainedPreview?Math.abs(endpointPreviewLeg):photoLeg;
    backdropUntil=retainedPreview?hostReturnUntil:b.getLong("liveV2PoseUntil");
    previewReady=host!=null&&b.getBoolean("clientHost")&&host.hasCommittedIncomingPreview(backdropLeg);
   }
   if(!FoldingModeSettings.coordinatedLive(settings))
    org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.appHandoff(backdropLeg,backdropUntil,previewReady);
   lastSecondaryImage=LiveV2Outgoing.INSTANCE.getCapturedAt();
   lastPoll=SystemClock.elapsedRealtime();
   readerDiagnostics=b.getString("readerDiagnostics",readerDiagnostics);
   closedHingeReport=b.getString("closedHingeGate",closedHingeReport);
   long stamp=b.getLong("last");int received=b.getInt("count");
   if(DiagnosticWindow.active()){
    ratePolls++;
    if(received>rateReceived){rateReplies+=received-rateReceived;if(Float.compare(angle,b.getFloat("angle"))!=0)rateChanges++;}
    ClosureDiagnostics.angle(b.getFloat("rawAngle"),b.getFloat("angle"),stamp);
    rateReceived=received;
    long rateNow=SystemClock.elapsedRealtime();
    if(rateStarted==0){rateStarted=rateNow;ratePolls=rateReplies=rateChanges=0;}
    if(rateNow-rateStarted>=1000){
     double seconds=(rateNow-rateStarted)/1000.0;
     rateSummary=String.format(Locale.US,"%.1f polls/s; %.1f replies/s; %.1f observed angle changes/s",ratePolls/seconds,rateReplies/seconds,rateChanges/seconds);
     rateStarted=rateNow;ratePolls=rateReplies=rateChanges=0;
    }
    FoldDiagnostics.reader(b,b.getBoolean("clientInteractive"),b.getBoolean("clientKeyguardLocked"),b8Thermal,SystemClock.elapsedRealtime()-pollStarted);
   }else if(rateStarted!=0){rateStarted=0;rateReceived=received;}
   physicalBase=b.getInt("physicalBase",-1);physicalBaseAt=b.getLong("physicalBaseAt");
   // Observe physical closure even when sleep has stopped fresh wallpaper replies.
   int baseNow=freshPhysicalBase();
   if(deliveredBase!=baseNow){
    deliveredBase=baseNow;
    for(BaseListener l:baseObservers)l.base(baseNow);
   }
   if((received>count || Float.compare(angle,b.getFloat("angle"))!=0) && stamp>0 && SystemClock.elapsedRealtime()-stamp<750
       && (livePoseUntil==0 || stamp>=last)){
    visualFresh=visualFresh&&fresh();count=received;angle=b.getFloat("angle");last=stamp;
    // Keep the timestamp current on every reply. Only visual or policy changes
    // need to wake the listener tree. Hold expiry is evaluated in the reader.
    if((!v2&&!coordinatedV2)||DiagnosticWindow.active()||!visualFresh||Float.compare(visualAngle,angle)!=0||visualBase!=baseNow||
       visualAllowed!=effectAllowed||visualPause!=hingePauseAt||visualSession!=liveCaptureSession){
     for(Listener l:angleObservers)l.angle(angle,stamp*1000000L);
     visualAngle=angle;visualBase=baseNow;visualAllowed=effectAllowed;visualPause=hingePauseAt;visualSession=liveCaptureSession;
    }
   }
   visualFresh=fresh();
   B8OutgoingPrefetch.observe(context,b,FoldingModeSettings.coordinatedLive(settings));
   B8Presentation.update(context,b.getBundle("b8Presentation"));
   FoldReportHistory.shared.sample(settings.getString(FoldingModeSettings.KEY,FoldingModeSettings.SCREENSHOT),
       fresh()?angle:Float.NaN, FoldThreshold.sanitize(settings.getFloat("open_threshold",172f)),
       physicalBase,hingePauseAt,handoffStatus,settings.getBoolean("fold_report_motion",false));
   updateLegacyFrames(b);
   if(SystemClock.elapsedRealtime()>=statusFormatAt){statusFormatAt=SystemClock.elapsedRealtime()+250;status=(fresh()?String.format(Locale.US,"LIVE %.0f° (closed ≤%.0f°)",b.getFloat("angle"),settings.getFloat("closed_threshold",2f))+(physicalBase==0&&b.getFloat("rawAngle")>2?" · wallpaper angle rejected while CLOSED":""):"Waiting for fresh wallpaper angles")+" · "+received+" replies · "+b.getInt("unique")+" distinct · UID "+b.getInt("uid");}
   roundTripMs=SystemClock.elapsedRealtime()-pollStarted;
   pollInFlight=false;
   boolean duo=FoldingModeSettings.coordinated(settings);
   Bundle scene=b.getBundle("b8Presentation");
   boolean activeScene=liveCaptureSession!=0||scene!=null&&scene.getLong("session")!=0;
   float sample=fresh()?angle:Float.NaN;
   long now=SystemClock.elapsedRealtime();
   int period=pollCadence.next(duo||v2,settings.getBoolean("screenshot_native_test",false),sample,settings.getFloat("open_threshold",172f),activeScene,now);
   targetPollMs=pollCadence.livePeriod(period,on&&effectAllowed&&b8Thermal<2&&coordinatedV2,
       on&&coordinatedV2&&settledLeaseUntil>now&&b.getLong("settledPanelAt")>0,activeScene,sample,now);
   long delay=PollCadence.delay(on,roundTripMs,urgentPoll);
   if(on&&targetPollMs>4&&!urgentPoll)delay=Math.max(delay,Math.max(1,targetPollMs-roundTripMs));
   urgentPoll=false;
   main.postDelayed(poll,delay);
  });}catch(Exception e){fail(e);}});
 }};
 // Screenshot and V3 overlays have no surfaces to prepare on the coordinated V2 route.
 // Release their owned work once when changing routes, including outstanding capture callbacks.
 private boolean legacyFramesActive;
 void updateLegacyFrames(Bundle reply){
  boolean peer=FoldingModeSettings.selectedLiveV3(settings);
  boolean dual=settings.getBoolean("dual",false);
  if(!dual && !peer){
   if(legacyFramesActive)clearLegacyFrames("legacy frame route ended");
   return;
  }
  legacyFramesActive=true;
  Bundle hold=reply.getBundle("incomingHold");
  boolean freshPose=fresh();
  IncomingAnimationFrame.update(context,hold,freshPose,effectAllowed);
  LegacyEndpointCoverage.update(context,hold,angle,freshPose,effectAllowed);
  IncomingHold.update(context,hold,angle,freshPose,effectAllowed);
  boolean enabled=settings.getBoolean("enabled",false) && freshPose &&
      context.getSystemService(PowerManager.class).isInteractive() &&
      !context.getSystemService(android.app.KeyguardManager.class).isKeyguardLocked();
  if(peer){
   HandoffFrames.updatePeer(hold,enabled && effectAllowed);
   return;
  }
  Display primary=context.getSystemService(android.hardware.display.DisplayManager.class).getDisplay(0);
  Display.Mode mode=primary==null?null:primary.getMode();
  boolean inner=mode!=null && Math.min(mode.getPhysicalWidth(),mode.getPhysicalHeight())/
      (float)Math.max(mode.getPhysicalWidth(),mode.getPhysicalHeight())>.7f;
  HandoffFrames.update(inner,dualActive,angle,freshPose,settings.getFloat("open_threshold",172f),
      enabled && mode!=null,settings.getBoolean("screenshot_camera_startup",false),false);
 }
 private void clearLegacyFrames(String reason){
  legacyFramesActive=false;
  LegacyEndpointCoverage.clear(reason);
  IncomingAnimationFrame.leaveRoute();
  IncomingHold.clear(reason);
  HandoffFrames.clear();
 }
 private void fail(Exception e){main.post(()->{if(running){RecoveryLog.add("Reader error: "+e.getClass().getSimpleName());status="Reader error: "+e.getMessage();stop();}});}
 public static void stopCurrent(){LiveAngles self=current;if(self!=null)self.stop();}
 public void stop(){clearSettledPanels();hostReturnSession=hostReturnUntil=tailSession=tailUntil=0;visualFresh=false;deliveredBase=Integer.MIN_VALUE;LiveV2Outgoing.INSTANCE.clear();last=0;livePoseUntil=0;liveV2Movement(0);B8OutgoingPrefetch.clear("reader stopped");physicalBase=-1;physicalBaseAt=0;hingePauseAt=0;hingePauseReport="Hinge pause: reader stopped";clearLegacyFrames("reader stopped");closedHingeReport="Hinge jitter protection: reader stopped";continuityRequest=0;if(current==this)current=null;nativeInner=false;continuityNative=false;coverPreview=false;running=false;pollInFlight=false;urgentPoll=false;dualActive=false;last=0;if(status.startsWith("LIVE")||status.startsWith("Waiting")||status.startsWith("Connecting"))status="Angle reader stopped";main.removeCallbacksAndMessages(null);
  if(binding!=null){binding.close();binding=null;}
  reader=null;if(thread!=null){thread.quitSafely();thread=null;}
  if(secondaryAnchor!=null){try{secondaryWm.removeViewImmediate(secondaryAnchor);}catch(Exception ignored){}secondaryAnchor=null;}
  if(anchor!=null){try{wm.removeViewImmediate(anchor);}catch(Exception ignored){}anchor=null;}
  anchorRetainedAt=0;
  org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.appHandoff(0,0,false);
  FoldImageDiagnostic.INSTANCE.stopLiveV2();
 }
}
