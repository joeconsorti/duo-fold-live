package org.duofold.live.experimental.b8;

import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiPredicate;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.duofold.live.LiveV2WindowReadiness;
import org.duofold.live.LiveV2SourcePolicy;

/** The hinge reader publishes movement intent. A serial worker owns panel power and handoff preparation. */
public final class LiveScreenV2Power {
 private static final long COVER_TAIL_MS=400, INNER_TAIL_MS=850, NATIVE_STABLE_MS=100, RENEW_MS=3000, RELEASE_RETRY_MS=200;
 // The alpha.36 cover took 469 ms to reach native size. Both directions also need the drawn-window check.
 private static final long EARLY_RETURN_MS=1000;
 private static final long SOURCE_POLL_MS=24, DUO_RENEW_MS=500;
 public static final int NATIVE_POSTURE=-2;
 public enum StartupDecision { WAIT, PREWARM, DIRECT, SWITCH, WAKE_AS_PRIMARY, NATIVE }
 private static final class Movement {
  final long started;
  final String source;
  final int heldState;
  final boolean independentFrame;
  boolean earlyHandoff,animatedSource,preferDestinationWake,reportedPairOff,endpointImageAttempted,sourceHeldOn;
  volatile boolean finalApproach,rebindOnMapping;
  long stroke;
  volatile long exchangeAt,destinationCapture,endpointPrime;
  long endpointShieldAt;
  volatile LiveB8Bridge shield;
  File directory;
  volatile boolean preparing;
  volatile StartupDecision sourceReady=StartupDecision.WAIT;
  volatile int sourceState=-1;
  volatile PanelPair pair;
  volatile long leaseUntil;
  volatile LiveB8Brightness sourceBrightness;
  volatile boolean frameReady;
  volatile long primedAt;
  volatile boolean primaryInner,nearHandoff,outgoingInner,nativeInner,fullEndpoint,armed;
  volatile long ended;
  volatile int parkedState=-1;
  volatile boolean released;
  Movement(long started,boolean primaryInner,String source,int heldState,boolean independentFrame){
   this.independentFrame=independentFrame;
   this.started=started;this.primaryInner=primaryInner;this.source=source;this.heldState=heldState;
   preparing=!source.isEmpty();
  }
  long tailMs(){return earlyHandoff?EARLY_RETURN_MS:(nativeInner?INNER_TAIL_MS:COVER_TAIL_MS);}
  long brightnessTailMs(){return earlyHandoff?EARLY_RETURN_MS:COVER_TAIL_MS;}
 }
 private static final class PanelPair {
  final LiveB8Power power;
  final String cover,inner,coverSize,innerSize;
  PanelPair(LiveB8Power power,String cover,String inner,String coverSize,String innerSize){
   this.power=power;this.cover=cover;this.inner=inner;this.coverSize=coverSize;this.innerSize=innerSize;
  }
  private Object peerInfo(boolean primaryInner,boolean exactSize)throws Exception{
   Object first=power.info(0),second=power.info(1);
   if(!on(first)||second==null||!(primaryInner?inner:cover).equals(LiveB8Power.physical(first))||
      !(primaryInner?cover:inner).equals(LiveB8Power.physical(second))||
      innerShape(first)!=primaryInner||innerShape(second)==primaryInner)return null;
   if(exactSize&&(!(primaryInner?innerSize:coverSize).equals(panelSize(first))||
       !(primaryInner?coverSize:innerSize).equals(panelSize(second))))return null;
   return second;
  }
  int peerState(boolean primaryInner,boolean exactSize)throws Exception{
   Object peer=peerInfo(primaryInner,exactSize);
   if(peer==null)return -1;
   int state=LiveB8Power.number(peer,"state");
   return state==LiveB8Power.number(peer,"committedState")?state:-1;
  }
  // Logical power leases follow the physical IDs. A late app or display
  // resize must not keep the departing panel waiting for its ON request.
  boolean destinationPowerMapped(boolean primaryInner)throws Exception{
   Object primary=power.info(0),peer=power.info(1);
   return switchingPower(primary)&&switchingPower(peer)&&
       (primaryInner?inner:cover).equals(LiveB8Power.physical(primary))&&
       (primaryInner?cover:inner).equals(LiveB8Power.physical(peer));
  }
  private static boolean switchingPower(Object info)throws Exception{
   if(info==null)return false;
   int state=LiveB8Power.number(info,"state"),committed=LiveB8Power.number(info,"committedState");
   return (state==1||state==2)&&(committed==1||committed==2);
  }
  boolean sourceCanPrewarm(boolean primaryInner)throws Exception{
   Object peer=peerInfo(primaryInner,false);
   if(peer==null)return false;
   int state=LiveB8Power.number(peer,"state"),committed=LiveB8Power.number(peer,"committedState");
   // ON can reach DisplayInfo before its commit while our first tokens are being acquired.
   // A same-primary posture can wait through that interval. Exchanging D0 still requires both committed ON.
   return (state==1||state==2)&&(committed==1||committed==2);
  }
  boolean bothOff()throws Exception{
   Object a=power.info(0),b=power.info(1);
   if(a==null||b==null||LiveB8Power.number(a,"state")!=1||LiveB8Power.number(b,"state")!=1)return false;
   String first=LiveB8Power.physical(a),second=LiveB8Power.physical(b);
   return (first.equals(cover)&&second.equals(inner))||(first.equals(inner)&&second.equals(cover));
  }
  boolean onSource(boolean primaryInner,int expectedState)throws Exception{
   return peerState(primaryInner,false)==2&&power.sourcePosture(expectedState,false);
  }
 }
 private static final class NativeReturn {
  final String mapping;final long since;
  long lastSample,nextCheck;
  boolean pending,drawn;
  NativeReturn(String mapping,long now){this.mapping=mapping;since=lastSample=now;}
 }
 private final Consumer<String> log;
 private final BiPredicate<String,String> matchesNativePair;
 private final AtomicBoolean queued=new AtomicBoolean();
 private Handler worker;
 public boolean primaryOn(String expected){return LiveB8Power.primaryOn(expected);}
 private volatile Movement wanted;
 private volatile NativeReturn nativeReturn;
 // Only the worker touches these resources. A new leg must clear the old tokens first.
 private Movement owner;
 private LiveB8Power power;
 private LiveB8Brightness brightness;
 private String cover="",inner="",confirmed="";
 private String coverSize="",innerSize="";
 private boolean powered,holdAttempted,holding,tailStarted,releaseFailed,unavailable;
 private long renewAt,clearDeadline;
 private final Runnable timer=this::reconcile;
 private final Runnable wake=()->{queued.set(false);reconcile();};

