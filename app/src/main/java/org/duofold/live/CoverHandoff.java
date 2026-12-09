package org.duofold.live;
import android.os.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.Executor;
import org.duofold.live.experimental.b8.LiveScreenV2Power;
/** A process-owned request: Android releases it if this Shizuku process dies. */
final class CoverHandoff {
 private final LiveScreenV2Power livePower;
 private final java.util.function.IntSupplier nativeSlot;
 CoverHandoff(java.util.function.BiPredicate<String,String> matchesNativePair,java.util.function.IntSupplier nativeSlot){
  this.nativeSlot=nativeSlot;
  livePower=new LiveScreenV2Power(note->event("LIVE_V2 "+note),matchesNativePair);
 }
 private volatile boolean liveV2;
 private boolean waitForEndpoint,earlyHandoff,wakeAsPrimary,followNativePrimary;
 private long concurrentTransferAt,peerFrameReadyAt,peerFrameCommittedAt;
 synchronized boolean followsNativePrimary(){return followNativePrimary&&legAnimatesOutgoing&&nativeSession>0;}
 synchronized void peerFrameReady(long queued,long committed){
  peerFrameReadyAt=queued;
  peerFrameCommittedAt=committed==queued?committed:0;
 }
 private long nativeSession,lastNativeSession,nativeHoldToken,lastEarlyRequest,recheckEarlyAt,legStartedAt;
 private static final float EARLY_DIRECTION_DELTA=4f;
 private float unanchoredAngle=Float.NaN,legStartAngle;
 private boolean waitingForNativePrimary,legAnimatesOutgoing;
 private long destinationPrimaryAt;
 private String destinationPhysical="";
 private Runnable endpointSourceRelease;
 private int nativeOriginSlot=-1;
 synchronized long exchangeAt(){
  if(followsNativePrimary())return concurrentTransferAt!=0?concurrentTransferAt:destinationPrimaryAt;
  return nativeSession>0?livePower.exchangeAt(legStartedAt):0;
 }
 private String lastNativePrimary="";
 synchronized int liveV2OriginSlot(){return earlyHandoff?nativeOriginSlot:-1;}
 synchronized void selectLiveV2(boolean selected){
  selectLiveV2(selected,false,false);
 }
 synchronized void selectLiveV2(boolean selected,boolean useEarlyHandoff,boolean preferDestinationWake){
  selectLiveV2(selected,useEarlyHandoff,preferDestinationWake,false);
 }
 synchronized void selectLiveV2(boolean selected,boolean useEarlyHandoff,boolean preferDestinationWake,boolean followNative){
  wakeAsPrimary=preferDestinationWake;
  boolean nativeRoute=selected&&useEarlyHandoff;
  boolean follow=nativeRoute&&followNative;
  if(liveV2==selected&&earlyHandoff==nativeRoute&&followNativePrimary==follow)return;
  release();liveV2=selected;earlyHandoff=nativeRoute;followNativePrimary=follow;waitForEndpoint=false;
  if(selected)livePower.enable();
 }
 private static final long OUTGOING_CAPTURE_BUDGET_MS=96;
 private long preparingAt,outgoingAt,switchedAt;
 private boolean sourceValidated;
 private long preparationDeadline(){
  return sourceValidated?Math.min(preparingAt+LiveV2SourcePolicy.POWER_PREPARATION_MS,
      v2LastInput+StaleHandoffGrace.MAX_AGE_MS):preparingAt+LiveV2SourcePolicy.CAPTURE_WINDOW_MS;
 }
 private Runnable cancelRetry,v2Watchdog;
 private long watchdogAt;
 private long returnStarted;
 private boolean returnCaptureIssued;
 private boolean originInner,requestedInner;
 private String outgoingPhysical="";
 private float parkedAngle=Float.NaN;
 synchronized long liveV2Session(){if(earlyHandoff)return nativeSession;return preparingAt!=0?preparingAt:livePower.session();}
 synchronized long liveV2LegStart(){return earlyHandoff && nativeSession!=0 ? legStartedAt : 0;}
 synchronized long liveV2OutgoingSession(){
  if(earlyHandoff)return nativeSession;
  if(outgoingPhysical.isEmpty())return 0;
  return preparingAt!=0?preparingAt:livePower.presentationSession();
 }
 synchronized long liveV2CaptureAt(){return outgoingAt;}
 // Read-only. A held return can use the same session with a different capture.
 synchronized long startupFrameUntil(long ticket){
  if(ticket<=0||!liveV2||outgoingAt!=ticket)return 0;
  // Presentation can run alongside the native request. A reversal revokes the
  // old capture ticket even when the same motion session spans both legs.
  if(earlyHandoff)return nativeSession==0||outgoingPhysical.isEmpty()?0:
      Math.min(liveV2PoseUntil(),legStartedAt+LiveV2SourcePolicy.STARTUP_LAYER_MS);
  if(returnStarted!=0||liveV2Session()!=ticket)return 0;
  if(preparingAt==ticket)return preparationDeadline();
  return Math.min(liveV2OutgoingUntil(),switchedAt+LiveV2SourcePolicy.STARTUP_LAYER_MS);
 }
 synchronized boolean liveV2NativeLeg(){return waitForEndpoint;}
 synchronized long endpointPreviewLeg(){return followNativePrimary?livePower.endpointPreviewLeg():0;}
 // A display callback can arrive seconds into a slow fold. Mapping reads have
 // their own lease and cannot authorize a startup image or extend its lifetime.
 synchronized long panelMappingUntil(long leg){
  if(leg<=0||!followNativePrimary)return 0;
  if(followsNativePrimary()&&leg==legStartedAt)return liveV2PoseUntil();
  return leg==Math.abs(endpointPreviewLeg())?nativeReturnUntil():0;
 }
 synchronized long nativeReturnUntil(){return earlyHandoff?livePower.returnDeadline():0;}
 synchronized long liveV2PoseUntil(){
  if(earlyHandoff)return nativeSession>0?v2LastInput+StaleHandoffGrace.MAX_AGE_MS:0;
  return livePower.session()!=0&&owned!=null?v2LastInput+StaleHandoffGrace.MAX_AGE_MS:0;
 }
 synchronized long liveV2OutgoingUntil(){
  if(earlyHandoff)return liveV2PoseUntil();
  if(outgoingPhysical.isEmpty())return 0;
  if(preparingAt!=0)return preparationDeadline();
  long motionDeadline=liveV2PoseUntil();
  return motionDeadline!=0?motionDeadline:livePower.returnDeadline();
 }
 private void abandonPreparation(String reason){
  if(preparingAt==0)return;
  livePower.cancelPreparation(preparingAt,reason);
  preparingAt=0;outgoingPhysical="";
 }
 private void leaveLiveLeg(String reason){
  long session=liveV2Session();
  if(session!=0)event("LIVE_V2 NATIVE_FOR_LEG session="+session+" reason="+reason);
  waitForEndpoint=true;
  preparingAt=0;returnStarted=0;outgoingPhysical="";parkedAngle=Float.NaN;
  livePower.stop(reason);releaseOwned();
  status="Live V2: Android controls this fold";
 }
 private long liveDeadline(){
  if(earlyHandoff)return nativeSession>0||nativeHoldToken!=0&&owned!=null?v2LastInput+StaleHandoffGrace.MAX_AGE_MS:0;
  if(preparingAt!=0)return preparationDeadline();
  if(livePower.session()!=0||(owned!=null&&Float.isFinite(parkedAngle)))return v2LastInput+StaleHandoffGrace.MAX_AGE_MS;
  return 0;
 }
 // Arm on acquisition, so even silence from the client cannot renew the held panel indefinitely.
 // Normal polls update the sample timestamp without adding a timer for every reply.
 private void scheduleLiveDeadline(){
  long deadline=liveDeadline();
  if(v2Watchdog!=null){
   if(deadline!=0&&watchdogAt<=deadline)return;
   delayHandler.removeCallbacks(v2Watchdog);v2Watchdog=null;
  }
  if(deadline==0)return;
  watchdogAt=deadline;
  v2Watchdog=new Runnable(){public void run(){synchronized(CoverHandoff.this){
   if(v2Watchdog!=this)return;
   v2Watchdog=null;
   long due=liveDeadline();
   if(due!=0&&SystemClock.elapsedRealtime()>=due){
    if(earlyHandoff){waitForEndpoint=true;abortEarlyHandoff("hinge input expired");}
    else leaveLiveLeg(preparingAt!=0?"startup protection incomplete at deadline":"hinge input expired");
   }else scheduleLiveDeadline();
  }}};
  handoffHandler().postDelayed(v2Watchdog,Math.max(1,deadline-SystemClock.elapsedRealtime()));
 }
 private boolean captureBeforeReturn(boolean targetInner,boolean primaryInner,String primary,long completed){
  if(owned==null||innerHeld==targetInner||livePower.session()==0)return false;
  if(primaryInner==targetInner&&!primary.isEmpty())return false;
  long now=SystemClock.elapsedRealtime();
  if(returnStarted==0){returnStarted=now;returnCaptureIssued=false;}
  if(now-returnStarted>=OUTGOING_CAPTURE_BUDGET_MS)return false;
  if(!returnCaptureIssued){
   // A cold or just-remapped display may initially have no reliable identity.
   // Keep the current image and spend only the existing capture budget waiting.
   if(primaryInner!=innerHeld||primary.isEmpty())return true;
   returnCaptureIssued=true;outgoingAt=now;outgoingPhysical=primary;
   event("LIVE_V2 RETURN_CAPTURE session="+livePower.session()+" physical="+primary+" target="+(targetInner?"inner":"cover"));
  }
  return completed!=outgoingAt;
 }
 synchronized String liveV2OutgoingPhysical(){return outgoingPhysical;}
 // A separate bounded brightness hold can cover the native return.
 private static final float V2_ENDPOINT_APPROACH_DEGREES=20f;
 private boolean v2Opening;
 private float v2Extremum,v2OpenThreshold;
 private long v2LastInput;
 // A physical endpoint anchors the next direction, even if Android remaps D0 first.
 private void finishEarlyLeg(String reason){
  if(nativeSession!=0)event("LIVE_V2 EARLY_END session="+nativeSession+" reason="+reason+
      " destinationD0DuringMotion="+(destinationPrimaryAt==0?"unobserved":(destinationPrimaryAt-legStartedAt)+"ms"));
  nativeSession=0;nativeOriginSlot=-1;waitingForNativePrimary=false;lastNativePrimary="";recheckEarlyAt=0;outgoingAt=0;outgoingPhysical="";
 }
 private void yieldEarlyLeg(String reason){
  event("LIVE_V2 NATIVE_FOR_LEG leg="+legStartedAt+" reason="+reason);
  waitForEndpoint=true;abortEarlyHandoff(reason);
 }
 private long windowCheckLeg,windowCheckAfter,nativeFrameReadyLeg;
 private boolean windowCheckPending;
 synchronized long nativeFrameReady(){return nativeFrameReadyLeg;}
 private synchronized boolean checkingDestination(long leg,String id){
  return followsNativePrimary()&&leg==legStartedAt&&destinationPrimaryAt>0&&id.equals(destinationPhysical)&&id.equals(lastNativePrimary)
      &&livePower.primaryOn(id);
 }
 synchronized void destinationDrawn(long leg,long stamp){
  livePower.destinationDrawn(leg,stamp);
  if(!followsNativePrimary()||leg!=legStartedAt||destinationPrimaryAt<=0||stamp<exchangeAt()||
      nativeFrameReadyLeg==leg||windowCheckPending||SystemClock.elapsedRealtime()<windowCheckAfter)return;
  String target=lastNativePrimary;
  long primarySince=destinationPrimaryAt;
  windowCheckAfter=SystemClock.elapsedRealtime()+64;
  windowCheckLeg=leg;
  windowCheckPending=true;
  if(!LiveV2WindowReadiness.request(target,()->checkingDestination(leg,target),ready->{
   synchronized(CoverHandoff.this){
    if(windowCheckLeg!=leg)return;
    windowCheckPending=false;
    if(ready&&destinationPrimaryAt==primarySince&&checkingDestination(leg,target)){
     nativeFrameReadyLeg=leg;
     event("LIVE_V2 NATIVE_WINDOW_AND_GLASS_READY leg="+leg+" physical="+target);
    }
   }
  }))windowCheckPending=false;
 }
 private void abortEarlyHandoff(String reason){
  finishEarlyLeg(reason);nativeHoldToken=0;parkedAngle=Float.NaN;unanchoredAngle=Float.NaN;
  livePower.stop(reason);releaseOwned();
 }
 private void beginEarlyLeg(boolean opening,boolean animateOutgoing,float angle,long now){
  v2Opening=opening;legStartAngle=v2Extremum=angle;legStartedAt=now;waitingForNativePrimary=false;destinationPrimaryAt=0;destinationPhysical="";
  legAnimatesOutgoing=animateOutgoing;concurrentTransferAt=0;peerFrameReadyAt=0;peerFrameCommittedAt=0;
  windowCheckLeg=0;windowCheckAfter=0;nativeFrameReadyLeg=0;windowCheckPending=false;
  nativeOriginSlot=opening?0:1;
  outgoingPhysical="";outgoingAt=0;
  event("LIVE_V2 EARLY_LEG session="+nativeSession+" direction="+(opening?"opening":"closing")+
      " target="+(opening?"inner":"cover"));
 }
 // If preparation loses the race with the hinge, give up the source posture
 // during motion. Keep observing this leg so a native destination can still animate.
 private void returnSourceDuringMotion(boolean targetInner){
  waitingForNativePrimary=true;
  endLiveMovement(targetInner,false,"source preparation passed half of the remaining travel",LiveScreenV2Power.NATIVE_POSTURE);
  event("LIVE_V2 SOURCE_RELEASE_DURING_MOTION leg="+legStartedAt+" target="+(targetInner?"inner":"cover"));
  releaseOwned();
 }
 private void clearEndpointSourceRelease(){
  if(endpointSourceRelease!=null){delayHandler.removeCallbacks(endpointSourceRelease);endpointSourceRelease=null;}
 }
 // The filtered hinge can reach 0 before Samsung samples CLOSED. Canceling to
 // its still-inner base would insert an extra single-inner posture before cover.
 private boolean awaitEndpointBase(boolean targetInner,int base){
  if(!followNativePrimary||!legAnimatesOutgoing||owned==null||
     base==0||nativeSlot.getAsInt()==(targetInner?1:0))return false;
  if(endpointSourceRelease!=null)return true;
  long remaining=livePower.returnDeadline()-SystemClock.elapsedRealtime();
  if(remaining<=0)return false;
  Object request=owned;
  endpointSourceRelease=new Runnable(){public void run(){synchronized(CoverHandoff.this){
   if(endpointSourceRelease!=this)return;
   endpointSourceRelease=null;
   if(owned==request)releaseOwned();
  }}};
  handoffHandler().postDelayed(endpointSourceRelease,remaining);
  event("LIVE_V2 AWAIT_ENDPOINT_BASE target="+(targetInner?"inner":"cover")+" boundMs="+remaining);
  return true;
 }
 private void updateEarlyHandoff(float angle,long sample,boolean valid,boolean allowed,boolean endpoint,
     int base,boolean primaryInner,String physical,boolean preview,boolean stationary,int source,long holdToken,
     long now,long sourceReadyAt){
  if(!allowed||base<0){abortEarlyHandoff(!allowed?"host unavailable":"posture unavailable");return;}
  if(endpoint){
   boolean inner=base!=0&&angle>0;
   endLiveMovement(inner,true,"endpoint");
   finishEarlyLeg("endpoint");nativeHoldToken=0;waitForEndpoint=false;
   parkedAngle=inner?v2OpenThreshold:0f;unanchoredAngle=Float.NaN;
   if(awaitEndpointBase(inner,base))return;
   if(inner||base==0||!deferClosingRelease(0,true,true,true))releaseOwned();
   return;
  }
  if(waitForEndpoint)return;
  long deadline=liveDeadline();
  if(deadline!=0&&now>=deadline){waitForEndpoint=true;abortEarlyHandoff("hinge input expired");return;}
  if(!valid)return;
  v2LastInput=sample;
  clearEndpointSourceRelease();
  if(delay.active())clearDelay("reopening");
  // A stationary choice that would exchange the two physical panels must pass
  // the same protection as a moving handoff. Parking on the current D0 needs none.
  boolean parkedPeer=stationary&&((source==1)!=primaryInner);
  if(stationary&&(!parkedPeer||followNativePrimary&&preview)&&!physical.isEmpty()){
   if(nativeHoldToken!=holdToken){
    boolean chosenInner=source==1;
    boolean returnToBase=nativeSlot.getAsInt()==(chosenInner?1:0);
    if(!returnToBase)holdPanel(source,holdToken);
    int settledState=returnToBase?base:(chosenInner?innerId:coverId);
    endLiveMovement(chosenInner,false,"hinge settled",settledState);
    finishEarlyLeg("hinge settled");parkedAngle=angle;nativeHoldToken=holdToken;
    if(returnToBase)releaseOwned();
   }
   return;
  }
  nativeHoldToken=0;
  if(nativeSession==0){
   if(now<=lastNativeSession)return;
   boolean opening;
   if(parkedPeer)opening=source==1;
   else if(Float.isFinite(parkedAngle)&&angle!=parkedAngle)opening=angle>parkedAngle;
   else if(!physical.isEmpty()&&((!primaryInner&&angle<=V2_ENDPOINT_APPROACH_DEGREES)||
           (primaryInner&&angle>=v2OpenThreshold-V2_ENDPOINT_APPROACH_DEGREES)))opening=!primaryInner;
   else{
    // A service enabled halfway through a fold has no known direction yet.
    if(!Float.isFinite(unanchoredAngle))unanchoredAngle=angle;
    if(Math.abs(angle-unanchoredAngle)<EARLY_DIRECTION_DELTA)return;
    opening=angle>unanchoredAngle;
   }
   parkedAngle=unanchoredAngle=Float.NaN;nativeSession=lastNativeSession=now;
   beginEarlyLeg(opening,preview,angle,now);
  }else if(parkedPeer?v2Opening!=(source==1):(v2Opening?angle<=v2Extremum-EARLY_DIRECTION_DELTA:angle>=v2Extremum+EARLY_DIRECTION_DELTA)){
   beginEarlyLeg(!v2Opening,preview,angle,now);
  }else if(preview!=legAnimatesOutgoing){
   if(now<=legStartedAt)return;
   beginEarlyLeg(v2Opening,preview,angle,now);
  }
  v2Extremum=v2Opening?Math.max(v2Extremum,angle):Math.min(v2Extremum,angle);
  if(!physical.isEmpty()&&!physical.equals(lastNativePrimary)){
   event("LIVE_V2 NATIVE_PRIMARY session="+nativeSession+" physical="+physical+" elapsedMs="+(now-nativeSession));
   lastNativePrimary=physical;
  }
  boolean targetInner=v2Opening;
  if(followsNativePrimary()&&!physical.isEmpty()&&primaryInner!=targetInner&&destinationPrimaryAt!=0){
   destinationPrimaryAt=0;destinationPhysical="";nativeFrameReadyLeg=0;
  }
  if(destinationPrimaryAt==0&&!physical.isEmpty()&&primaryInner==targetInner){
   destinationPrimaryAt=now;destinationPhysical=physical;
   event("LIVE_V2 DESTINATION_PRIMARY_DURING_MOTION leg="+legStartedAt+" physical="+physical+
       " hinge="+angle+" elapsedMs="+(now-legStartedAt));
  }
  if(waitingForNativePrimary){
   if(physical.isEmpty()||primaryInner!=targetInner)return;
   waitingForNativePrimary=false;
  }
  if(!preview){outgoingPhysical="";outgoingAt=0;}
  if(preview&&primaryInner!=targetInner&&outgoingAt==0&&!physical.isEmpty()){
   outgoingPhysical=physical;outgoingAt=now;
   event("LIVE_V2 OUTGOING_CAPTURE session="+nativeSession+" physical="+physical);
  }
  if(followsNativePrimary()){
   followPhysicalPosture(angle,targetInner,primaryInner,physical,sourceReadyAt);
   return;
  }
  if(livePower.session()!=legStartedAt){
   if(physical.isEmpty()||primaryInner!=targetInner){
    float halfway=(legStartAngle+(targetInner?v2OpenThreshold:0f))*.5f;
    boolean passedHalfway=targetInner?angle>=halfway:angle<=halfway;
    boolean preparing=livePower.preparingEarly(legStartedAt);
    boolean sourceReady=!preview||outgoingAt>0&&sourceReadyAt==outgoingAt;
    LiveScreenV2Power.StartupDecision decision=preparing?
        livePower.startupDecision(legStartedAt,sourceReady,false):LiveScreenV2Power.StartupDecision.WAIT;
    boolean directWake=decision==LiveScreenV2Power.StartupDecision.WAKE_AS_PRIMARY;
    boolean switchReady=(directWake||decision==LiveScreenV2Power.StartupDecision.SWITCH)&&!physical.isEmpty()&&now>=recheckEarlyAt;
    if(!switchReady&&(passedHalfway||now-legStartedAt>=LiveV2SourcePolicy.POWER_PREPARATION_MS)){
     returnSourceDuringMotion(targetInner);return;
    }
    if(physical.isEmpty())return;
    if(!preparing){
     livePower.prepareEarly(nativeSession,legStartedAt,primaryInner,physical,owned==null?-1:(innerHeld?innerId:coverId),preview,wakeAsPrimary);
     return;
    }
    if(decision==LiveScreenV2Power.StartupDecision.NATIVE){yieldEarlyLeg("source protection unavailable");return;}
    if(decision==LiveScreenV2Power.StartupDecision.PREWARM){
     if(owned==null||innerHeld!=primaryInner)changeState(primaryInner,0,physical);
     if(owned==null||innerHeld!=primaryInner){yieldEarlyLeg("source posture unavailable");return;}
     livePower.sourceConcurrent(legStartedAt,primaryInner?innerId:coverId);
     return;
    }
    if(!switchReady)return;
    changeState(targetInner,legStartedAt);
    if(recheckEarlyAt>now)return;
    if(owned==null||innerHeld!=targetInner){yieldEarlyLeg("protected exchange unavailable");return;}
    status=(directWake?"Live V2: direct wake to ":"Live V2: brightness-protected handoff to ")+(targetInner?"inner":"cover");
   }else{
    // The platform already put the destination on D0. No primary exchange is needed.
    if(owned==null||innerHeld!=targetInner)changeState(targetInner,0,physical);
    if(owned==null||innerHeld!=targetInner){yieldEarlyLeg("native primary unavailable");return;}
    livePower.keepBothOn(nativeSession,legStartedAt,targetInner,targetInner?innerId:coverId,preview);
   }
  }
  float remaining=targetInner?v2OpenThreshold-angle:angle;
  livePower.update(targetInner,remaining<=32f,!targetInner,remaining<=8f);
 }
 // Establish the source-primary concurrent state first. Replace that same
 // request directly once the prepared pair is ready for the physical handoff.
 private void followPhysicalPosture(float angle,boolean targetInner,boolean primaryInner,String physical,long sourceReadyAt){
  if(physical.isEmpty()||SystemClock.elapsedRealtime()<recheckEarlyAt)return;
  int baseSlot=nativeSlot.getAsInt();
  if(baseSlot<0)return;
  if(owned==null){
   if(baseSlot!=(primaryInner?1:0)||
       primaryInner!=targetInner&&(outgoingAt==0||peerFrameReadyAt!=outgoingAt))return;
   changeState(primaryInner,0,physical);
   if(owned==null){
    if(SystemClock.elapsedRealtime()>=recheckEarlyAt)yieldEarlyLeg("same-primary concurrency unavailable");
    return;
   }
   event("LIVE_V2 SAME_PRIMARY_CONCURRENT leg="+legStartedAt+" physical="+physical);
  }
  // A successful request may precede the new D0 by hundreds of milliseconds.
  // A stale mapping cannot undo a pending transfer or redirect its power leases.
  if(primaryInner!=innerHeld)return;
  livePower.keepBothOn(nativeSession,legStartedAt,primaryInner,primaryInner?innerId:coverId,true);
  boolean crossed=targetInner?baseSlot==1:angle<=HandoffSettings.closing(handoffAngle);
  if(primaryInner!=targetInner&&crossed&&outgoingAt>0&&
      peerFrameCommittedAt==outgoingAt&&sourceReadyAt==outgoingAt){
   long decision=SystemClock.elapsedRealtime();
   changeState(targetInner,0,physical);
   if(owned==null){
    if(nativeSession!=0)yieldEarlyLeg("concurrent transfer unavailable");
    return;
   }
   if(innerHeld!=targetInner)return;
   concurrentTransferAt=decision;
   event("LIVE_V2 CONCURRENT_PRIMARY_TRANSFER leg="+legStartedAt+" from="+physical+
       " target="+(targetInner?"inner":"cover")+" angle="+angle);
   livePower.concurrentTransferred(legStartedAt,targetInner,targetInner?innerId:coverId);
   return;
  }
  float remaining=targetInner?v2OpenThreshold-angle:angle;
  livePower.update(primaryInner,primaryInner==targetInner&&remaining<=32f,!targetInner,
      primaryInner==targetInner&&remaining<=8f);
 }
 synchronized void updateLiveV2(float angle,long sampleAt,boolean fresh,boolean allowed,boolean primaryInner,
    int base,float open,float handoff,boolean preview,boolean stationary,int pauseSource,long pauseToken,
    String nativePrimary,long captureAttemptDone,long capturedAt,long startupReadyAt,long startupNeedsRootAt,long startupStagedAt){
  long identity=Binder.clearCallingIdentity();
  try{
   handoffAngle=HandoffSettings.angle(handoff);
   float openEndpoint=FoldThreshold.sanitize(open);
   long now=SystemClock.elapsedRealtime();
   boolean validInput=fresh&&Float.isFinite(angle)&&sampleAt>0&&sampleAt>=v2LastInput&&sampleAt<=now&&base>=0;
   boolean endpoint=base==0||(validInput&&(angle<=0||angle>=openEndpoint));
   if(base==0)observedAngle=0;else if(validInput)observedAngle=angle;
   if(earlyHandoff){
    v2OpenThreshold=openEndpoint;
    updateEarlyHandoff(angle,sampleAt,validInput,allowed,endpoint,base,primaryInner,nativePrimary,
      preview,stationary,pauseSource,pauseToken,now,startupReadyAt);
    return;
   }
   if(!allowed){
    if(liveV2Session()!=0||owned!=null)leaveLiveLeg("host unavailable");
    else{livePower.stop("host unavailable");outgoingPhysical="";}
    if(endpoint)waitForEndpoint=false;
    return;
   }
   long deadline=liveDeadline();
   if(!endpoint&&deadline!=0&&now>=deadline){
    leaveLiveLeg(preparingAt!=0?"startup protection incomplete at deadline":"hinge input expired");return;
   }
   if(!endpoint&&!validInput){
    // Keep only this leg's existing pose and ownership. No transitions use stale input.
    if(base<0&&(liveV2Session()!=0||owned!=null))leaveLiveLeg("physical posture unavailable");
    return;
   }
   v2OpenThreshold=openEndpoint;
   if(validInput)v2LastInput=sampleAt;
   if(endpoint){
    boolean nativeInner=base!=0&&angle>0;
    // Physical closure takes precedence over any outgoing capture.
    if(base!=0&&preview&&captureBeforeReturn(nativeInner,primaryInner,nativePrimary,captureAttemptDone))return;
    abandonPreparation("endpoint before startup remap");returnStarted=0;parkedAngle=Float.NaN;
    endLiveMovement(nativeInner,true,"endpoint");
    if(nativeInner||!deferClosingRelease(0,true,true,true))releaseOwned();
    waitForEndpoint=false;return;
   }
   if(delay.active())clearDelay("reopening");
   if(waitForEndpoint)return;
   boolean settlingOnDestination=stationary&&preparingAt!=0&&requestedInner!=originInner&&requestedInner==(pauseSource==1);
   if(stationary&&!settlingOnDestination){
    if(preview&&captureBeforeReturn(pauseSource==1,primaryInner,nativePrimary,captureAttemptDone))return;
    abandonPreparation("settled before startup remap");returnStarted=0;parkedAngle=angle;
    holdPanel(pauseSource,pauseToken);
    endLiveMovement(pauseSource==1,false,"hinge settled");return;
   }
   returnStarted=0;
   if(livePower.session()==0){
    if(preparingAt==0){
     originInner=owned==null?primaryInner:innerHeld;
     v2Opening=Float.isFinite(parkedAngle)&&angle!=parkedAngle?angle>parkedAngle:!originInner;
     requestedInner=preview?v2Opening:originInner;
     parkedAngle=Float.NaN;v2Extremum=angle;
     outgoingPhysical="";sourceValidated=false;preparingAt=now;outgoingAt=now;
    }
    if(requestedInner!=originInner){
     boolean reversed=v2Opening?angle<=v2Extremum-4f:angle>=v2Extremum+4f;
     if(!preview||reversed){leaveLiveLeg(!preview?"outgoing animation disabled":"movement reversed before switch");return;}
     v2Extremum=v2Opening?Math.max(v2Extremum,angle):Math.min(v2Extremum,angle);
    }
    if(preview&&requestedInner!=originInner&&outgoingPhysical.isEmpty()){
     if(primaryInner!=originInner){leaveLiveLeg("Android changed the primary during capture setup");return;}
     if(nativePrimary.isEmpty())return;
     outgoingPhysical=nativePrimary;
     event("LIVE_V2 OUTGOING_CAPTURE session="+preparingAt+" physical="+outgoingPhysical);
     if(DeviceCompatibility.isEligible(Build.MODEL,Build.VERSION.SDK_INT))
      livePower.prepare(preparingAt,originInner,outgoingPhysical,owned==null?-1:(innerHeld?innerId:coverId),startupStagedAt>=0);
     return;
    }
    long inputAt=preparingAt;
    if(!outgoingPhysical.isEmpty()){
     if(primaryInner!=originInner||(!nativePrimary.isEmpty()&&!outgoingPhysical.equals(nativePrimary))){
      leaveLiveLeg("Android changed the primary during capture setup");return;
     }
     if(captureAttemptDone==inputAt&&capturedAt!=inputAt){leaveLiveLeg("outgoing capture failed");return;}
     if(nativePrimary.equals(outgoingPhysical)&&capturedAt==inputAt)sourceValidated=true;
     LiveScreenV2Power.StartupDecision decision=livePower.startupDecision(inputAt,sourceValidated&&startupReadyAt==inputAt,sourceValidated&&startupStagedAt==inputAt);
     if(decision==LiveScreenV2Power.StartupDecision.NATIVE){leaveLiveLeg("source power or brightness preparation unavailable");return;}
     if(!outgoingPhysical.equals(nativePrimary))return;
     if(decision==LiveScreenV2Power.StartupDecision.PREWARM){
      boolean acquireSource=owned==null;
      if(acquireSource)changeState(originInner);
      if(preparingAt!=inputAt||owned==null||innerHeld!=originInner){leaveLiveLeg("source concurrent posture unavailable");return;}
      livePower.sourceConcurrent(inputAt,originInner?innerId:coverId);
      event("LIVE_V2 SOURCE_CONCURRENT session="+inputAt+" primary="+outgoingPhysical+" acquired="+acquireSource+
          " waitingForWindow="+(startupNeedsRootAt==inputAt));
      return;
     }
     if(decision==LiveScreenV2Power.StartupDecision.DIRECT)
      event("LIVE_V2 DIRECT_FROM_NATIVE session="+inputAt+" outgoing="+outgoingPhysical+" peer OFF/committed; GPU source staged");
     else if(decision!=LiveScreenV2Power.StartupDecision.SWITCH)return;
    }
    switchedAt=SystemClock.elapsedRealtime();
    if(owned==null||innerHeld!=requestedInner)changeState(requestedInner);
    if(preparingAt!=inputAt||owned==null||innerHeld!=requestedInner){leaveLiveLeg("startup request failed");return;}
    preparingAt=0;
    livePower.start(inputAt,innerHeld);
    if(preview)status="Live V2: native "+(innerHeld?"inner":"cover")+" layout";
    event("LIVE_V2 MOTION session="+inputAt+" primary="+(innerHeld?"inner":"cover")+
          " origin="+(originInner?"inner":"cover")+" sourceWaitMs="+(now-inputAt));
    if(settlingOnDestination){
     parkedAngle=angle;holdPanel(pauseSource,pauseToken);
     endLiveMovement(innerHeld,false,"hinge settled during preparation");return;
    }
   }
   if(preview){
    if(v2Opening&&angle<=v2Extremum-4f){v2Opening=false;v2Extremum=angle;}
    else if(!v2Opening&&angle>=v2Extremum+4f){v2Opening=true;v2Extremum=angle;}
    v2Extremum=v2Opening?Math.max(v2Extremum,angle):Math.min(v2Extremum,angle);
    boolean approaching=v2Opening?angle>=openEndpoint-V2_ENDPOINT_APPROACH_DEGREES:angle<=V2_ENDPOINT_APPROACH_DEGREES;
    livePower.update(innerHeld,approaching,!v2Opening);return;
   }
   // With the preview disabled, the destination needs its native layout at the saved angle.
   int next=DirectHandoffPolicy.next(innerHeld,angle,true,true,true,open,handoffAngle);
   if(next==DirectHandoffPolicy.INNER||next==DirectHandoffPolicy.COVER){
    if(!livePower.readyAtSavedAngle(innerHeld,innerHeld?innerId:coverId))return;
    event("LIVE_V2 PRIMARY_SWITCH target="+(next==DirectHandoffPolicy.INNER?"inner":"cover")+" session="+livePower.session());
    changeState(next==DirectHandoffPolicy.INNER);
    if(owned==null){livePower.stop("state request failed");waitForEndpoint=true;return;}
   }
   boolean nearSwitch=innerHeld?angle<=HandoffSettings.closing(handoffAngle)+V2_ENDPOINT_APPROACH_DEGREES:
                                angle>=handoffAngle-V2_ENDPOINT_APPROACH_DEGREES;
   livePower.update(innerHeld,nearSwitch,innerHeld);
  }finally{scheduleLiveDeadline();Binder.restoreCallingIdentity(identity);}
 }
 private void endLiveMovement(boolean nativeInner,boolean fullEndpoint,String reason){
  int parkedState=!fullEndpoint&&owned!=null&&innerHeld==nativeInner?(innerHeld?innerId:coverId):-1;
  endLiveMovement(nativeInner,fullEndpoint,reason,parkedState);
 }
 private void endLiveMovement(boolean nativeInner,boolean fullEndpoint,String reason,int parkedState){
  long session=livePower.session();
  if(session==0&&earlyHandoff&&livePower.preparingEarly(legStartedAt))session=legStartedAt;
  if(session==0){
   if(fullEndpoint)livePower.reachedEndpoint(nativeInner);
   return;
  }
  livePower.endpoint(nativeInner,fullEndpoint,parkedState);
  event("LIVE_V2 NATIVE_RETURN session="+session+" reason="+reason+" target="+(nativeInner?"inner":"cover"));
 }
 private void androidCanceledLiveV2(){
  if(!liveV2)return;
  if(earlyHandoff){
   if(waitingForNativePrimary)return;
   if(nativeSession!=0){
    boolean recent=SystemClock.elapsedRealtime()-v2LastInput<250;
    if(recent&&!v2Opening&&observedAngle<=6f)endLiveMovement(false,true,"Android returned near closed");
    else if(recent&&v2Opening&&observedAngle>=v2OpenThreshold-4f)endLiveMovement(true,true,"Android returned near open");
    else livePower.stop("Android canceled concurrent posture");
    finishEarlyLeg("Android canceled concurrent posture");waitForEndpoint=true;
   }
   return;
  }
  if(preparingAt!=0){abandonPreparation("Android canceled during startup");waitForEndpoint=true;return;}
  if(livePower.session()==0){
   if(Float.isFinite(parkedAngle)){
    parkedAngle=Float.NaN;waitForEndpoint=true;livePower.stop("Android canceled parked request");
   }
   return;
  }
  // A cancellation can precede the endpoint angle reply. Preserve only existing
  // leases near that endpoint. The worker independently checks native posture.
  boolean recent=SystemClock.elapsedRealtime()-v2LastInput<250;
  if(recent&&!v2Opening&&observedAngle<=6f)endLiveMovement(false,true,"Android returned near closed");
  else if(recent&&v2Opening&&observedAngle>=v2OpenThreshold-4f)endLiveMovement(true,true,"Android returned near open");
  else livePower.stop("Android canceled request");
  waitForEndpoint=true;
 }
 private Object manager,owned; private Method cancel,request; private Class<?> requestType,callbackType;
 private int coverId=-1,innerId=-1; private boolean innerHeld=false; private final HandoffPolicy policy=new HandoffPolicy();
 private final NativeContinuityProbe nativeProbe=new NativeContinuityProbe();
 synchronized boolean probeNative(){return nativeProbe.nativeVisible();}
 private final ContinuityProbePolicy probe=new ContinuityProbePolicy();
 synchronized boolean probeHolding(){return probe.holding();}
 synchronized String probeStatus(){return probe.status+"\n"+nativeProbe.report();}
 // Restore prewarm after alpha.5 showed no benefit from bypassing it.
 private static final boolean CLOSING_PREWARM_ENABLED=true;
 private final ClosingPrewarmPolicy prewarm=new ClosingPrewarmPolicy();
 private Runnable prewarmTimer;
 private void clearPrewarm(){if(delayHandler!=null && prewarmTimer!=null)delayHandler.removeCallbacks(prewarmTimer);prewarmTimer=null;}
 private void prepareCover(){
  changeState(true);
  if(owned==null || !innerHeld)return;
  final Object expected=owned;
  event("PREWARM cover: inner remains primary; bounded "+ClosingPrewarmPolicy.HOLD_MS+" ms; not panel ON proof");
  handoffHandler();
  prewarmTimer=()->{synchronized(CoverHandoff.this){
   if(owned!=expected || !innerHeld)return;
   event("PREWARM expired without handoff; releasing preparation");releaseOwned();
  }};
  delayHandler.postDelayed(prewarmTimer,ClosingPrewarmPolicy.HOLD_MS);
 }
 private float handoffAngle=HandoffSettings.DEFAULT;
 // Let Android complete closure; bound the cover request with the tested one-second fallback.
 private final ClosingReleaseDelay delay=new ClosingReleaseDelay();
 private Handler delayHandler;
 private Handler handoffHandler(){
  if(delayHandler==null){HandlerThread thread=new HandlerThread("Duo-closing-release");thread.start();delayHandler=new Handler(thread.getLooper());}
  return delayHandler;
 }
 private Runnable delayTimer;
 private boolean timedCoverReleased;
 synchronized boolean takeTimedCoverRelease(){boolean value=timedCoverReleased;timedCoverReleased=false;return value;}
 private void clearDelay(String reason){
  if(delay.active())event("CLOSE_DELAY END reason="+reason+"; age="+(SystemClock.elapsedRealtime()-delay.started())+" ms");
  delay.clear();
  if(delayHandler!=null && delayTimer!=null)delayHandler.removeCallbacks(delayTimer);
  delayTimer=null;
 }
 private boolean deferClosingRelease(float angle,boolean fresh,boolean interactive,boolean direct){
  if(innerHeld || angle!=0 || !fresh || !interactive || !direct)return false;
  long now=SystemClock.elapsedRealtime();
  if(delay.active()){
   if(delay.hold(owned,now))return true;
   clearDelay("deadline reached during angle update");return false;
  }
  if(!delay.arm(owned,now))return false;
  handoffHandler();
  final Object expected=owned;
  event("CLOSE_DELAY ARM; duration="+ClosingReleaseDelay.DURATION_MS+" ms; deadline="+delay.deadline()+"; awaiting Android closure");
  status="Closing hold: awaiting Android release (1000 ms fallback)";
  delayTimer=()->{synchronized(CoverHandoff.this){
   if(!delay.active() || !delay.matches(expected) || owned!=expected)return;
   event("CLOSE_DELAY TIMER; elapsed="+(SystemClock.elapsedRealtime()-delay.started())+" ms; owned=true");
   releaseOwned();
   if(owned==null)timedCoverReleased=true;
  }};
  delayHandler.postDelayed(delayTimer,ClosingReleaseDelay.DURATION_MS);
  return true;
 }
 private volatile float observedAngle=Float.NaN;
 private final ArrayDeque<String> events=new ArrayDeque<>();
 private void event(String message){
  synchronized(events){events.addLast(SystemClock.elapsedRealtime()+": angle="+observedAngle+" "+message);while(events.size()>(liveV2?128:48))events.removeFirst();}
 }
 private String eventHistory(){synchronized(events){return String.join("\n",events);}}
 synchronized String trace(){if(liveV2)return "Live Screen V2 handoff ("+(earlyHandoff?(followNativePrimary?"direct concurrent transfer with outgoing animation":"protected early handoff, both panels"):"Duo timing")+", software events)\n"+eventHistory();return HandoffBaseline.REPORT+"\nClosing prewarm state request: "+(CLOSING_PREWARM_ENABLED?"enabled":"bypassed (alpha experiment)")+"\nCover-close continuity: Android release with 1000 ms fallback; active="+delay.active()+"; deadline="+delay.deadline()+"\nNormal handoff request events (explicit cancel vs Android callback):\n"+eventHistory();}
 String status="Normal display control";
 private void init()throws Exception{
  if(manager!=null)return;
  DeviceCompatibility.requireEligible(Build.MODEL, Build.VERSION.SDK_INT);
  Class<?> type=Class.forName("android.hardware.devicestate.DeviceStateManager");
  Object candidate=type.getConstructor().newInstance();
  for(Object state:(List<?>)type.getMethod("getSupportedDeviceStates").invoke(candidate)){
   if("CONCURRENT_INNER_DEFAULT".equals(state.getClass().getMethod("getName").invoke(state)))innerId=(int)state.getClass().getMethod("getIdentifier").invoke(state);
   if("CONCURRENT_OUTER_DEFAULT".equals(state.getClass().getMethod("getName").invoke(state)))coverId=(int)state.getClass().getMethod("getIdentifier").invoke(state);
  }
  if(coverId<0)throw new IllegalStateException("Cover state missing");
  requestType=Class.forName("android.hardware.devicestate.DeviceStateRequest");
  callbackType=Class.forName("android.hardware.devicestate.DeviceStateRequest$Callback");
  request=type.getMethod("requestState",requestType,Executor.class,callbackType);cancel=type.getMethod("cancelStateRequest");manager=candidate;
 }
 synchronized void update(float angle,long sampleTime,boolean fresh,boolean interactive,boolean direct,float openThreshold,long probeRequest,float handoffAngle){
  observedAngle=angle;this.handoffAngle=HandoffSettings.angle(handoffAngle);policy.handoff(this.handoffAngle);
  long now=SystemClock.elapsedRealtime();
  if(StaleHandoffGrace.hold(owned!=null,fresh,interactive,direct,angle,openThreshold,sampleTime,now) && !delay.active() && probeRequest==0){
   if(staleTimer==null){
    final Object expected=owned;final int epoch=++staleGeneration;
    event("STALE_HOLD START sampleAge="+(now-sampleTime)+" ms; deadline="+(sampleTime+StaleHandoffGrace.MAX_AGE_MS));
    handoffHandler();
    staleTimer=()->{synchronized(CoverHandoff.this){if(owned==expected && staleTimer!=null && epoch==staleGeneration){event("STALE_HOLD EXPIRED; releasing owned request");releaseOwned();}}};
    delayHandler.postDelayed(staleTimer,Math.max(1,sampleTime+StaleHandoffGrace.MAX_AGE_MS-now));
   }
   return; // Retain ownership only: no stale-angle transitions or new requests.
  }
  clearStale(fresh?"fresh sample":"hold no longer eligible");
  if(delay.active() && (!fresh || !interactive || !direct || !Float.isFinite(angle))){
   event("CLOSE_DELAY ABORT: fresh="+fresh+" interactive="+interactive+" direct="+direct);releaseOwned();return;
  }
  if(delay.active() && angle>0)clearDelay("reopening; normal handoff resumed");
  boolean prepare=prewarm.update(angle,fresh,interactive,CLOSING_PREWARM_ENABLED&&direct&&probeRequest==0,openThreshold,this.handoffAngle);
  int test=probe.update(SystemClock.elapsedRealtime(),probeRequest,angle,fresh,interactive&&direct,owned!=null&&!innerHeld);
  nativeProbe.update(test==ContinuityProbePolicy.HOLD,angle,interactive);
  if(test==ContinuityProbePolicy.HOLD)return;
  if(test==ContinuityProbePolicy.FINISH){event("RELEASE reason=continuity test finished");releaseOwned();return;}
  if(prepare && owned==null){prepareCover();return;}
  if(owned!=null){
   int next=DirectHandoffPolicy.next(innerHeld,angle,fresh,interactive,direct,openThreshold,this.handoffAngle);
   if(next==DirectHandoffPolicy.RELEASE){if(deferClosingRelease(angle,fresh,interactive,direct))return;event("RELEASE decision: fresh="+fresh+" interactive="+interactive+" direct="+direct+" open="+openThreshold);releaseOwned();return;}
   if(next==DirectHandoffPolicy.INNER){changeState(true);policy.reset();return;}
   if(next==DirectHandoffPolicy.COVER){changeState(false);policy.cover=owned!=null;return;}
   if(innerHeld)return;
  }
  if(!fresh||!interactive){if(owned!=null)event("RELEASE reason=stale or not interactive");releaseOwned();return;}
  int action=policy.update(angle,fresh,interactive);
  if(action<0){event("RELEASE reason=cover policy endpoint");releaseOwned();return;}if(action!=1)return;
  changeState(false);
 }
 private Runnable staleTimer;private int staleGeneration;
 private void clearStale(String reason){
  staleGeneration++;
  if(staleTimer!=null){event("STALE_HOLD END "+reason);delayHandler.removeCallbacks(staleTimer);staleTimer=null;}
 }
 private void changeState(boolean toInner){changeState(toInner,0,"");}
 private void changeState(boolean toInner,long protectedLeg){changeState(toInner,protectedLeg,"");}
 private void changeState(boolean toInner,long protectedLeg,String samePrimary){
  clearPrewarm();
  long identity=Binder.clearCallingIdentity();Object previous=owned;boolean previousInner=innerHeld;long decisionAt=SystemClock.elapsedRealtime();
  try{
   init();
   if(toInner && innerId<0)throw new IllegalStateException("Inner concurrent state missing");
   // Recheck the current override before acquiring or replacing a Live V2 posture.
   boolean movingRequest=liveV2&&(preparingAt!=0||earlyHandoff&&nativeSession!=0);
   if(owned==null||movingRequest){
    IBinder binder=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"device_state");
    Object service=Class.forName("android.hardware.devicestate.IDeviceStateManager$Stub").getMethod("asInterface",IBinder.class).invoke(null,binder);
    Object info=Class.forName("android.hardware.devicestate.IDeviceStateManager").getMethod("getDeviceStateInfo").invoke(service);
    Object current=info.getClass().getField("currentState").get(info),base=info.getClass().getField("baseState").get(info);
    int activeState=(int)current.getClass().getMethod("getIdentifier").invoke(current);
    int nativeState=(int)base.getClass().getMethod("getIdentifier").invoke(base);
    int stagedState=owned==null?-1:(innerHeld?innerId:coverId);
    boolean transferring=followsNativePrimary()&&!samePrimary.isEmpty()&&owned!=null&&toInner!=innerHeld;
    // Samsung can keep an OPENED physical base until the lid is completely shut.
    // Opening follows that base. Closing uses the saved return angle on the lit pair.
    if(followsNativePrimary()&&!samePrimary.isEmpty()){
     int baseSlot=ClosureDeviceState.primarySlot(base,nativeState);
     if(baseSlot<0||(!transferring||toInner)&&baseSlot!=(toInner?1:0)){
      recheckEarlyAt=decisionAt+32;return;
     }
    }
    // On a fast crossing, the base can change before our first concurrent
    // request appears in system readback. Keep that request and recheck it once
    // the mapping catches up. Never replace an unrelated active override.
    if(earlyHandoff&&nativeSession!=0&&owned!=null&&toInner!=innerHeld&&nativeState!=0&&
        activeState==nativeState&&decisionAt-lastEarlyRequest<LiveV2SourcePolicy.CAPTURE_WINDOW_MS){
     recheckEarlyAt=decisionAt+32;return;
    }
    if(movingRequest&&(nativeState==0||(owned!=null&&toInner!=innerHeld&&activeState!=stagedState)))
     throw new IllegalStateException("Protected source posture changed");
    if(activeState!=nativeState&&(owned==null||activeState!=stagedState))throw new IllegalStateException("Another display override is active");
    if(transferring&&!livePower.readyForConcurrentTransfer(legStartedAt,innerHeld,stagedState)){
     recheckEarlyAt=decisionAt+32;return;
    }
   }
   if(!samePrimary.isEmpty()&&!livePower.primaryOn(samePrimary)){
    if(followsNativePrimary()){recheckEarlyAt=decisionAt+32;return;}
    throw new IllegalStateException("Starting primary changed");
   }
   if(protectedLeg>0&&!livePower.authorizeEarlyExchange(protectedLeg,toInner,toInner?innerId:coverId)){
    // The sleeping peer can wake independently between the reader poll and this final check.
    // With no posture owned, the same leg can still take the powered-pair route.
    if(previous==null&&livePower.preparingEarly(protectedLeg)){recheckEarlyAt=decisionAt+32;return;}
    throw new IllegalStateException("Source brightness, frame or panel mapping changed before exchange");
   }
   event("REQUEST "+(toInner?"inner":"cover")+" id="+(toInner?innerId:coverId)+" replacingOwned="+(owned!=null));
   Object builder=requestType.getMethod("newBuilder",int.class).invoke(null,toInner?innerId:coverId);
   Object next=builder.getClass().getMethod("build").invoke(builder);
   Object callback=Proxy.newProxyInstance(callbackType.getClassLoader(),new Class<?>[]{callbackType},(proxy,m,args)->{
    if(m.getName().equals("hashCode"))return System.identityHashCode(proxy);
    if(m.getName().equals("equals"))return proxy==args[0];
    if(m.getName().equals("toString"))return "DuoCoverHandoff";
    if(m.getName().equals("onRequestActivated")){synchronized(this){event("REQUEST ACTIVE callback; request="+(toInner?"inner":"cover")+"; since decision="+(SystemClock.elapsedRealtime()-decisionAt)+" ms; not panel ON proof");}}
    if(m.getName().equals("onRequestCanceled")){synchronized(this){event("ANDROID CANCEL callback; current owned request="+(owned==next)+" request="+(toInner?"inner":"cover"));if(owned==next){androidCanceledLiveV2();clearCancelRetry();clearStale("Android canceled owned request");clearPrewarm();clearDelay("Android canceled owned request");owned=null;innerHeld=false;status="Concurrent handoff request canceled by system";}}}return null;
   });
   owned=next;innerHeld=toInner;long submittedAt=SystemClock.elapsedRealtime();request.invoke(manager,next,(Executor)Runnable::run,callback);
   if(owned==next){
    clearCancelRetry();
    if(earlyHandoff){lastEarlyRequest=submittedAt;recheckEarlyAt=0;}
   }
   event("REQUEST returned; preparation="+(submittedAt-decisionAt)+" ms; binder="+(SystemClock.elapsedRealtime()-submittedAt)+" ms; physical remap measured separately");
   status=toInner?"Direct concurrent handoff: inner primary; holding until fully open":"Cover held below handoff; switch at "+Math.round(handoffAngle)+"° or closed";
  }catch(Exception e){owned=previous;innerHeld=previousInner;releaseOwned();Throwable root=e;while(root.getCause()!=null)root=root.getCause();status="Handoff unavailable: "+root.getClass().getSimpleName()+": "+root.getMessage();}
  finally{Binder.restoreCallingIdentity(identity);}
 }
 synchronized boolean innerActive(){return owned!=null && innerHeld;}
 private long pauseToken;
 synchronized void holdPanel(int source,long token){
  clearPrewarm();clearDelay("hinge stationary");clearStale("fresh stationary hinge");
  boolean first=token!=pauseToken;pauseToken=token;
  if(first&&(owned==null||innerHeld!=(source==1)))changeState(source==1);
  if(owned!=null)status="Hinge pause: usable "+(innerHeld?"inner":"cover")+" screen; resume on movement";
 }
 synchronized boolean active(){return owned!=null && !innerHeld;}
 synchronized void release(){waitingForNativePrimary=false;unanchoredAngle=Float.NaN;recheckEarlyAt=0;nativeSession=0;nativeOriginSlot=-1;lastNativePrimary="";nativeHoldToken=0;outgoingAt=0;v2LastInput=0;preparingAt=0;returnStarted=0;outgoingPhysical="";parkedAngle=Float.NaN;if(liveV2)livePower.stop("route released");prewarm.reset();probe.abort();nativeProbe.update(false,0,false);releaseOwned();scheduleLiveDeadline();}
 private void clearCancelRetry(){
  if(cancelRetry!=null){delayHandler.removeCallbacks(cancelRetry);cancelRetry=null;}
 }
 private void releaseOwned(){
  clearEndpointSourceRelease();
  boolean retryLiveRelease=liveV2||cancelRetry!=null;
  clearCancelRetry();
  clearStale("explicit release");
  clearPrewarm();
  clearDelay("explicit release");policy.reset();if(owned==null)return;long identity=Binder.clearCallingIdentity();
  try{
   event("EXPLICIT cancelStateRequest; held="+(innerHeld?"inner":"cover"));cancel.invoke(manager);
   event("EXPLICIT cancelStateRequest returned");owned=null;innerHeld=false;status="Normal display control restored";
  }catch(Exception e){
   status="Display release pending";
   if(retryLiveRelease&&owned!=null){
    Object expected=owned;
    cancelRetry=()->{synchronized(CoverHandoff.this){if(owned==expected)releaseOwned();}};
    handoffHandler().postDelayed(cancelRetry,1000);
   }
  }finally{Binder.restoreCallingIdentity(identity);}
 }
}
