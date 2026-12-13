package org.duofold.live;
import android.os.*;
import java.io.*;
import java.util.*;
public class AngleReader extends Binder {
 public static final String DESCRIPTOR="org.duofold.live.wallpaperprobe.AngleReader";
 static final int STARTUP_PANEL_SAMPLE=11;
 static final String STARTUP_PULSE_DESCRIPTOR=DESCRIPTOR+".StartupPulse";
 private volatile IBinder pulseRecipient;
 private final HingeStartupPulse startupPulse=new HingeStartupPulse();
 private final HingeDepartureStart departureStart=new HingeDepartureStart();
 private boolean openingBaseCheck;
 private void notifyStartup(){
  IBinder target=pulseRecipient;
  if(target==null)return;
  Parcel p=Parcel.obtain();
  try{
   p.writeInterfaceToken(STARTUP_PULSE_DESCRIPTOR);
   target.transact(IBinder.FIRST_CALL_TRANSACTION,p,null,IBinder.FLAG_ONEWAY);
  }catch(RemoteException ignored){/* The normal client heartbeat and owner lease remain authoritative. */}
  finally{p.recycle();}
 }
 private GlassCapture capture;
 private final ShellPanelIdentity panelIdentity=new ShellPanelIdentity();
 private org.duofold.live.experimental.b8.LiveB8Controller b8;
 private org.duofold.live.experimental.b8.LivePeerHandoff peerHandoff;
 private PreviewExpansion expansion;
 private HandoffFade fade;
 private FoldRotationHold rotation;
 private String recoveryApk;
 private final ClosedHingeGate closedHingeGate=new ClosedHingeGate();
 private final OpenHingeGate openHingeGate=new OpenHingeGate();
 private final PhysicalHingeGate physicalHingeGate=new PhysicalHingeGate();
 private final AnimationModePolicy animationMode=new AnimationModePolicy();
 private final HingePausePolicy hingePause=new HingePausePolicy();
 private boolean previewAllowed=false;
 private final InnerLiveMirror mirror=new InnerLiveMirror();
 private final ConcurrentController concurrent=new ConcurrentController();
 private final ContinuityProbeDiagnostics continuity=new ContinuityProbeDiagnostics();
 private final ClosureDeviceState closureState=new ClosureDeviceState();
 private final CoverHandoff handoff=new CoverHandoff(panelIdentity::matchesNativePair,closureState::nativePrimarySlot);
 private final DiagnosticCadence diagnostics=new DiagnosticCadence(500);
 private boolean previousProbeRequest;
 private long heartbeat=SystemClock.elapsedRealtime();
 private int logLines,matchingResponses,staleResponses;
 private volatile int owner=-1;private int generation=0,count=0; private float angle=Float.NaN,min=180,max=0; private long last=0; private String state="Idle",raw=""; private java.lang.Process process; private final Set<Float> unique=new HashSet<>();
 public AngleReader(){attachInterface(null,DESCRIPTOR);}
 protected boolean onTransact(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
  if(code!=STARTUP_PANEL_SAMPLE)return serializedTransaction(code,data,reply,flags);
  // Window inspections and rotation maintenance run on the normal poll. The
  // startup presenter needs only the current lease and two read-only display rows.
  data.enforceInterface(DESCRIPTOR);
  if(Binder.getCallingUid()!=owner)throw new SecurityException("Wrong caller");
  long session=data.readLong();
  boolean mapping=data.dataAvail()>=4&&data.readInt()!=0;
  Bundle sample=null;
  if(SystemClock.elapsedRealtime()<(mapping?handoff.panelMappingUntil(session):handoff.startupFrameUntil(session))){
   Bundle panels=panelIdentity.withNativeRoles(panelIdentity.startupSnapshot());
   long until=mapping?handoff.panelMappingUntil(session):handoff.startupFrameUntil(session);
   if(SystemClock.elapsedRealtime()<until){
    sample=panels;
    if(mapping){
     sample.putLong("mappingLeg",session);sample.putLong("mappingUntil",until);
    }else{
     sample.putLong("startupSession",session);sample.putLong("startupUntil",until);
    }
   }
  }
  reply.writeNoException();reply.writeBundle(sample);return true;
 }
 private synchronized boolean serializedTransaction(int code,Parcel data,Parcel reply,int flags)throws RemoteException {
  if(code==INTERFACE_TRANSACTION){reply.writeString(DESCRIPTOR);return true;}
  if(code==16777115){FoldRotationHold pending=rotation;stop();if(pending!=null)pending.awaitRelease();System.exit(0);return true;}
  data.enforceInterface(DESCRIPTOR);
  int caller=Binder.getCallingUid();if(owner<0)owner=caller;if(caller!=owner)throw new SecurityException("Wrong caller");
  if(code==7){
   android.view.SurfaceControl sc=data.readTypedObject(android.view.SurfaceControl.CREATOR);
   long identity=Binder.clearCallingIdentity();
   try{
    if(sc==null || !sc.isValid())throw new IllegalStateException("Animation surface unavailable");
    try(android.view.SurfaceControl.Transaction t=new android.view.SurfaceControl.Transaction()){
     android.view.SurfaceControl.Transaction.class.getMethod("setSkipScreenshot",android.view.SurfaceControl.class,boolean.class).invoke(t,sc,true);t.apply();
    }
    reply.writeNoException();reply.writeString("Cover animation excluded from mirrors");
   }catch(Exception e){throw new IllegalStateException("Could not exclude animation",e);}
   finally{if(sc!=null)sc.release();Binder.restoreCallingIdentity(identity);}
   return true;
  }
  if(code==10){
   long token=data.readLong();Bundle layers=b8==null?null:(Bundle)b8.sceneHandles(token);
   try{reply.writeNoException();reply.writeBundle(layers);}finally{
    if(layers!=null)for(int n=0;n<2;n++){Bundle row=layers.getBundle("p"+n);android.view.SurfaceControl sc=row==null?null:row.getParcelable("root",android.view.SurfaceControl.class);if(sc!=null)sc.release();}
   }return true;
  }
  if(code==9){boolean inner=data.readInt()!=0;long when=data.readLong();int kind=data.dataAvail()>=4?data.readInt():0;long captured=data.dataAvail()>=8?data.readLong():-1;if(fade!=null)fade.drawn(inner,when,kind,captured);reply.writeNoException();return true;}
  if(code==8){if(expansion==null)expansion=new PreviewExpansion(caller);reply.writeNoException();reply.writeStrongBinder(expansion);return true;}
  if(code==6){if(capture==null)capture=new GlassCapture(caller,panelIdentity);reply.writeNoException();reply.writeStrongBinder(capture);return true;}
  if(code==4){int id=data.readInt();android.view.SurfaceControl parent=data.readTypedObject(android.view.SurfaceControl.CREATOR);int w=data.readInt(),h=data.readInt();String target=data.dataAvail()>0?data.readString():"";Bundle result=mirror.attach(id,parent,w,h,previewAllowed&&(target==null||target.isEmpty()));if(result.getBoolean("ok")&&fade!=null)fade.mirrorSubmitted();reply.writeNoException();reply.writeBundle(result);return true;}
  if(code==5){mirror.detach(data.readInt());reply.writeNoException();return true;}
  if(code==1){String action=data.readString();if(action==null||!action.matches("org\\.duofold\\.live\\.wallpaperprobe\\.READ_[0-9]+"))throw new IllegalArgumentException("Invalid action");recoveryApk=data.readString();start(action);pulseRecipient=data.dataAvail()>0?data.readStrongBinder():null;reply.writeNoException();return true;}
  if(code==2){heartbeat=SystemClock.elapsedRealtime();boolean unlocked=data.readInt()!=0,dual=data.readInt()!=0,primaryInner=data.readInt()!=0,secondaryReady=data.readInt()!=0;int frozenSource=data.readInt();float openThreshold=data.readFloat();boolean live=data.readInt()!=0;boolean appEnabled=data.readInt()!=0;float closedThreshold=FoldThreshold.sanitizeClosed(data.readFloat());long probeRequest=data.dataAvail()>=8?data.readLong():0;
   float fadeSmoothing=data.dataAvail()>=4?data.readFloat():FadeSettings.DEFAULT_SMOOTHING;
   float fadeGradualness=data.dataAvail()>=4?data.readFloat():FadeSettings.DEFAULT_GRADUALNESS;
   String mode=data.dataAvail()>0?AnimationModePolicy.sanitize(data.readString()):AnimationModePolicy.DEFAULT;
   boolean debug=data.dataAvail()>=4&&data.readInt()!=0;
   float handoffAngle=HandoffSettings.angle(data.dataAvail()>=4?data.readFloat():HandoffSettings.DEFAULT);
   boolean screenshotStartup=data.dataAvail()>=4&&data.readInt()!=0;boolean screenshotPrepared=data.dataAvail()>=4&&data.readInt()!=0;
   concurrent.powerOverrideEnabled(data.dataAvail()>=4&&data.readInt()!=0);
   if(data.dataAvail()>=4)data.readInt(); // Reserved former closing-power slot.
   concurrent.closingAppReturnEnabled(data.dataAvail()>=4&&data.readInt()!=0);
   boolean jitterProtection=data.dataAvail()<4||data.readInt()!=0;
   String behavior=AnimationModePolicy.initialBehavior(data.dataAvail()>0?data.readString():null,mode);
   boolean b8Selected=data.dataAvail()>=4&&data.readInt()!=0&&!dual;
   int b8Thermal=data.dataAvail()>=4?data.readInt():0;
   Bundle b8Presentation=data.dataAvail()>0?data.readBundle(getClass().getClassLoader()):null;
   boolean pauseResumeMovement=data.dataAvail()>=4&&data.readInt()!=0;
   int pauseHoldMs=HingePausePolicy.holdDuration(data.dataAvail()>=4?data.readInt():HingePausePolicy.DEFAULT_HOLD_MS);
   boolean liveIncoming=data.dataAvail()>=4&&data.readInt()!=0;
   boolean liveV2=data.dataAvail()>=4&&data.readInt()!=0&&!dual&&!b8Selected;
   if(rotation==null)rotation=new FoldRotationHold(caller/100000,recoveryApk);
   long captureAttemptDone=data.dataAvail()>=8?data.readLong():0;
   long capturedAt=data.dataAvail()>=8?data.readLong():0;
   long startupReadyAt=data.dataAvail()>=8?data.readLong():0;
   long startupNeedsRootAt=data.dataAvail()>=8?data.readLong():0;
   long startupStagedAt=data.dataAvail()>=8?data.readLong():-1;
   boolean earlyHandoff=data.dataAvail()>=4&&data.readInt()!=0;
   long committedLeg=data.dataAvail()>=8?data.readLong():0;
   long committedCapture=data.dataAvail()>=8?data.readLong():0;
   boolean wakeAsPrimary=data.dataAvail()>=4&&data.readInt()!=0;
   boolean followNative=data.dataAvail()>=4&&data.readInt()!=0;
   long peerFrameReady=data.dataAvail()>=8?data.readLong():0;
   long peerFrameCommitted=data.dataAvail()>=8?data.readLong():0;
   boolean coordinatedLive=data.dataAvail()>=4&&data.readInt()!=0&&b8Selected&&liveIncoming;
   DiagnosticWindow.setDeadline(data.dataAvail()>=8?data.readLong():0);
   boolean liveV3=data.dataAvail()>=4 && data.readInt()!=0 && !dual && !b8Selected;
   long peerCommittedSession=data.dataAvail()>=8?data.readLong():0;
   long peerLandingSession=data.dataAvail()>=8?data.readLong():0;
   boolean collecting=DiagnosticWindow.active();
   if(b8Selected&&(b8==null||b8.finished())){
    b8=new org.duofold.live.experimental.b8.LiveB8Controller(rotation::verifiedFor);
    b8.sourceReadySignal(this::notifyStartup);
   }
   if(b8!=null)b8.liveMode(liveIncoming,coordinatedLive);
   if(b8!=null&&b8Presentation!=null&&b8Presentation.containsKey("heldUntil")){
    b8.heldPresentation(b8Presentation.getLong("session"),b8Presentation.getLong("heldUntil"));
   }else if(b8!=null&&b8Presentation!=null){b8.presentation(b8Presentation.getLong("session"),b8Presentation.getBoolean("prepared"),b8Presentation.getString("primary"),b8Presentation.getLong("commitAt"),b8Presentation.getBoolean("capturePaused"),b8Presentation.getBoolean("animated"),b8Presentation.getBoolean("nativePrimary"),b8Presentation.getInt("sceneRevision",-1),b8Presentation.getLong("observedAt"));b8.captured(b8Presentation.getLong("session"),b8Presentation.getString("capturedPhysical"),b8Presentation.getInt("capturedRevision",-1));b8.primaryReady(b8Presentation.getLong("session"),b8Presentation.getLong("primaryCheck"),b8Presentation.getString("readyPhysical"),b8Presentation.getLong("readyAt"),b8Presentation.getLong("readyStartedAt"));}
   if(b8!=null&&b8Presentation!=null)b8.pausePresented(b8Presentation.getLong("session"),b8Presentation.getLong("pauseReturnAt"),b8Presentation.getString("pauseCompletePhysical",""),b8Presentation.getLong("pauseCompleteAt"));
   boolean b8Route=b8Selected||(b8!=null&&b8.ownsRoute());
   liveV3=liveV3&&!b8Route;
   liveV2=liveV2&&!b8Route&&!liveV3;
   if(!liveV3 && peerHandoff!=null){peerHandoff.stop();peerHandoff=null;}
   handoff.selectLiveV2(liveV2,earlyHandoff,wakeAsPrimary,followNative);
   handoff.peerFrameReady(peerFrameReady,peerFrameCommitted);
   if(openingBaseCheck){openingBaseCheck=false;if(coordinatedLive&&appEnabled&&unlocked)closureState.departureObserved();}
   int physicalBase=closureState.refresh(heartbeat,angle,last,FoldThreshold.sanitize(openThreshold),
      FoldThreshold.sanitizeClosed(closedThreshold),jitterProtection);
   Bundle panels=liveV2?panelIdentity.snapshot():null;
   if(liveV2&&closureState.nativePosture()&&!handoff.innerActive()&&!handoff.active())panelIdentity.observeNative(panels,physicalBase);
   float physicalAngle=physicalHingeGate.filter(angle,last,physicalBase,closureState.sampledAt(),SystemClock.elapsedRealtime());
   boolean angleFresh=physicalAngle==0f||last>0&&heartbeat-last<750;
   float closedFiltered=Float.isFinite(physicalAngle)?closedHingeGate.filter(physicalAngle,closedThreshold,jitterProtection,angleFresh):Float.NaN;
   float effectiveAngle=Float.isFinite(closedFiltered)?openHingeGate.filter(closedFiltered,openThreshold,jitterProtection,angleFresh):Float.NaN;
   boolean eligibleStart=coordinatedLive&&appEnabled&&unlocked&&b8Thermal<3&&probeRequest==0;
   boolean activeScene=b8!=null&&b8.ownsRoute();
   // Confirm stationary offset endpoints only when the actual base/current and
   // foreground primary match. A parked partial leg cannot set a new anchor.
   int nativeEndpoint=0;
   if(!activeScene&&closureState.nativePosture()&&closureState.sampledAt()>0&&heartbeat-closureState.sampledAt()<=250){
    if(physicalBase==0&&!primaryInner)nativeEndpoint=HingeDepartureStart.OPENING;
    if(physicalBase==3&&primaryInner)nativeEndpoint=HingeDepartureStart.CLOSING;
   }
   int earlyDirection=departureStart.update(eligibleStart&&(!activeScene||departureStart.leading()),angle,physicalAngle,last,heartbeat,
       closedThreshold,openThreshold,jitterProtection,nativeEndpoint);
   startupPulse.armAt(eligibleStart&&!activeScene?departureStart.direction():0,departureStart.restingAngle(),closedThreshold,openThreshold);
   if(earlyDirection!=0)effectiveAngle=physicalAngle;
   String route=liveV3?"Live V3 native primary":coordinatedLive?"Live V2 coordinated native app":liveV2?(earlyHandoff?"Live V2 early handoff":"Live V2 Duo timing"):
       dual?(screenshotStartup?"dual window-first":"dual original"):"normal (dual OFF)";
   if(collecting)closureState.sample(angle,effectiveAngle,last>0&&heartbeat-last<750,route,unlocked);
   boolean effectAllowed=animationMode.update(behavior,effectiveAngle,last>0&&heartbeat-last<750)&&b8Thermal<3;
   int pauseMode=coordinatedLive?HingePausePolicy.V2_LATCH:b8Selected?2:dual?1:liveV2?HingePausePolicy.LIVE_V2:0;
   hingePause.update(appEnabled&&probeRequest==0,heartbeat,last,effectiveAngle,openThreshold,primaryInner?1:2,pauseMode,liveV3||pauseResumeMovement,unlocked&&effectAllowed,coordinatedLive?V2Settle.holdMillis(pauseHoldMs):pauseHoldMs);
   boolean stationary=hingePause.held();
   boolean mirrorMode=AnimationModePolicy.mirrors(mode);
   appEnabled=appEnabled&&effectAllowed;
   rotation.diagnostics(collecting&&b8Presentation!=null&&b8Presentation.getBoolean("rotationDiagnostic"));
   rotation.screenshotRelease(b8Route||(dual&&screenshotStartup));
   if(liveV3 && fade!=null){fade.close();fade=null;}
   if(!liveV3){
    if(fade==null)fade=new HandoffFade();
    fade.settings(fadeSmoothing,fadeGradualness,mirrorMode&&!debug,openThreshold,handoffAngle);
    fade.update(!liveV2&&!stationary&&!b8Route&&!HandoffBaseline.ENABLED&&live&&!dual&&appEnabled&&!handoff.probeHolding(),effectiveAngle,last>0&&heartbeat-last<750);
   }
   if(expansion!=null){expansion.motion(effectiveAngle,openThreshold);expansion.enabled(!liveV3&&!liveV2&&!stationary&&!b8Route&&!HandoffBaseline.ENABLED&&mirrorMode&&live&&!dual&&appEnabled&&!handoff.probeHolding());}
   boolean bridgeReady=true;
   boolean needsBridge=!liveV3&&!liveV2&&!stationary&&!b8Route&&!HandoffBaseline.ENABLED && mirrorMode && live && !dual && unlocked && appEnabled && handoff.active() && !handoff.probeHolding() && effectiveAngle>=handoffAngle && effectiveAngle<FoldThreshold.sanitize(openThreshold) && last>0 && heartbeat-last<750 && expansion!=null;
   if(needsBridge)bridgeReady=expansion.holdBeforeRelease();else if(expansion!=null)expansion.cancelReleaseWait();
   if(expansion!=null){
    boolean coverEnabled=!liveV3&&!liveV2&&!stationary&&!b8Route&&!HandoffBaseline.ENABLED&&mirrorMode&&live&&!dual&&unlocked&&appEnabled&&!handoff.probeHolding()&&last>0&&heartbeat-last<750;
    expansion.coverControl(coverEnabled,effectiveAngle,handoffAngle);
    if(coverEnabled && handoff.innerActive() && DirectHandoffPolicy.next(true,effectiveAngle,true,true,true,openThreshold,handoffAngle)==DirectHandoffPolicy.COVER)bridgeReady=expansion.coverBeforeSwitch() && bridgeReady;
   }
   if(collecting)concurrent.observeMotion(effectiveAngle,last>0&&heartbeat-last<2000,appEnabled&&unlocked&&!b8Route,openThreshold,route);
   boolean wasCoverHeld=handoff.active();
   if(b8Route){handoff.release();concurrent.release();if(b8!=null){b8.thermal(b8Thermal);b8.pause(stationary,hingePause.sourcePrimary());b8.update(b8Selected&&appEnabled&&unlocked,effectiveAngle,last,openThreshold,handoffAngle,earlyDirection,departureStart.restingAngle());}}
   else if(liveV3){
    if(peerHandoff==null){
     handoff.release();concurrent.release();
     peerHandoff=new org.duofold.live.experimental.b8.LivePeerHandoff();
    }
    peerHandoff.update(effectiveAngle,FoldThreshold.sanitize(openThreshold),last>0&&heartbeat-last<750,
        unlocked&&appEnabled,stationary,primaryInner,peerCommittedSession,peerLandingSession);
   }
   else if(liveV2){
    concurrent.release();
    if(earlyHandoff&&unlocked&&appEnabled)handoff.destinationDrawn(committedLeg,committedCapture);
    handoff.updateLiveV2(effectiveAngle,last,last>0&&heartbeat-last<750,unlocked&&appEnabled,
      primaryInner,physicalBase,openThreshold,handoffAngle,live,stationary,hingePause.sourcePrimary(),hingePause.startedAt(),
      panelIdentity.outgoingPrimary(panels,primaryInner),captureAttemptDone,capturedAt,startupReadyAt,startupNeedsRootAt,startupStagedAt);
   }
   else if(stationary){concurrent.release();handoff.holdPanel(hingePause.sourcePrimary(),hingePause.startedAt());}
   else if(!effectAllowed){handoff.release();concurrent.release();}else if(dual){handoff.release();concurrent.update(effectiveAngle,last>0&&heartbeat-last<2000,unlocked,primaryInner,secondaryReady,frozenSource,openThreshold,screenshotStartup,screenshotPrepared,handoffAngle);}else{concurrent.release();if(bridgeReady)handoff.update(effectiveAngle,last,last>0&&heartbeat-last<750,unlocked,live&&appEnabled,openThreshold,probeRequest,handoffAngle);}
   boolean timedCoverRelease=handoff.takeTimedCoverRelease();
   if(((wasCoverHeld && !handoff.active()) || timedCoverRelease) && expansion!=null)expansion.releaseReturned();
   if(handoff.probeHolding()&&fade!=null)fade.update(false,effectiveAngle,false);
   if(expansion!=null&&handoff.probeHolding())expansion.enabled(false);
   previewAllowed=!liveV3&&!liveV2&&!stationary&&!b8Route&&mirrorMode&&effectAllowed&&!handoff.probeNative()
      &&CoverPreviewPolicy.allowed(live,dual,primaryInner,unlocked,handoff.active());
   if(!previewAllowed)mirror.close();
   boolean idleMask=b8!=null&&b8.hasIdleBlack();
   if(panels==null||idleMask)panels=panelIdentity.snapshot(idleMask);
   if(idleMask){
    Bundle d0=panels.getBundle("d0"),d1=panels.getBundle("d1");
    b8.observeIdleMapping(panels.getLong("stamp"),d0==null?null:d0.getString("id"),d0==null?-1:d0.getInt("layerStack",-1),
      d1==null?null:d1.getString("id"),d1==null?-1:d1.getInt("layerStack",-1),
      d1==null?0:d1.getInt("w"),d1==null?0:d1.getInt("h"),d0!=null&&d0.getInt("state")==2&&d0.getInt("committed")==2);
   }
   boolean probing=probeRequest!=0||handoff.probeHolding();
   boolean probeEnded=previousProbeRequest&&!probing;
   previousProbeRequest=probing;
   if(collecting||probing||probeEnded)continuity.sample(handoff.probeHolding(),handoff.probeStatus());
   Bundle b=new Bundle();b.putInt("physicalBase",physicalBase);b.putLong("physicalBaseAt",closureState.sampledAt());b.putBoolean("b8Eligible",b8Selected&&appEnabled&&unlocked);b.putBundle("panelIdentity",liveV2?panelIdentity.withNativeRoles(panels):panels);
   if(collecting)b.putString("physicalState",closureState.state());
   if(liveV2){
    effectAllowed=effectAllowed&&!handoff.liveV2NativeLeg();
    b.putLong("liveV2ReturnUntil",handoff.nativeReturnUntil());
    b.putLong("liveV2EndpointPreviewLeg",handoff.endpointPreviewLeg());
    b.putLong("liveV2ExchangeAt",handoff.exchangeAt());b.putBoolean("liveV2EarlyHandoff",earlyHandoff);b.putBoolean("liveV2AnimateOutgoing",live);b.putInt("liveV2OriginSlot",handoff.liveV2OriginSlot());
    b.putLong("liveV2Session",handoff.liveV2Session());
    b.putLong("liveV2LegStart",handoff.liveV2LegStart());
    b.putBoolean("liveV2FollowNative",handoff.followsNativePrimary());
    b.putLong("liveV2NativeFrameReady",handoff.nativeFrameReady());
    b.putLong("liveV2PoseUntil",handoff.liveV2PoseUntil());
    b.putLong("outgoingSession",handoff.liveV2OutgoingSession());
    b.putLong("outgoingUntil",handoff.liveV2OutgoingUntil());
    b.putLong("startupUntil",handoff.startupFrameUntil(handoff.liveV2CaptureAt()));
    b.putLong("outgoingCaptureAt",handoff.liveV2CaptureAt());
    b.putString("outgoingPhysical",handoff.liveV2OutgoingPhysical());
   }
   if(coordinatedLive&&unlocked&&appEnabled&&b8!=null){
    org.duofold.live.experimental.b8.LiveB8Controller.SettledPanels pair=b8.settledPanels();
    if(pair.settledAt>0){
     Bundle primary=panels.getBundle("d0"),peer=panels.getBundle("d1");
     // Piggyback only the ownership epoch. The verified IDs already travel in
     // this reply's mapping and may differ from the preceding poll's D0/D1.
     if(primary!=null&&peer!=null&&LiveV2SourcePolicy.localPanel(pair.activePhysical)
         &&LiveV2SourcePolicy.localPanel(pair.parkedPhysical)&&pair.activePhysical.equals(primary.getString("id"))
         &&pair.parkedPhysical.equals(peer.getString("id"))&&primary.getInt("state")==2&&primary.getInt("committed")==2)
      b.putLong("settledPanelAt",pair.settledAt);
    }
   }
   b.putLong("hingePauseAt",hingePause.startedAt());
   // The coordinated scene stays alive through its verified dissolve; parked native UI stays clear.
   org.duofold.live.experimental.b8.LiveB8Controller.DepartureRotation departure=coordinatedLive&&b8!=null?b8.departureRotation():null;
   boolean rotationOwned=departure!=null&&departure.id>0;
   effectAllowed=effectAllowed&&(!hingePause.settled(heartbeat)||(b8Route&&b8!=null&&b8.sceneSession()>0));
   rotation.followStartingPrimary(coordinatedLive,rotationOwned?departure.rotation:-1);
   rotation.update(FoldRotationPolicy.animationEnabled(appEnabled,unlocked,effectAllowed||rotationOwned,
     hingePause.settled(heartbeat),rotationOwned||b8Route&&b8!=null&&b8.sceneSession()>0,handoff.probeHolding()),
     last>0&&heartbeat-last<750,effectiveAngle,openThreshold,
     coordinatedLive?(rotationOwned?departure.id:0):b8Route&&b8!=null&&b8.directScene()?b8.rotationSession():-1,last);
   if(b8!=null){
    long session=b8.sceneSession();
    Bundle scene=new Bundle();
    scene.putLong("session",session);
    scene.putBoolean("pauseCapture",b8.capturePauseRequested());
    // At rest, the client only consumes session and pauseCapture.
    if(session!=0||collecting){
     float rest=b8.closingRestFor(session);
     if(Float.isFinite(rest)){
      scene.putBoolean("earlyClosingSource",true);
      scene.putFloat("departureRestAngle",rest);
     }
     scene.putInt("heldRotation",rotationOwned?departure.rotation:-1);
     scene.putLong("pauseReturnAt",b8.pauseReturnAt());
     scene.putLong("pauseFadeAt",b8.pauseFadeAt());
     scene.putLong("inputReceivedAt",b8.sceneInputAt());
     scene.putBoolean("direct",b8.directScene());
     scene.putBoolean("liveIncoming",b8.liveIncoming());
     scene.putBoolean("liveOutgoing",b8.liveOutgoing());
     scene.putBoolean("primaryRequested",b8.primaryRequested());
     scene.putBoolean("nativeReadinessOnly",b8.nativeReadinessOnly());
     scene.putString("directStage",b8.directStage());
     scene.putBoolean("sceneMapped",b8.sceneMapped());
     scene.putInt("revision",b8.sceneRevision());
     scene.putInt("captureDisplay",b8.captureDisplay());
     scene.putString("capturePhysical",b8.capturePhysical());
     scene.putLong("primaryCheck",b8.primaryCheck());
     scene.putString("primaryCheckPhysical",b8.primaryCheckPhysical());
     scene.putBoolean("live",b8.livePresentation());
     scene.putBoolean("compositionProbeAllowed",b8.compositionProbeAllowed());
     scene.putString("source",b8.sceneSource());
     scene.putString("sourceKey",b8.sceneSourceKey());
     scene.putInt("task",b8.sceneTask());
     scene.putBoolean("home",b8.sceneHome());
     scene.putBoolean("workspace",b8.sceneWorkspace());
     scene.putIntArray("workspaceTasks",b8.sceneTasks());
    }
    b.putBundle("b8Presentation",scene);
   }
   if(liveV3||dual)b.putBundle("incomingHold",liveV3?peerHandoff.frames():concurrent.incomingHoldInfo());
   b.putBoolean("effectAllowed",effectAllowed);b.putBoolean("coverPreview",previewAllowed);b.putString("state",state);b.putBoolean("continuityNative",handoff.probeNative());b.putBoolean("nativeInner",concurrent.secondaryHasNativeContent()||handoff.probeNative());b.putBoolean("dualActive",liveV3?peerHandoff.active():dual&&concurrent.active());b.putString("handoff",liveV3?peerHandoff.status():b8Route&&b8!=null?b8.status():dual?concurrent.status:handoff.status);b.putInt("uid",android.os.Process.myUid());b.putInt("count",count);b.putInt("unique",unique.size());b.putFloat("rawAngle",angle);b.putFloat("angle",effectiveAngle);b.putFloat("min",min);b.putFloat("max",max);b.putLong("last",last);
   if(probeEnded||(collecting||probing)&&diagnostics.due(heartbeat)){
    b.putString("continuityProbe",handoff.probeStatus());b.putString("continuityTrace",continuity.report());
    if(collecting){
    b.putString("hingePauseReport",hingePause.report());
    b.putString("closedHingeGate",closedHingeGate.report()+"\n"+openHingeGate.report()+"\n"+physicalHingeGate.report());b.putString("screenshotTrace",concurrent.trace()+"\n"+handoff.trace()+"\n"+closureState.report());b.putString("rotationHold",rotation==null?"Rotation hold idle":rotation.report());b.putString("handoffFade",fade==null?"Handoff fade idle":fade.status);b.putString("bridgeTrace",b8!=null?(b8Route?"":"Retained B8 evidence; mode currently inactive.\n")+b8.report():expansion==null?"No bridge":expansion.report());b.putString("expansion",expansion==null?"Expansion idle":expansion.status);b.putString("readerDiagnostics",state+"; wallpaper log lines="+logLines+"; parsed responses="+matchingResponses+"; rejected timestamps="+staleResponses);b.putString("mirror",mirror.status);b.putString("raw",raw);
    }
   }
   reply.writeNoException();reply.writeBundle(b);return true;}
  if(code==3){stop();reply.writeNoException();return true;}return super.onTransact(code,data,reply,flags);
 }
 public synchronized void closeRoot(){FoldRotationHold pending=rotation;stop();if(pending!=null)pending.awaitRelease();}
 private synchronized void stop(){pulseRecipient=null;startupPulse.configure(false,Float.NaN,0,0,false);departureStart.reset();openingBaseCheck=false;if(peerHandoff!=null){peerHandoff.stop();peerHandoff=null;}if(b8!=null)b8.close();closedHingeGate.reset();openHingeGate.reset();physicalHingeGate.reset();hingePause.reset();previewAllowed=false;if(rotation!=null){rotation.close();rotation=null;}if(fade!=null){fade.close();fade=null;}if(expansion!=null){expansion.close();expansion=null;}if(capture!=null){capture.close();capture=null;}mirror.close();concurrent.release();handoff.release();generation++;if(process!=null){process.destroy();process=null;}state="Stopped";}
 private synchronized void start(String action){
  stop();DiagnosticWindow.setDeadline(0);diagnostics.reset();logLines=matchingResponses=staleResponses=0;count=0;unique.clear();angle=Float.NaN;min=180;max=0;last=0;raw="";state="Starting log reader";final int gen=generation;
  Thread reader=new Thread(()->{
   java.lang.Process child=null;
   try{
    child=new ProcessBuilder("logcat","-v","epoch","-T","1","-s","SprWallpaper|FoldInteractive:V","*:S").redirectErrorStream(true).start();
    synchronized(this){if(gen!=generation){child.destroy();return;}process=child;state="Listening";}
    AngleParser parser=new AngleParser(action);
    try(BufferedReader input=new BufferedReader(new InputStreamReader(child.getInputStream()))){String line;while((line=input.readLine())!=null){
     Float value=parser.parse(line);
     long epoch=value==null?-1:AngleParser.epochMillis(line);
     boolean pulse;
     synchronized(this){if(gen!=generation)return;logLines++;if(value==null)continue;matchingResponses++;
      // Timestamp freshness: never label buffered responses as current.
      long age=System.currentTimeMillis()-epoch;
      if(epoch<0 || age < -100 || age>1500){staleResponses++;continue;}
      angle=value;last=SystemClock.elapsedRealtime()-Math.max(0,age);count++;unique.add(value);min=Math.min(min,value);max=Math.max(max,value);raw=line;state="Receiving";
      pulse=startupPulse.sample(value,last,SystemClock.elapsedRealtime());
      if(pulse&&value>0f&&value<=10f)openingBaseCheck=true;
     }
     if(pulse)notifyStartup();
    }}
    synchronized(this){if(gen==generation)state="Log reader ended";}
   }catch(Exception ex){synchronized(this){if(gen==generation)state="Reader error: "+ex;}}
   finally{if(child!=null)child.destroy();}
  },"wallpaper-angle-reader");reader.setDaemon(true);reader.start();
  Thread timeout=new Thread(()->{while(true){try{Thread.sleep(1000);}catch(InterruptedException ignored){return;}synchronized(this){if(gen!=generation)return;if(SystemClock.elapsedRealtime()-heartbeat>2500){stop();return;}}}},"reader-lease");timeout.setDaemon(true);timeout.start();
 }
}