 public LiveScreenV2Power(Consumer<String> log,BiPredicate<String,String> matchesNativePair){this.log=log;this.matchesNativePair=matchesNativePair;}
 public void enable(){
  if(worker!=null)return;
  HandlerThread thread=new HandlerThread("Duo-live-v2-power");
  thread.start();worker=new Handler(thread.getLooper());
 }
 private void signal(){if(queued.compareAndSet(false,true))worker.post(wake);}
 public long session(){Movement m=wanted;return m==null||m.ended!=0||m.preparing?0:m.started;}
 public void prepare(long inputAt,boolean originInner,String source,int heldState,boolean independentFrame){
  wanted=new Movement(inputAt,originInner,source,heldState,independentFrame);signal();
 }
 // A reversal has a new leg ticket but may reuse this stroke's two live ON tokens.
 public void prepareEarly(long stroke,long leg,boolean originInner,String physical,int heldState,boolean animatedSource,boolean preferDestinationWake){
  Movement m=new Movement(leg,originInner,physical,heldState,false);
  m.preferDestinationWake=preferDestinationWake&&animatedSource&&heldState<0;
  m.earlyHandoff=true;m.stroke=stroke;m.animatedSource=animatedSource;m.frameReady=!animatedSource;wanted=m;signal();
 }
 public boolean preparingEarly(long leg){
  Movement m=wanted;return m!=null&&m.started==leg&&m.ended==0&&m.preparing&&m.earlyHandoff;
 }
 public long exchangeAt(long leg){
  Movement m=wanted;return m!=null&&m.started==leg&&m.ended==0?m.exchangeAt:0;
 }
 public boolean authorizeEarlyExchange(long leg,boolean targetInner,int state){
  Movement m=wanted;
  if(m==null||m.started!=leg||!m.earlyHandoff||targetInner==m.primaryInner)return false;
  LiveB8Bridge shield=m.shield;
  if(!m.animatedSource&&(shield==null||!shield.readyForExchange()))return false;
  if(!LiveB8Power.interactiveUnlocked())return false;
  StartupDecision decision=startupDecision(leg,m.frameReady,false);
  if(decision!=StartupDecision.SWITCH&&decision!=StartupDecision.WAKE_AS_PRIMARY)return false;
  m.exchangeAt=SystemClock.elapsedRealtime();m.primaryInner=targetInner;m.sourceState=state;m.preparing=false;
  log.accept("PROTECTED_EXCHANGE session="+m.stroke+" leg="+leg+" outgoing="+m.source+
      (decision==StartupDecision.WAKE_AS_PRIMARY?" route=wake_as_primary peer=committed_OFF":" route=prewarmed two ON leases, accepted physical brightness")+
      " coverage="+(m.animatedSource?"animated source":"committed fade shield"));
  signal();return true;
 }
 public void destinationDrawn(long leg,long stamp){
  Movement m=wanted;
  if(m!=null&&m.started==leg&&m.exchangeAt>0&&stamp>=m.exchangeAt&&stamp<=SystemClock.elapsedRealtime()
      &&m.destinationCapture==0&&moving(m)){m.destinationCapture=stamp;signal();}
 }
 public StartupDecision startupDecision(long inputAt,boolean frameReady,boolean staged){
  Movement m=wanted;
  if(m==null||m.started!=inputAt||!m.preparing)return StartupDecision.NATIVE;
  if(m.frameReady!=frameReady){m.frameReady=frameReady;signal();}
  StartupDecision decision=m.sourceReady;
  if(decision==StartupDecision.WAKE_AS_PRIMARY){
   if(!frameReady)return StartupDecision.WAIT;
   try{
    if(!sourceTime(m)||!m.pair.power.sourcePosture(-1,true))return StartupDecision.NATIVE;
    if(m.pair.peerState(m.primaryInner,true)!=1)return retrySource(m);
    return decision;
   }catch(Exception unavailable){return StartupDecision.NATIVE;}
  }
  if(m.earlyHandoff&&decision==StartupDecision.PREWARM){
   try{return sourceTime(m)&&m.pair.power.sourcePosture(m.heldState,true)&&
       m.pair.sourceCanPrewarm(m.primaryInner)&&SystemClock.elapsedRealtime()<m.leaseUntil?decision:StartupDecision.NATIVE;}
   catch(Exception lost){return StartupDecision.NATIVE;}
  }
  if(decision==StartupDecision.DIRECT||(decision==StartupDecision.PREWARM&&m.heldState<0&&m.independentFrame)){
   if(decision==StartupDecision.DIRECT&&!staged)return StartupDecision.WAIT;
   try{
    if(!sourceTime(m)||!m.pair.power.sourcePosture(-1,true))return StartupDecision.NATIVE;
    int expectedPeer=decision==StartupDecision.DIRECT?1:2;
    return m.pair.peerState(m.primaryInner,false)==expectedPeer?decision:retrySource(m);
   }catch(Exception unavailable){return StartupDecision.NATIVE;}
  }
  if(decision!=StartupDecision.SWITCH)return decision;
  if(!frameReady)return StartupDecision.WAIT;
  // The frame and the two initial brightness writes can finish on different threads.
  // Read the actual source pair again immediately before the posture request.
  try{
   LiveB8Brightness hold=m.sourceBrightness;
   if(!sourceTime(m)||hold==null||!hold.holdingPair(m.source))
    return StartupDecision.NATIVE;
   return sourcePairOn(m)?StartupDecision.SWITCH:StartupDecision.WAIT;
  }catch(Exception unavailable){return StartupDecision.NATIVE;}
 }
 private StartupDecision retrySource(Movement m){
  m.sourceReady=StartupDecision.WAIT;
  signal();
  return StartupDecision.WAIT;
 }
 public boolean readyAtSavedAngle(boolean primaryInner,int sourceState){
  Movement m=wanted;
  if(m==null||m.preparing||!moving(m)||!m.source.isEmpty())return false;
  PanelPair pair=m.pair;
  try{return pair!=null&&SystemClock.elapsedRealtime()<m.leaseUntil&&pair.onSource(primaryInner,sourceState)&&moving(m);}
  catch(Exception unavailable){return false;}
 }
 // Recheck the current leg, both panel IDs, their recorded native sizes, the
 // committed power states and our own active posture immediately before replacement.
 public boolean readyForConcurrentTransfer(long leg,boolean sourceInner,int sourceState){
  Movement m=wanted;
  if(m==null||m.started!=leg||!m.earlyHandoff||m.preparing||m.primaryInner!=sourceInner||
      m.sourceState!=sourceState||m.pair==null||!moving(m)||SystemClock.elapsedRealtime()>=m.leaseUntil)return false;
  try{
   return m.pair.peerState(sourceInner,true)==2&&m.pair.power.sourcePosture(sourceState,false)&&
       LiveB8Power.interactiveUnlocked()&&moving(m);
  }catch(Exception unavailable){return false;}
 }
 public void sourceConcurrent(long inputAt,int state){
  Movement m=wanted;
  if(m==null||m.started!=inputAt||!m.preparing||m.sourceState>=0)return;
  m.sourceState=state;m.sourceReady=StartupDecision.WAIT;signal();
 }
 public void cancelPreparation(long inputAt,String reason){
  Movement m=wanted;
  if(m!=null&&m.started==inputAt&&m.preparing)stop(reason);
 }
 public void start(long inputAt,boolean primaryInner){
  Movement m=wanted;
  if(m!=null&&m.started==inputAt&&m.preparing){
   m.primaryInner=primaryInner;m.preparing=false;
  }else wanted=new Movement(inputAt,primaryInner,"",-1,false);
  signal();
 }
 // The early handoff uses a concurrent posture and two bounded ON leases.
 // The saved-angle comparison also samples brightness for its explicit primary exchange.
 public void keepBothOn(long stroke,long inputAt,boolean primaryInner,int concurrentState,boolean animatedSource){
  Movement m=wanted;
  if(m==null||m.started!=inputAt||m.ended!=0||m.preparing){
   m=new Movement(inputAt,primaryInner,"",-1,false);
   m.earlyHandoff=true;m.stroke=stroke;m.sourceState=concurrentState;m.animatedSource=animatedSource;
   m.exchangeAt=SystemClock.elapsedRealtime();wanted=m;signal();
  }else if(m.primaryInner!=primaryInner||m.sourceState!=concurrentState){
   m.primaryInner=primaryInner;m.sourceState=concurrentState;signal();
  }
 }
 // The two tokens address logical displays. The controller has just replaced
 // its posture: renew the tokens once the physical panels exchange those IDs.
 public void concurrentTransferred(long leg,boolean targetInner,int targetState){
  Movement m=wanted;
  if(m==null||m.started!=leg||!moving(m)||!m.earlyHandoff)return;
  m.exchangeAt=SystemClock.elapsedRealtime();m.primaryInner=targetInner;m.sourceState=targetState;
  m.rebindOnMapping=true;signal();
 }
 public void update(boolean primaryInner,boolean nearHandoff,boolean outgoingInner){
  update(primaryInner,nearHandoff,outgoingInner,false);
 }
 public void update(boolean primaryInner,boolean nearHandoff,boolean outgoingInner,boolean finalApproach){
  Movement m=wanted;
  if(m==null||m.ended!=0||(m.primaryInner==primaryInner&&m.nearHandoff==nearHandoff&&m.outgoingInner==outgoingInner&&m.finalApproach==finalApproach))return;
  m.primaryInner=primaryInner;m.outgoingInner=outgoingInner;m.nearHandoff=nearHandoff;m.finalApproach=finalApproach;signal();
 }
 public void endpoint(boolean nativeInner,boolean fullEndpoint,int parkedState){
  Movement m=wanted;
  if(m==null||m.ended!=0)return;
  m.nativeInner=nativeInner;m.fullEndpoint=fullEndpoint;m.parkedState=parkedState;m.ended=SystemClock.elapsedRealtime();signal();
 }
 // If a parked fold reaches its physical endpoint while verification is still
 // in flight, the next observation must see the native posture.
 public void reachedEndpoint(boolean inner){
  Movement m=wanted;
  if(m!=null&&m.ended!=0&&!m.released&&!m.fullEndpoint){
   if(m.nativeInner!=inner){stop("return destination changed");return;}
   m.fullEndpoint=true;signal();
  }
 }
 public long presentationSession(){
  Movement m=wanted;
  if(m==null||m.released)return 0;
  return m.ended==0||SystemClock.elapsedRealtime()<m.ended+m.tailMs()?m.started:0;
 }
 // Positive for the inner panel, negative for the cover. Bind a final preview
 // to the exact ended leg, including two reversals in the same motion session.
 public long endpointPreviewLeg(){
  Movement m=wanted;
  if(m==null||!m.earlyHandoff||!m.fullEndpoint||m.ended==0||m.released||
     SystemClock.elapsedRealtime()>=m.ended+m.tailMs())return 0;
  return m.nativeInner?m.started:-m.started;
 }
 public long returnDeadline(){
  Movement m=wanted;
  return m!=null&&!m.released&&m.ended!=0?m.ended+m.tailMs():0;
 }
 public void stop(String reason){
  Movement m=wanted;
  if(m==null)return;
  wanted=null;
  LiveB8Brightness startup=m.sourceBrightness;
  if(startup!=null)startup.revokeRefresh();
  signal();
  log.accept("RELEASE "+reason+" session="+m.started);
 }
 private boolean moving(Movement m){return wanted==m&&m.ended==0;}
 private void later(long ms){worker.postDelayed(timer,Math.max(1,ms));}
 private boolean requestOn(Movement m,BooleanSupplier eligible,String phase)throws Exception{
  return requestOn(m,eligible,phase,m.sourceReady==StartupDecision.WAKE_AS_PRIMARY?1:0);
 }
 private boolean requestOn(Movement m,BooleanSupplier eligible,String phase,int first)throws Exception{
  long started=SystemClock.elapsedRealtime();
  try{if(!power.onWhile(eligible,first))return false;}
  finally{clearDeadline=SystemClock.elapsedRealtime()+LiveB8Power.ON_LEASE_MS;}
  m.leaseUntil=started+LiveB8Power.ON_LEASE_MS;
  renewAt=SystemClock.elapsedRealtime()+(m.source.isEmpty()?RENEW_MS:DUO_RENEW_MS);
  if(!powered)log.accept("BOTH_ON_REQUEST session="+m.started+" phase="+phase+
      " movementToRequestMs="+(SystemClock.elapsedRealtime()-m.started));
  powered=true;return true;
 }
 private boolean sourceTime(Movement m){
  return moving(m)&&m.preparing&&SystemClock.elapsedRealtime()<m.started+LiveV2SourcePolicy.POWER_PREPARATION_MS;
 }
 private boolean sourcePairOn(Movement m)throws Exception{
  PanelPair pair=m.pair;
  return pair!=null&&m.sourceState>=0&&sourceTime(m)&&SystemClock.elapsedRealtime()<m.leaseUntil
    &&pair.onSource(m.primaryInner,m.sourceState)&&sourceTime(m);
 }
 private boolean refreshOnSource(Movement m){
  try{return sourcePairOn(m);}catch(Exception unavailable){return false;}
 }
 private void prepareSource(Movement m){
  if(!sourceTime(m)||m.sourceReady!=StartupDecision.WAIT)return;
  try{
   if(power==null)power=new LiveB8Power();
   if(m.sourceState<0){
    if(!power.sourcePosture(m.heldState,true))throw new IllegalStateException("Source posture unavailable");
    if(!mappedPair(m.primaryInner,m.source)){
     if(SystemClock.elapsedRealtime()<m.started+LiveV2SourcePolicy.CAPTURE_WINDOW_MS){later(SOURCE_POLL_MS);return;}
     throw new IllegalStateException("Source mapping unavailable");
    }
    m.pair=new PanelPair(power,cover,inner,coverSize,innerSize);
    if(m.preferDestinationWake&&!powered){
     // Waking a sleeping destination on D1 makes Android fade it a second time
     // when it becomes D0. Keep its native wake for the destination posture.
     int peer=m.pair.peerState(m.primaryInner,true);
     if(peer==1){
      if(!sourceTime(m)||!LiveB8Power.interactiveUnlocked())return;
      if(!m.sourceHeldOn){
       // Hold only the already-lit outgoing panel before initiating the remap.
       // Using both tokens here would also wake the sleeping destination as D1.
       clearDeadline=SystemClock.elapsedRealtime()+LiveB8Power.ON_LEASE_MS;
       power.holdOn(0);m.sourceHeldOn=true;
       log.accept("DEPARTING_ON_HELD leg="+m.started+" physical="+m.source);
      }
      m.sourceReady=StartupDecision.WAKE_AS_PRIMARY;return;
     }
     if(peer!=2){later(SOURCE_POLL_MS);return;}
    }
    if(m.earlyHandoff){
     if(!m.pair.sourceCanPrewarm(m.primaryInner)){later(SOURCE_POLL_MS);return;}
     if(!requestOn(m,()->{
      try{return sourceTime(m)&&power.sourcePosture(m.heldState,true)&&m.pair.sourceCanPrewarm(m.primaryInner);}
      catch(Exception lost){return false;}
     },"before_source_posture")){
      m.sourceReady=StartupDecision.NATIVE;releasePower();return;
     }
    }
    if(m.heldState<0&&m.independentFrame){
     int peer=m.pair.peerState(m.primaryInner,false);
     if(peer==1){m.sourceReady=StartupDecision.DIRECT;return;}
     // Do not interpret transitioning, dozing, or incomplete peer power as a lit pair.
     if(peer!=2){later(SOURCE_POLL_MS);return;}
    }
    m.sourceReady=StartupDecision.PREWARM;
    return;
   }
   if(!power.sourcePosture(m.sourceState,true))throw new IllegalStateException("Source posture lost");
   if(!mappedPair(m.primaryInner,m.source)){later(SOURCE_POLL_MS);return;}
   long now=SystemClock.elapsedRealtime();
   if(!powered||now>=renewAt){
    if(!requestOn(m,()->sourceTime(m),"source_concurrent"))return;
   }
   if(brightness==null){
    File dir=LiveB8Controller.createSessionDirectory(new File("/data/local/tmp"),"duo-live-v2-"+android.os.Process.myUid()+"-");
    if(!sourceTime(m))return;
    long coverId=Long.parseLong(cover.substring(6)),innerId=Long.parseLong(inner.substring(6));
    m.directory=dir;brightness=new LiveB8Brightness(dir);m.sourceBrightness=brightness;
    brightness.allowPhysicalWrites(id->{
     if(wanted!=m||(id!=coverId&&id!=innerId))return false;
     if(m.ended!=0)return m.armed&&SystemClock.elapsedRealtime()<m.ended+m.brightnessTailMs()&&id==(m.nativeInner?innerId:coverId);
     return m.primedAt==0?sourceTime(m):SystemClock.elapsedRealtime()<Math.max(m.primedAt,m.endpointPrime)+LiveB8Brightness.HANDOFF_HOLD_MS;
    });
    brightness.prepareLiveStartup(()->refreshOnSource(m));
   }
   if(sourcePairOn(m)){
    brightness.allowRefresh();
    if(m.frameReady&&m.primedAt==0&&!brightness.preparing()){
     brightness.requirePrepared();
     if(!sourceTime(m))return;
     // The animated window already has a secure, panel-local backdrop. A second
     // root-level screenshot here would mask every subsequent hinge frame.
     if(m.earlyHandoff&&!m.animatedSource){
      if(m.shield==null){
       m.shield=new LiveB8Bridge(m.directory);
       m.shield.arm(m.source,()->refreshOnSource(m),()->coverAllowed(m));
       log.accept("FADE_SHIELD_SUBMITTED leg="+m.started+" source="+m.source+" on its own physical panel");
      }
      if(!m.shield.ready()){later(SOURCE_POLL_MS);return;}
     }
     brightness.beginLiveSwitch(m.source);
     if(!sourcePairOn(m))throw new IllegalStateException("Source changed during brightness hold");
     m.primedAt=SystemClock.elapsedRealtime();holding=m.armed=true;
     m.sourceReady=StartupDecision.SWITCH;
     log.accept("SOURCE_PAIR_PROTECTED session="+m.started+" outgoing="+m.source+" peer="+(m.primaryInner?cover:inner)+
         " both ON/committed; physical brightness accepted");
     return; // The reader makes the final check. Source checks stop before the posture request changes D0.
    }
   }
   later(SOURCE_POLL_MS);
  }catch(Exception failure){
   m.sourceReady=StartupDecision.NATIVE;
   // Endpoint or reversal may have arrived during capture or a physical write.
   // The new owner decides when the already acquired ON leases can be released.
   if(moving(m))fail(failure);else signal();
  }
 }

 private boolean exchangedPair(Movement m,boolean targetInner,int targetState){
  if(!moving(m)||!m.rebindOnMapping||m.primaryInner!=targetInner||m.sourceState!=targetState||m.pair==null)return false;
  try{
   return power.sourcePosture(targetState,false)&&m.pair.destinationPowerMapped(targetInner)&&
       LiveB8Power.interactiveUnlocked()&&moving(m);
  }catch(Exception unavailable){return false;}
 }
 private boolean canHoldPower(Movement m){
  if(!moving(m))return false;
  if(m.earlyHandoff){
   try{
    if(!power.sourcePosture(m.sourceState,false))return false;
    if(m.sourceReady==StartupDecision.WAKE_AS_PRIMARY){
     // The physical IDs can swap while both displays still report OFF.
     // Request ON there; the separate confirmation still requires two lit panels.
     return m.pair.destinationPowerMapped(m.primaryInner)&&LiveB8Power.interactiveUnlocked();
    }
    Object primary=power.info(0);
    return on(primary)&&mappedPair(innerShape(primary),LiveB8Power.physical(primary));
   }catch(Exception unavailable){return false;}
  }
  if(m.source.isEmpty())return true;
  String destination=m.primaryInner?inner:cover;
  try{return !destination.isEmpty()&&mappedPair(m.primaryInner,destination);}
  catch(Exception unavailable){return false;}
 }

 private void followExchangeCover(Movement m)throws Exception{
  long sinceExchange=SystemClock.elapsedRealtime()-m.exchangeAt;
  if(!m.source.isEmpty()&&m.exchangeAt>0&&sinceExchange<650&&!m.reportedPairOff&&m.pair!=null&&m.pair.bothOff()&&
      power.sourcePosture(m.sourceState,true)&&LiveB8Power.interactiveUnlocked()){
   m.reportedPairOff=true;
   log.accept("PROTECTED_EXCHANGE_BOTH_OFF leg="+m.started+"; sampled during this exchange");
  }
  if(m.animatedSource){
   if(!m.source.isEmpty()&&m.exchangeAt>0&&m.destinationCapture==0&&sinceExchange<650)later(sinceExchange<160?12:SOURCE_POLL_MS);
   return;
  }
  if(m.shield!=null&&m.endpointShieldAt!=0){
   if(SystemClock.elapsedRealtime()-m.endpointShieldAt>=1200)closeShield(m,"endpoint approach cover expired");
   else{m.shield.followPhysicalStacks();later(SOURCE_POLL_MS);}
  }else if(m.shield!=null&&m.exchangeAt>0){
   if(SystemClock.elapsedRealtime()-m.exchangeAt>=650)closeShield(m,"destination frame deadline");
   else{
    m.shield.followPhysicalStacks();
    if(m.destinationCapture>0&&mappedPair(m.primaryInner,""))closeShield(m,"destination glass committed");
    else later(SystemClock.elapsedRealtime()-m.exchangeAt<160?12:SOURCE_POLL_MS);
   }
  }
 }
 private void prepareEndpointCoverage(Movement m)throws Exception{
  if(m.earlyHandoff&&m.nearHandoff&&m.endpointPrime==0&&m.pair!=null&&
      SystemClock.elapsedRealtime()-m.primedAt>=LiveB8Brightness.HANDOFF_HOLD_MS&&mappedPair(m.primaryInner,"")&&
      power.sourcePosture(m.sourceState,false)&&LiveB8Power.interactiveUnlocked()){
   // A long fold can outlast the startup writer. Re-read the actual brightness
   // at the endpoint approach instead of replaying a stale user setting.
   closeBrightness();
   if(m.directory==null)m.directory=LiveB8Controller.createSessionDirectory(new File("/data/local/tmp"),"duo-live-v2-"+android.os.Process.myUid()+"-");
   brightness=new LiveB8Brightness(m.directory);m.sourceBrightness=brightness;m.endpointPrime=SystemClock.elapsedRealtime();
   final long until=m.endpointPrime+LiveB8Brightness.HANDOFF_HOLD_MS;
   brightness.allowPhysicalWrites(id->wanted==m&&
       (m.ended==0?SystemClock.elapsedRealtime()<until:
          m.armed&&("local:"+id).equals(m.nativeInner?inner:cover)&&SystemClock.elapsedRealtime()<m.ended+m.brightnessTailMs()));
   brightness.prepareLiveStartup(()->endpointApproach(m));
   brightness.allowRefresh();m.armed=false;
  }
  if(m.endpointPrime>0&&!holdAttempted&&m.sourceBrightness!=null){
   if(brightness.preparing())later(SOURCE_POLL_MS);
   else{
    holdAttempted=true;
    try{
     brightness.requirePrepared();
     if(moving(m)&&m.nearHandoff&&mappedPair(m.primaryInner,"")&&power.sourcePosture(m.sourceState,false)){
      brightness.beginLiveSwitch(m.primaryInner?inner:cover);holding=m.armed=true;
      log.accept("ENDPOINT_BRIGHTNESS_ARMED leg="+m.started);
     }
    }catch(Exception unavailable){log.accept("ENDPOINT_BRIGHTNESS_SKIPPED "+unavailable.getMessage());closeBrightness();}
   }
  }
  // Refresh the brightness earlier. Keep the moving animation visible until the last few degrees.
  if(!m.animatedSource&&m.endpointPrime>0&&m.finalApproach&&m.armed&&!m.endpointImageAttempted&&m.shield==null&&endpointApproach(m)){
   m.endpointImageAttempted=true;
   m.shield=new LiveB8Bridge(m.directory);
   try{
    m.shield.arm(m.primaryInner?inner:cover,()->endpointApproach(m)&&m.finalApproach,()->coverAllowed(m));
    m.endpointShieldAt=SystemClock.elapsedRealtime();
    log.accept("ENDPOINT_FADE_SHIELD_SUBMITTED leg="+m.started+" panel="+(m.primaryInner?inner:cover));
   }catch(Exception e){
    closeShield(m,"endpoint image unavailable");log.accept("ENDPOINT_FADE_SHIELD_SKIPPED "+e.getMessage());
   }
  }
 }

 private void reconcile(){
  worker.removeCallbacks(timer);
  Movement m=wanted;
  if(owner!=m){
   if(owner!=null&&m!=null&&m.stroke>0&&m.stroke==owner.stroke&&powered&&!releaseFailed&&
       (owner.ended==0||owner.parkedState==NATIVE_POSTURE&&!owner.fullEndpoint)){
    closeShield(owner,"direction changed");closeBrightness();owner.released=true;
    m.leaseUntil=owner.leaseUntil;owner=m;nativeReturn=null;confirmed="";unavailable=holdAttempted=tailStarted=false;
   }else if(!releaseResources())return;
  }
  if(m==null)return;
  if(m.ended!=0){
   if(owner==m)finish(m);else m.released=true;
   return;
  }
  if(owner==null)owner=m;
  if(releaseFailed&&!releasePower())return;
  if(m.preparing){prepareSource(m);return;}
  if(!m.earlyHandoff&&m.sourceBrightness!=null&&SystemClock.elapsedRealtime()>=m.primedAt+LiveB8Brightness.HANDOFF_HOLD_MS)closeBrightness();
  if(unavailable){if(power!=null)releasePower();return;}
  if(!moving(m))return;
  try{
   if(power==null)power=new LiveB8Power();
   if(m.rebindOnMapping){
    boolean targetInner=m.primaryInner;int targetState=m.sourceState;
    BooleanSupplier mapped=()->exchangedPair(m,targetInner,targetState);
    // The existing tokens stay held through the ambiguous part of the remap.
    // Destination dimensions and committed ON can both arrive after the ID swap.
    if(!mapped.getAsBoolean()||!requestOn(m,mapped,"physical remap",1)){
     if(moving(m))later(SystemClock.elapsedRealtime()-m.exchangeAt<650?16:125);
     return;
    }
    m.rebindOnMapping=false;
    log.accept("REMAP_ON_REQUEST leg="+m.started+" departing=D1 destination=D0");
   }
   followExchangeCover(m);
   if(m.sourceReady!=StartupDecision.WAKE_AS_PRIMARY||powered)prepareEndpointCoverage(m);
   if(!powered||SystemClock.elapsedRealtime()>=renewAt){
    if(!canHoldPower(m)){later(32);return;}
    String phase=m.source.isEmpty()?"moving":"destination";
    if(m.sourceReady==StartupDecision.WAKE_AS_PRIMARY)phase="destination_physical_mapping";
    if(!requestOn(m,()->canHoldPower(m),phase)){
     // Revocation or a second mapping change can fall between the two binder writes.
     if(releasePower()&&moving(m))later(32);
     return;
    }
   }
   if(!moving(m))return;
   String expected=m.primaryInner?inner:cover;
   if(m.earlyHandoff||confirmed.isEmpty()||!confirmed.equals(expected)){
    if(!mappedPair(m.primaryInner,"")){
     if(m.earlyHandoff&&!confirmed.isEmpty()){
      log.accept("BOTH_ON_LOST session="+m.started+" previousPrimary="+confirmed);confirmed="";
     }
     later(32);return;
    }
    if(m.earlyHandoff&&!confirmed.isEmpty()&&confirmed.equals(expected)){
     later(Math.min(125,renewAt-SystemClock.elapsedRealtime()));return;
    }
    if(m.pair==null)m.pair=new PanelPair(power,cover,inner,coverSize,innerSize);
    confirmed=m.primaryInner?inner:cover;
    log.accept("BOTH_ON_CONFIRMED session="+m.started+" primary="+confirmed+" peer="+(m.primaryInner?cover:inner)+" elapsedMs="+(SystemClock.elapsedRealtime()-m.started));
   }
   // Physical samples are optional. Passive observation never nudges a logical
   // display while Android might be remapping it or the user is locking the phone.
   if(!m.earlyHandoff&&brightness==null&&!holdAttempted&&moving(m)){
    try{
     File dir=LiveB8Controller.createSessionDirectory(new File("/data/local/tmp"),"duo-live-v2-"+android.os.Process.myUid()+"-");
     if(!moving(m))return;
     long coverId=Long.parseLong(cover.substring(6)),innerId=Long.parseLong(inner.substring(6));
     brightness=new LiveB8Brightness(dir);
     brightness.allowPhysicalWrites(id->wanted==m&&((m.ended==0&&m.nearHandoff)||
         (m.ended!=0&&m.armed&&SystemClock.elapsedRealtime()<m.ended+m.brightnessTailMs()&&id==(m.nativeInner?innerId:coverId))));
     brightness.preparePassiveAsync();
    }catch(Exception e){holdAttempted=true;log.accept("BRIGHTNESS_UNAVAILABLE "+e);}
   }
   if(m.nearHandoff&&brightness!=null&&m.sourceBrightness==null&&!holdAttempted&&moving(m)){
    if(brightness.preparing()){later(32);return;}
    holdAttempted=true;
    try{
     brightness.requirePrepared();
     if(moving(m)&&m.nearHandoff&&mappedPair(m.primaryInner,"")){
      String outgoing=m.outgoingInner?inner:cover;
      brightness.beginLiveSwitch(outgoing);holding=true;m.armed=true;
      log.accept("BRIGHTNESS_HOLD session="+m.started+" outgoing="+outgoing);
     }
    }catch(Exception e){log.accept("BRIGHTNESS_SKIPPED "+e.getMessage());closeBrightness();}
   }
   long next=m.earlyHandoff||m.sourceBrightness==null?renewAt:Math.min(renewAt,m.primedAt+LiveB8Brightness.HANDOFF_HOLD_MS);
   later(m.earlyHandoff?Math.min(125,next-SystemClock.elapsedRealtime()):next-SystemClock.elapsedRealtime());
  }catch(Exception e){fail(e);}
 }
 private static boolean on(Object d)throws Exception{
  return d!=null&&LiveB8Power.number(d,"state")==2&&LiveB8Power.number(d,"committedState")==2;
 }
 private static boolean innerShape(Object d)throws Exception{
  int w=LiveB8Power.number(d,"logicalWidth"),h=LiveB8Power.number(d,"logicalHeight");
  if(w<=0||h<=0)throw new IllegalStateException("Empty display geometry");
  return Math.min(w,h)/(float)Math.max(w,h)>.7f;
 }
 private boolean mappedPair(boolean primaryInner,String source)throws Exception{
  Object a=power.info(0),b=power.info(1);
  if(!on(a)||b==null||innerShape(a)!=primaryInner||innerShape(b)==primaryInner)return false;
  String first=LiveB8Power.physical(a),second=LiveB8Power.physical(b);
  if(source.isEmpty()?!on(b):!source.equals(first))return false;
  if(first.equals(second)||!first.matches("local:[0-9]+")||!second.matches("local:[0-9]+"))return false;
  String nextCover=primaryInner?second:first,nextInner=primaryInner?first:second;
  if(!cover.isEmpty()&&(!cover.equals(nextCover)||!inner.equals(nextInner)))return false;
  if(!matchesNativePair.test(nextCover,nextInner))return false;
  if(cover.isEmpty()){
   coverSize=panelSize(primaryInner?b:a);
   innerSize=panelSize(primaryInner?a:b);
  }
  cover=nextCover;inner=nextInner;return true;
 }
 private static String panelSize(Object info)throws Exception{
  int w=LiveB8Power.number(info,"logicalWidth"),h=LiveB8Power.number(info,"logicalHeight");
  return Math.min(w,h)+"x"+Math.max(w,h);
 }
 private String nativeMapping(Movement m){
  try{
   Object d=power.info(0);String dest=m.nativeInner?inner:cover;
   if(dest.isEmpty()||!on(d)||!dest.equals(LiveB8Power.physical(d))||innerShape(d)!=m.nativeInner)return "";
   String expectedSize=m.nativeInner?innerSize:coverSize;
   if(m.earlyHandoff&&!expectedSize.equals(panelSize(d)))return "";
   boolean postureReady;
   if(m.fullEndpoint)postureReady=power.atNativeEndpoint(m.nativeInner);
   else if(m.parkedState==NATIVE_POSTURE)postureReady=power.nativeOrHeldState(-1);
   else postureReady=m.parkedState>=0&&power.state(false)==m.parkedState;
   if(!postureReady)return "";
   return dest+"/"+LiveB8Power.number(d,"logicalWidth")+"x"+LiveB8Power.number(d,"logicalHeight")+"/r"+LiveB8Power.number(d,"rotation")+(m.fullEndpoint?"/endpoint":"/held");
  }catch(Exception unavailable){return "";}
 }
 private boolean returnCurrent(Movement m,NativeReturn sample){
  return wanted==m&&nativeReturn==sample&&SystemClock.elapsedRealtime()<m.ended+m.tailMs();
 }
 private boolean nativeDrawnAndStable(Movement m){
  String mapping=nativeMapping(m);long now=SystemClock.elapsedRealtime();
  if(mapping.isEmpty()||now>=m.ended+m.tailMs()){nativeReturn=null;return false;}
  if(nativeReturn==null||!mapping.equals(nativeReturn.mapping)||now-nativeReturn.lastSample>NATIVE_STABLE_MS)
   nativeReturn=new NativeReturn(mapping,now);
  NativeReturn sample=nativeReturn;sample.lastSample=now;
  if(now-sample.since<NATIVE_STABLE_MS)return false;
  if(!sample.drawn&&!sample.pending&&now>=sample.nextCheck){
   sample.nextCheck=now+50;
   sample.pending=LiveV2WindowReadiness.request(m.nativeInner?inner:cover,()->returnCurrent(m,sample),ready->
    worker.post(()->{if(returnCurrent(m,sample)){sample.pending=false;sample.drawn=ready;signal();}}));
  }
  return sample.drawn;
 }
 private boolean endpointApproach(Movement m){
  try{return moving(m)&&m.nearHandoff&&m.pair!=null&&m.pair.onSource(m.primaryInner,m.sourceState)&&LiveB8Power.interactiveUnlocked();}
  catch(Exception lost){return false;}
 }
 private boolean coverAllowed(Movement m){
  return wanted==m&&(m.ended==0||SystemClock.elapsedRealtime()<m.ended+m.tailMs())&&LiveB8Power.interactiveUnlocked();
 }
 private void closeShield(Movement m,String reason){
  if(m==null||m.shield==null)return;
  m.shield.close();m.shield=null;
  log.accept("FADE_SHIELD_RELEASE leg="+m.started+" reason="+reason);
 }
 private void finish(Movement m){
  // A physical endpoint can arrive while the protected switch is in flight. Keep
  // only an already-submitted image through the existing native-readiness tail.
  if(m.shield!=null)m.shield.followPhysicalStacks();
  if(releaseFailed||m.earlyHandoff&&!LiveB8Power.interactiveUnlocked()){releaseResources();return;}
  long remaining=m.ended+m.tailMs()-SystemClock.elapsedRealtime();
  if(remaining<=0){
   log.accept("ENDPOINT_TAIL_TIMEOUT session="+m.started+" window and native stability unconfirmed");
   releaseResources();return;
  }
  if(!tailStarted){
   tailStarted=true;
   String dest=m.nativeInner?inner:cover;
   if(!holding||!brightness.retainPanelTail(dest,"LIVE_V2_ENDPOINT",Math.min(remaining,m.brightnessTailMs())))closeBrightness();
   if(powered)log.accept("ENDPOINT_POWER_TAIL session="+m.started+" destination="+dest+" fullEndpoint="+m.fullEndpoint+" boundMs="+m.tailMs());
  }
  // A fast return can precede the first lease. Keep the existing outgoing
  // presentation until native readiness or the same deadline, using readback only.
  if(powered||(power!=null&&!m.source.isEmpty())){
   if(nativeDrawnAndStable(m)){
    log.accept("ENDPOINT_NATIVE_DRAWN_STABLE session="+m.started+" mapping="+nativeReturn.mapping+
      " elapsedMs="+(SystemClock.elapsedRealtime()-m.ended));
    releaseResources();return;
   }
   later(Math.min(32,m.ended+m.tailMs()-SystemClock.elapsedRealtime()));return;
  }
  if(!releasePower())return;
  if(brightness==null){releaseResources();return;}
  later(remaining);
 }
 private void fail(Exception e){
  log.accept("POWER_UNAVAILABLE "+e);unavailable=true;closeShield(owner,"preparation failed");closeBrightness();releasePower();
 }
 private void closeBrightness(){
  if(brightness!=null){
   brightness.close();
   if(holding)log.accept("BRIGHTNESS_RESULT "+brightness.flashReport());
   if(owner!=null&&owner.sourceBrightness==brightness)owner.sourceBrightness=null;
   brightness=null;
  }
  holding=false;
 }
 private boolean releasePower(){
  if(owner!=null)owner.leaseUntil=0;
  if(power==null)return true;
  boolean cleared=power.close();
  if(!cleared){
   if(!releaseFailed)log.accept("ON_LEASE_RELEASE_PENDING");
   releaseFailed=true;
   long remaining=clearDeadline-SystemClock.elapsedRealtime();
   if(remaining>0){later(Math.min(RELEASE_RETRY_MS,remaining));return false;}
   // V2 only sets bounded ON overrides with these tokens. A rejected explicit
   // clear after their full lifetime must not prevent the next fold from starting.
  }
  power=null;powered=false;releaseFailed=false;
  if(clearDeadline!=0)log.accept(cleared?"ON_LEASES_RELEASED":"ON_LEASE_TIMEOUT explicit clear unconfirmed");
  clearDeadline=0;
  return true;
 }
 private boolean releaseResources(){
  nativeReturn=null;
  closeShield(owner,"power ownership ended");closeBrightness();
  if(!releasePower())return false;
  if(owner!=null)owner.released=true;
  owner=null;cover=inner=confirmed="";holdAttempted=tailStarted=unavailable=false;
  return true;
 }
}
