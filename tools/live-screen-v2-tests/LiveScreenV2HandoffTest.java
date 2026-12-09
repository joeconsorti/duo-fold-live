package org.duofold.live;

import android.hardware.devicestate.DeviceStateManager;
import android.hardware.devicestate.DeviceStateRequest;
import android.hardware.display.IDisplayManager;
import android.os.Handler;
import android.os.SystemClock;
import static org.duofold.live.experimental.b8.V2Platform.*;

public class LiveScreenV2HandoffTest {
 private static int checks;
 private static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
 private static CoverHandoff start(boolean inner){
  reset();Handler.reset();LiveV2WindowReadiness.reset();SystemClock.now+=2000;
  DeviceStateManager.base=inner?3:1;DeviceStateManager.current=DeviceStateManager.base;DeviceStateManager.cancels=0;DeviceStateManager.request=null;
  DeviceStateManager.rejectNextRequest=DeviceStateManager.rejectNextCancel=false;
  DeviceStateManager.afterRequest=null;
  IDisplayManager.afterSecondaryRead=null;
  IDisplayManager.calls.clear();IDisplayManager.swap=!inner;IDisplayManager.duplicate=false;
  IDisplayManager.primaryState=2;IDisplayManager.secondaryState=2;
  IDisplayManager.rejectClear=false;IDisplayManager.rejectSecondOn=false;IDisplayManager.secondaryCommitted=2;IDisplayManager.primaryCommitted=2;IDisplayManager.primaryRotation=0;IDisplayManager.staleRoles=false;IDisplayManager.primaryWidthDelta=0;
  CoverHandoff h=new CoverHandoff((cover,inside)->"local:202".equals(cover)&&"local:101".equals(inside),()->DeviceStateManager.base==3?1:0);h.selectLiveV2(true);return h;
 }
 private static void tick(CoverHandoff h,float angle,boolean inner,String source,long attempt,long image){
  h.updateLiveV2(angle,SystemClock.now,true,true,inner,angle==0?0:inner?3:1,172,85,true,false,inner?1:2,0,source,attempt,image,image,0,-1);
 }
 private static String physical(boolean inner){return inner?"local:101":"local:202";}
 private static void nativeMotion(CoverHandoff h,boolean inner,long image){
  tick(h,inner?166:5,inner,physical(inner),image,image);
 }
 private static void input(CoverHandoff h,float angle,boolean inner,boolean fresh,boolean allowed,boolean preview,boolean settled,int chosen){
  SystemClock.now+=16;
  String source=settled?physical(inner):"";
  h.updateLiveV2(angle,SystemClock.now,fresh,allowed,inner,angle==0?0:1,172,85,preview,settled,chosen,123,source,0,0,0,0,-1);
  if(settled){
   long capture=h.liveV2CaptureAt();
   h.updateLiveV2(angle,SystemClock.now,fresh,allowed,inner,angle==0?0:1,172,85,preview,true,chosen,123,source,capture,capture,capture,0,-1);
  }
 }
 private static void advance(long ms){SystemClock.now+=ms;Handler.drain();}
 private static long writes(int state){return IDisplayManager.calls.stream().filter(c->c.state==state).count();}
 private static boolean onlySourceHeld(){
  return writes(2)==1&&IDisplayManager.calls.get(0).id==0&&IDisplayManager.calls.get(0).timeout>0;
 }
 private static void poll(CoverHandoff h,float angle,boolean inner){
  SystemClock.now+=16;
  long previous=h.liveV2Session();
  tick(h,angle,inner,physical(inner),h.liveV2CaptureAt(),h.liveV2CaptureAt());
  long session=h.liveV2Session();
  if(session!=0&&session!=previous){
   settleStartup(h,angle,inner,session);
   if(DeviceStateManager.request!=null){
    IDisplayManager.swap=h.active();
    // Idealized immediate destination for the endpoint tests. The startup
    // replays below supply their own delayed OFF, ON and geometry readbacks.
    advance(32);
   }
  }
 }
 private static void settleStartup(CoverHandoff h,float angle,boolean inner,long session){
  for(int i=0;i<4;i++){
   Handler.drain();
   tick(h,angle,inner,physical(inner),session,session);
  }
  Handler.drain();
 }
 private static void crossing(boolean inner){
  CoverHandoff h=start(inner);
  float first=inner?165:6;poll(h,first,inner);
  long session=h.liveV2Session();Object posture=DeviceStateManager.request;
  check((inner?h.active():h.innerActive())&&posture!=null,"protected startup selects the native incoming panel");
  check(writes(2)==2&&IDisplayManager.calls.get(0).token!=IDisplayManager.calls.get(1).token,"one ON token per display");
  float[] angles=inner?new float[]{95,82,70,94,72,28}:new float[]{71,87,103,74,108,141};
  for(float a:angles){
   poll(h,a,!inner);Handler.drain();
   check(session==h.liveV2Session()&&DeviceStateManager.request==posture&&DeviceStateManager.cancels==0,
       "midpoint jitter and reversals retain the selected native primary");
  }
  advance(401);
  check(events.contains("read startup")&&permission.test(101)&&permission.test(202),"physical startup hold spans the native exchange");
  poll(h,inner?14:161,!inner);Handler.drain();
  check(events.contains(inner?"hold local:101 before 4":"hold local:202 before 5"),"initial physical writes targeted the outgoing panel while it was still primary");
  poll(h,inner?0:175,!inner);
  check(h.liveV2Session()==0&&!h.innerActive()&&h.active()==inner,"native return honors Android-owned closure");
  long dest=inner?202:101,source=inner?101:202;
  check(permission.test(dest)&&!permission.test(source),"endpoint immediately narrows the writer");
  Handler.drain();check(writes(0)==0&&events.contains("tail local:"+dest),"retain leases while the destination is pending");
  IDisplayManager.swap=inner;advance(32);
  check(writes(0)==0&&LiveV2WindowReadiness.lastPhysical.isEmpty(),"matching D0 alone cannot release the pair");
  nativeReturn(inner);advance(32);advance(32);advance(32);advance(32);
  check(writes(0)==0,"native mapping must remain stable for 100 ms");
  advance(32);
  check(writes(0)==2&&LiveV2WindowReadiness.lastPhysical.equals("local:"+dest)&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),
      "drawn native window and stable geometry release both tokens");
  advance(400);check(!permission.test(dest)&&writes(1)==0,"bounded native tail sends no OFF override");
 }
 private static void nativeReturn(boolean closed){
  DeviceStateManager.base=closed?0:3;DeviceStateManager.current=DeviceStateManager.base;
  if(closed)DeviceStateManager.callback.onRequestCanceled(DeviceStateManager.request);
 }
 private static void endpointReadiness(){
  CoverHandoff h=start(true);poll(h,160,true);Handler.drain();poll(h,12,false);Handler.drain();
  poll(h,0,false);nativeReturn(true);LiveV2WindowReadiness.drawn=false;Handler.drain();
  for(int i=0;i<12;i++)advance(32);
  check(writes(0)==0,"stable cover without drawn window retains owned leases until deadline");
  advance(16);check(writes(0)==2&&h.trace().contains("ENDPOINT_TAIL_TIMEOUT"),"undrawn cover times out at 400 ms");
  h=start(true);poll(h,160,true);Handler.drain();poll(h,0,false);nativeReturn(true);Handler.drain();
  advance(50);IDisplayManager.primaryCommitted=1;advance(32);
  IDisplayManager.primaryCommitted=2;advance(32);advance(64);
  IDisplayManager.primaryRotation=1;advance(32);advance(64);advance(32);
  check(writes(0)==0,"OFF sample and rotation change each restart native stability");
  advance(32);check(writes(0)==2&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),"rotated cover gets a fresh drawn and stable check");
  h=start(true);poll(h,160,true);Handler.drain();poll(h,15,false);Handler.drain();poll(h,4,false);
  nativeReturn(true);Handler.drain();
  check(h.liveV2Session()==0&&writes(0)==0&&h.trace().contains("Android returned near closed"),"early Android cancel near closure retains existing leases");
  poll(h,0,false);for(int i=0;i<4;i++)advance(32);
  check(writes(0)==2,"final angle joins the return already in progress");
  h=start(false);poll(h,10,false);Handler.drain();poll(h,0,false);nativeReturn(true);IDisplayManager.swap=true;
  LiveV2WindowReadiness.defer=true;Handler.drain();for(int i=0;i<4;i++)advance(32);
  check(LiveV2WindowReadiness.pending!=null,"window observer is pending");
  DeviceStateManager.current=DeviceStateManager.base=1; // Physically reopened while the old window check is pending.
  poll(h,10,false);Handler.drain();check(writes(0)==2&&writes(2)==4,"new motion replaces ended owner even with an outstanding window observation");
  LiveV2WindowReadiness.deliver();advance(130);
  check(writes(0)==2&&h.liveV2Session()!=0,"late window result cannot release next movement");
 }
 private static void innerTimingReplay(){
  // The alpha.16 full-open reports first reached D0 ON at inner size at +421,
  // +443 and +443 ms. One more sample at +25 ms had inner selected in advance.
  for(int readyAt:new int[]{421,443,25}){
   CoverHandoff h=start(false);poll(h,8,false);Handler.drain();poll(h,175,true);
   nativeReturn(false);IDisplayManager.swap=true;LiveV2WindowReadiness.defer=true;Handler.drain();
   if(readyAt>32)advance(readyAt-32);check(writes(0)==0&&LiveV2WindowReadiness.pending==null,"full open waits through late remap "+readyAt);
   IDisplayManager.swap=false;advance(Math.min(32,readyAt));for(int k=0;k<5;k++)advance(32);
   check(writes(0)==0&&LiveV2WindowReadiness.pending!=null,"full open waits for native draw after stable geometry");
   LiveV2WindowReadiness.deliver();Handler.drain();
   check(writes(0)==2&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),"late native inner releases before upper bound");
  }
  // Close from inner, then hold at 138 degrees. Correct physical geometry was
  // observed at +115 ms; model window completion at the captured image's +262.
  CoverHandoff h=start(true);poll(h,169,true);Handler.drain();
  input(h,138,false,true,true,true,true,1);
  check(h.innerActive()&&DeviceStateManager.current==4,"above-90 hold selects the concurrent inner layout");
  LiveV2WindowReadiness.defer=true;Handler.drain();advance(100);
  check(writes(0)==0&&LiveV2WindowReadiness.pending==null,"100 ms hold cannot clear on the cover mapping");
  IDisplayManager.swap=false;advance(15);advance(17);advance(50);advance(50);
  check(writes(0)==0&&LiveV2WindowReadiness.pending!=null,"parked inner still waits for drawn content");
  advance(30);LiveV2WindowReadiness.deliver();Handler.drain();
  check(writes(0)==2&&h.innerActive(),"verified hold keeps the inner interactive and releases only ON leases");
  h=start(true);poll(h,165,true);Handler.drain();input(h,137,false,true,true,true,true,1);
  IDisplayManager.swap=false;DeviceStateManager.current=5;Handler.drain();
  for(int k=0;k<26;k++)advance(32);
  check(writes(0)==0&&LiveV2WindowReadiness.lastPhysical.isEmpty(),"geometry from the wrong parked state cannot pass");
  advance(18);check(writes(0)==2&&h.trace().contains("ENDPOINT_TAIL_TIMEOUT"),"unverified inner hold expires at 850 ms");
 }
 private static int requests(CoverHandoff h){
  return postureRequests(h)-sourceRequests(h);
 }
 private static int postureRequests(CoverHandoff h){
  return (int)h.trace().lines().filter(line->line.contains(" REQUEST ")&&line.contains(" id=")).count();
 }
 private static int sourceRequests(CoverHandoff h){
  return (int)h.trace().lines().filter(line->line.contains("LIVE_V2 SOURCE_CONCURRENT ")&&line.contains("acquired=true")).count();
 }
 private static void sample(CoverHandoff h,float angle,long stamp,int base,boolean inner,boolean allowed){
  h.updateLiveV2(angle,stamp,SystemClock.now-stamp<750,allowed,inner,base,172,85,true,false,inner?1:2,0,
      physical(inner),h.liveV2CaptureAt(),h.liveV2CaptureAt(),h.liveV2CaptureAt(),0,-1);
 }
 // The peer starts OFF, just as it did on the handset. Power requests never mutate
 // this fake readback; an accepted ON request cannot count as observed panel output.
 private static CoverHandoff capturing(boolean inner){
  CoverHandoff h=start(inner);
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  nativeMotion(h,inner,0);Handler.drain();
  check(IDisplayManager.calls.isEmpty()&&requests(h)==0&&events.isEmpty(),"source preparation only observes the mapping during capture");
  return h;
 }
 private static void stageSource(CoverHandoff h,boolean inner){
  nativeMotion(h,inner,0);Handler.drain();
  check(sourceRequests(h)==1&&postureRequests(h)==1&&DeviceStateManager.current==(inner?4:5),"one source-primary concurrent posture");
  check(writes(2)==2&&events.contains("read startup")&&h.trace().contains("phase=source_concurrent"),"both ON leases issued on the original mapping during capture");
 }
 private static void wakePeer(){
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=2;
  advance(24);
 }
 private static CoverHandoff switchOnce(boolean inner,int captureMs){
  CoverHandoff h=capturing(inner);
  long id=h.liveV2Session();stageSource(h,inner);
  advance(captureMs-1);nativeMotion(h,inner,id-1);
  check(requests(h)==0,"old image cannot authorize a swap");
  advance(1);nativeMotion(h,inner,id);Handler.drain();
  check(requests(h)==0&&writes(2)==2,"accepted ON requests and a committed outgoing image cannot substitute for powered readback");
  wakePeer();nativeMotion(h,inner,id);Handler.drain();
  check(DeviceStateManager.current==(inner?5:4)&&requests(h)==1&&h.liveV2Session()==id,
      "one destination request after the measured source pair and compositor are ready");
  check(events.contains(inner?"hold local:101 before 4":"hold local:202 before 5"),"physical brightness primed before source-role exchange");
  IDisplayManager.swap=inner;
  IDisplayManager.primaryState=IDisplayManager.primaryCommitted=IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  advance(32);check(writes(0)==0&&requests(h)==1,"OFF/OFF sample cannot relinquish either token or request another remap");
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=2;
  IDisplayManager.primaryState=IDisplayManager.primaryCommitted=2;advance(32);
  check(h.trace().contains("BOTH_ON_CONFIRMED")&&permission.test(101)&&permission.test(202),"protected pair spans the new native geometry");
  return h;
 }
 private static void remapPowerReplay(boolean inner,int imageMs,int requestMs,int offMs,int onMs){
  CoverHandoff h=capturing(inner);long session=h.liveV2Session();
  check(h.startupFrameUntil(session)==session+350&&h.startupFrameUntil(session-1)==0,"pending source acquisition has its own capture deadline");
  stageSource(h,inner);
  // Use independent physical readbacks. Both an uncommitted ON and a late
  // brightness sample have to delay the change of primary in either direction.
  advance(imageMs);nativeMotion(h,inner,session);Handler.drain();
  IDisplayManager.secondaryState=2;advance(requestMs-imageMs);nativeMotion(h,inner,session);
  check(requests(h)==0,"D1 ON with committed OFF cannot authorize exchange");
  pending=true;wakePeer();nativeMotion(h,inner,session);
  check(requests(h)==0&&refreshScope.getAsBoolean(),"brightness observation uses the powered original pair");
  pending=false;advance(24);nativeMotion(h,inner,session);Handler.drain();long swapAt=SystemClock.now;
  check(requests(h)==1&&h.startupFrameUntil(session)==swapAt+800,"qualified startup has a bounded underlay from the actual exchange");
  Object first=IDisplayManager.calls.get(0).token,second=IDisplayManager.calls.get(1).token;
  IDisplayManager.swap=inner;IDisplayManager.primaryState=IDisplayManager.primaryCommitted=1;
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  advance(offMs-requestMs);check(!refreshScope.getAsBoolean()&&writes(0)==0,"old logical brightness refresh can never cross the exchange");
  IDisplayManager.primaryState=IDisplayManager.secondaryState=2;
  advance(onMs-offMs);check(!h.trace().contains("BOTH_ON_CONFIRMED"),"display state alone cannot verify the destination");
  IDisplayManager.primaryCommitted=IDisplayManager.secondaryCommitted=2;IDisplayManager.staleRoles=true;
  advance(32);check(!h.trace().contains("BOTH_ON_CONFIRMED"),"torn identity and dimensions cannot verify destination");
  IDisplayManager.staleRoles=false;advance(32);
  check(h.trace().contains("BOTH_ON_CONFIRMED")&&requests(h)==1,"post-swap verification retains original power ownership");
  advance(500);
  for(IDisplayManager.Call call:IDisplayManager.calls)check(call.state==2&&call.token==(call.id==0?first:second),"same per-display token before, during and after exchange");
  h.release();Handler.drain();check(writes(0)==2,"both original tokens cleared at teardown");
 }
 private static void sourceProtectionLoss(boolean inner){
  for(String fault:new String[]{"missing sample","prime refused","lock during prime","writer ended","committed OFF","lost frame"}){
   CoverHandoff h=capturing(inner);long session=h.liveV2Session();
   stageSource(h,inner);
   nativeMotion(h,inner,session);Handler.drain();
   fail=fault.equals("missing sample");rejectPrime=fault.equals("prime refused");
   if(fault.equals("lock during prime"))primeHook=()->sample(h,inner?166:5,SystemClock.now,inner?3:1,inner,false);
   wakePeer();
   if(fault.equals("writer ended"))holdLost=true;
   if(fault.equals("committed OFF"))IDisplayManager.primaryCommitted=1;
   if(fault.equals("lost frame")){
    h.updateLiveV2(inner?166:5,SystemClock.now,true,true,inner,inner?3:1,172,85,true,false,0,0,
        physical(inner),session,session,0,0,-1);
   }else nativeMotion(h,inner,session);
   Handler.drain();
   check(requests(h)==0,"no destination request after "+fault);
   if(fault.equals("lost frame")||fault.equals("committed OFF")){
    check(writes(0)==0,"the original ON leases span a transient readiness loss");
    IDisplayManager.primaryCommitted=2;
    // Let an independent power-worker callback run while Android changes the role,
    // before requestState has returned to the hinge reader.
    DeviceStateManager.afterRequest=()->{IDisplayManager.swap=inner;advance(30);};
    nativeMotion(h,inner,session);Handler.drain();
    check(requests(h)==1&&writes(0)==0&&!events.contains("close")&&permission.test(101)&&permission.test(202),
       "worker cannot tear down the protected pair inside the role exchange");
    h.release();Handler.drain();
   }else{
    check(h.liveV2NativeLeg()&&!h.active()&&!h.innerActive(),"failed protection returns the leg to Android");
   }
   check(writes(0)==2&&writes(1)==0,"both tokens clear once for "+fault);
  }
 }
 private static void poweredSourceAcquisition(boolean inner){
  CoverHandoff h=capturing(inner);long id=h.liveV2Session();
  DeviceStateManager.afterRequest=()->advance(30);
  nativeMotion(h,inner,id);Handler.drain();
  check(sourceRequests(h)==1&&requests(h)==0&&writes(2)==2&&writes(0)==0&&!events.contains("close"),
      "original-primary grant survives the reader and power worker running inside the posture request");
  wakePeer();nativeMotion(h,inner,id);Handler.drain();
  check(requests(h)==1&&!h.trace().contains("POWER_UNAVAILABLE"),"verified source may promote to the destination once");
  h.release();Handler.drain();
 }
 private static void settleDuringPreparation(boolean inner){
  CoverHandoff h=capturing(inner);long id=h.liveV2Session();stageSource(h,inner);
  nativeMotion(h,inner,id);Handler.drain();pending=true;wakePeer();advance(700);
  int parked=inner?2:1;float angle=inner?37:119;
  input(h,angle,inner,true,true,true,true,parked);Handler.drain();
  check(requests(h)==0&&h.liveV2Session()==id&&writes(0)==0,"settling on the destination waits for the protected swap");
  pending=false;advance(24);input(h,angle,inner,true,true,true,true,parked);Handler.drain();
  check(requests(h)==1&&h.liveV2Session()==0&&(inner?h.active():h.innerActive())&&writes(0)==0,
      "settled hinge parks the protected destination without an extra request");
  h.release();Handler.drain();
 }
 private static void endpointBeforePowerLease(){
  CoverHandoff h=capturing(false);long session=h.liveV2Session();stageSource(h,false);
  advance(43);nativeMotion(h,false,session);Handler.drain();
  tick(h,175,false,physical(false),0,0);Handler.drain();
  check(requests(h)==0&&writes(0)==2&&h.liveV2OutgoingSession()==0,"endpoint before the powered pair cancels startup without requesting a new primary");
  wakePeer();check(writes(2)==2&&requests(h)==0,"late peer activation cannot revive the abandoned fold");
 }
 private static void handsetReplay(boolean inner,float gapAngle,int gapMs){
  CoverHandoff h=switchOnce(inner,inner?145:82);long session=h.liveV2Session();
  Object request=DeviceStateManager.request;
  long stamp=SystemClock.now;
  sample(h,gapAngle,stamp,inner?3:1,!inner,true);
  for(int age:new int[]{252,503,749,750,gapMs}){
   advance(stamp+age-SystemClock.now);
   sample(h,gapAngle,stamp,inner?3:1,!inner,true);
   check(DeviceStateManager.cancels==0&&request==DeviceStateManager.request&&h.liveV2Session()==session&&requests(h)==1,
       "same posture and session across repeated hinge receipt at age "+age);
   check(h.liveV2PoseUntil()==stamp+2000,"stale replies cannot extend the original pose deadline");
  }
  for(float angle:inner?new float[]{69,28,10}:new float[]{69,137,167}){
   advance(15);sample(h,angle,SystemClock.now,inner?3:angle==69?1:3,!inner,true);
   check(h.liveV2Session()==session&&requests(h)==1&&DeviceStateManager.cancels==0,"recovered hinge resumes existing leg through base change");
  }
  poll(h,inner?0:175,!inner);nativeReturn(inner);Handler.drain();
  check(h.liveV2Session()==0&&h.liveV2PoseUntil()==0&&!h.liveV2NativeLeg(),"verified endpoint ends the pose and permits the next leg");
  for(int i=0;i<5;i++)advance(32);
  check(writes(0)==2&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),"stable, drawn destination completes original return");
 }
 private static void expiredLeg(boolean inner,boolean workerFirst){
  CoverHandoff h=switchOnce(inner,85);long stamp=SystemClock.now;
  sample(h,inner?137:18,stamp,inner?3:1,!inner,true);
  advance(1500);sample(h,inner?137:18,stamp,inner?3:1,!inner,true);
  check(h.liveV2Session()!=0,"short interruption retains movement");
  if(workerFirst)advance(500);
  else{
   SystemClock.now+=501;sample(h,69,SystemClock.now,1,!inner,true);Handler.drain();
  }
  check(h.liveV2Session()==0&&h.liveV2PoseUntil()==0&&h.liveV2NativeLeg()&&DeviceStateManager.cancels==1&&writes(0)==2,
      "watchdog and late-resuming client both release once at the original deadline");
  for(float a:new float[]{69,137,68,14}){
   advance(20);sample(h,a,SystemClock.now,1,!inner,true);
   check(requests(h)==1&&h.liveV2Session()==0&&h.liveV2NativeLeg(),"same stroke cannot reacquire after expiration");
  }
  sample(h,0,stamp,0,false,true);
  check(!h.liveV2NativeLeg(),"independent physical CLOSED ends the latch even with stale wallpaper");
  IDisplayManager.swap=true;DeviceStateManager.base=DeviceStateManager.current=1;
  advance(10);poll(h,8,false);
  check(requests(h)==2&&h.innerActive(),"next distinct opening can animate normally");
 }
 private static void startupFailures(boolean inner){
  for(String which:new String[]{"capture failed","capture timeout","reader stopped","foreign posture","primary changed","reversal","unknown mapping","route exit","fast endpoint","direction disabled"}){
   CoverHandoff h=capturing(inner);long id=h.liveV2Session();String source=physical(inner);
   float a=inner?151:18;
   switch(which){
    case "capture failed":tick(h,a,inner,source,id,0);break;
    case "capture timeout":advance(349);nativeMotion(h,inner,id-1);advance(1);break;
    case "reader stopped":advance(761);break;
    case "foreign posture":DeviceStateManager.current=7;nativeMotion(h,inner,id);break;
    case "primary changed":tick(h,a,!inner,physical(!inner),id,id);break;
    case "reversal":tick(h,a,inner,source,0,0);tick(h,inner?a+5:a-5,inner,source,id,id);break;
    case "unknown mapping":tick(h,a,inner,"",id,id);advance(350);break;
    case "route exit":h.selectLiveV2(false);break;
    case "fast endpoint":tick(h,inner?0:175,inner,source,id,id);break;
    case "direction disabled":input(h,a,inner,true,true,false,false,2);break;
    default:throw new AssertionError(which);
   }
   Handler.drain();
   check(h.liveV2Session()==0&&requests(h)==0&&!h.active()&&!h.innerActive()&&IDisplayManager.calls.isEmpty(),"preparation gives up without a posture or power request: "+which);
   if(which.equals("foreign posture"))check(DeviceStateManager.current==7&&DeviceStateManager.cancels==0,"foreign posture is untouched");
   if(!which.equals("fast endpoint")&&!which.equals("route exit")){
    nativeMotion(h,inner,id);check(h.liveV2NativeLeg()&&h.liveV2Session()==0,"new input cannot restart abandoned startup: "+which);
   }
  }
  CoverHandoff h=start(inner);tick(h,inner?165:5,inner,"",0,0);advance(48);nativeMotion(h,inner,0);Handler.drain();
  long id=h.liveV2Session();settleStartup(h,inner?166:5,inner,id);
  check(requests(h)==1,"delayed physical identity can recover before capture deadline");
  h=start(inner);tick(h,inner?165:5,inner,"",0,0);advance(350);
  check(h.liveV2NativeLeg()&&requests(h)==0&&writes(2)==0,"unresolved physical origin never acquires panels");
 }
 private static void interruptions(){
  CoverHandoff h=switchOnce(false,90);long stamp=SystemClock.now;
  sample(h,69,stamp,1,true,true);advance(760);
  sample(h,69,stamp,1,true,false);Handler.drain();
  check(h.liveV2Session()==0&&h.liveV2PoseUntil()==0&&writes(0)==2&&DeviceStateManager.cancels==1,"lock or host disable beats the stale grace");
  sample(h,69,SystemClock.now,1,false,true);
  check(requests(h)==1,"unlock in the middle of an abandoned leg cannot reacquire");
  h=switchOnce(true,90);stamp=SystemClock.now;advance(751);
  sample(h,135,stamp,0,false,true);
  check(h.liveV2Session()==0&&!h.liveV2NativeLeg()&&h.liveV2PoseUntil()==0,"hardware CLOSED immediately overrides stale mid-angle");
  h=switchOnce(true,90);stamp=SystemClock.now;advance(760);
  h.selectLiveV2(false);Handler.drain();
  check(h.liveV2Session()==0&&!h.active()&&writes(0)==2,"mode exit releases immediately");
  h=switchOnce(false,90);DeviceStateManager.current=7;
  DeviceStateManager.callback.onRequestCanceled(DeviceStateManager.request);
  nativeMotion(h,false,0);Handler.drain();
  check(h.liveV2Session()==0&&h.liveV2NativeLeg()&&DeviceStateManager.cancels==0&&writes(0)==2,"Android cancellation revokes the old leg");
  h=switchOnce(false,90);DeviceStateManager.rejectNextCancel=true;advance(2000);
  check(h.innerActive()&&h.liveV2Session()==0&&writes(0)==2,"failed cancel cannot renew power");
  advance(1000);check(!h.innerActive()&&DeviceStateManager.cancels==1,"cleanup retries rejected cancellation independently");
  h=capturing(true);long prepared=h.liveV2Session();
  final CoverHandoff revoked=h;IDisplayManager.afterFirstOn=()->revoked.selectLiveV2(false);
  nativeMotion(h,true,prepared);Handler.drain();
  check(writes(2)==1&&writes(0)==1&&requests(h)==0&&!h.active(),"revocation clears the partially acquired source hold");
  h=capturing(true);prepared=h.liveV2Session();IDisplayManager.rejectSecondOn=true;
  nativeMotion(h,true,prepared);Handler.drain();nativeMotion(h,true,prepared);Handler.drain();
  check(writes(2)==2&&writes(0)==2&&requests(h)==0&&!h.active()&&!h.innerActive(),"rejected source protection clears both tokens and withholds exchange");
  h.release();Handler.drain();
  for(String invalid:new String[]{"reversed roles","duplicate","foreign override"}){
   h=start(false);
   if(invalid.equals("reversed roles"))IDisplayManager.staleRoles=true;
   if(invalid.equals("duplicate"))IDisplayManager.duplicate=true;
   if(invalid.equals("foreign override"))DeviceStateManager.current=7;
   nativeMotion(h,false,0);Handler.drain();nativeMotion(h,false,h.liveV2CaptureAt());Handler.drain();
   advance(LiveV2SourcePolicy.CAPTURE_WINDOW_MS);nativeMotion(h,false,h.liveV2CaptureAt());Handler.drain();
   check(writes(2)==0&&requests(h)==0&&h.liveV2NativeLeg(),"no leases or overrides on "+invalid);
  }
 }
 private static void lateInputAndCancellation(){
  CoverHandoff h=switchOnce(false,90);
  long session=h.liveV2Session(),stamp=SystemClock.now;
  sample(h,69,stamp,1,true,true);
  advance(20);sample(h,175,stamp-1,3,true,true);
  check(h.liveV2Session()==session&&h.liveV2PoseUntil()==stamp+2000&&DeviceStateManager.cancels==0,
      "an older endpoint reply cannot end the current movement or move its deadline");
  DeviceStateManager.current=DeviceStateManager.base;
  DeviceStateManager.callback.onRequestCanceled(DeviceStateManager.request);
  check(h.liveV2NativeLeg()&&!h.trace().contains("Android returned near open"),
      "a late angle cannot disguise a mid-movement system cancellation as a successful endpoint");

  h=start(true);poll(h,165,true);
  input(h,138,false,true,true,true,true,1);Handler.drain();
  IDisplayManager.swap=false;
  int parkedRequests=requests(h);
  check(h.innerActive()&&h.liveV2Session()==0,"the settled hinge owns a parked inner posture");
  DeviceStateManager.current=DeviceStateManager.base;
  DeviceStateManager.callback.onRequestCanceled(DeviceStateManager.request);
  advance(16);sample(h,100,SystemClock.now,3,true,true);
  check(h.liveV2NativeLeg()&&h.liveV2Session()==0&&requests(h)==parkedRequests,
      "Android can cancel a parked posture without V2 restarting the same fold");

  h=switchOnce(true,90);
  DeviceStateManager.rejectNextCancel=true;h.selectLiveV2(false);Handler.drain();
  DeviceStateManager.rejectNextCancel=true;advance(1000);
  check(h.active()&&writes(0)==2,"leaving V2 clears power even if Android twice rejects the posture release");
  advance(1000);
  check(!h.active()&&DeviceStateManager.cancels==1,"cleanup of the old V2 request survives a mode change");
 }
 private static void heldReturn(){
  CoverHandoff h=start(true);poll(h,165,true);IDisplayManager.swap=true;Handler.drain();long first=h.liveV2Session();advance(32);
  h.updateLiveV2(138,SystemClock.now,true,true,false,3,172,85,true,true,1,99,"local:202",first,first,first,0,-1);
  long capture=h.liveV2CaptureAt();
  check(h.active()&&capture!=first,"inner return requests the current cover's own frame");
  h.updateLiveV2(138,SystemClock.now,true,true,false,3,172,85,true,true,1,99,"local:202",capture,capture,capture,0,-1);
  IDisplayManager.swap=false;LiveV2WindowReadiness.defer=true;Handler.drain();
  check(h.innerActive()&&h.liveV2OutgoingSession()==first,"crisp cover persists during return to the native inner");
  for(int i=0;i<5;i++)advance(32);
  check(LiveV2WindowReadiness.pending!=null,"parked inner window observer is pending");
  long next=SystemClock.now;tick(h,80,true,"local:101",first,first);Handler.drain();LiveV2WindowReadiness.deliver();Handler.drain();
  check(h.liveV2Session()==next&&writes(0)==2,"late window verification cannot release a new startup from the parked posture");
  settleStartup(h,76,true,next);
  check(h.active()&&h.liveV2Session()==next,"resume from a parked inner screen uses the same protected native cover swap");
 }
 // Alpha.22 selected cover at 24 degrees and inner at 119 degrees. Both
 // directions briefly reported OFF, then ON with the previous D0 dimensions.
 private static void replayHeldSwap(boolean targetInner){
  CoverHandoff h=start(targetInner);
  poll(h,targetInner?167:6,targetInner);
  long session=h.liveV2Session();
  check(h.liveV2OutgoingUntil()>SystemClock.now+350,"owned stroke outlives the startup capture window");
  advance(700);
  float angle=targetInner?119:24;
  int base=targetInner?3:1,chosen=targetInner?1:2;
  String departing=physical(!targetInner);
  int before=requests(h);
  h.updateLiveV2(angle,SystemClock.now,true,true,!targetInner,base,172,85,true,true,chosen,80,departing,session,session,session,0,-1);
  long capture=h.liveV2CaptureAt();
  check(capture!=session && departing.equals(h.liveV2OutgoingPhysical()) && requests(h)==before,
      "capture the actual departing panel before returning to the chosen side at "+angle);
  check(h.startupFrameUntil(session)==0&&h.startupFrameUntil(capture)==0,
      "neither the old startup buffer nor the held capture may use the startup observer");
  advance(32);
  h.updateLiveV2(angle,SystemClock.now,true,true,!targetInner,base,172,85,true,true,chosen,80,departing,0,0,0,0,-1);
  check(h.liveV2CaptureAt()==capture&&requests(h)==before,"a second poll cannot replace the pending return capture");
  h.updateLiveV2(angle,SystemClock.now,true,true,!targetInner,base,172,85,true,true,chosen,80,departing,capture,capture,capture,0,-1);
  long switched=SystemClock.now;
  check(requests(h)==before+1&&h.liveV2Session()==0&&h.liveV2OutgoingSession()==session,"one return switch owns one presentation");
  check(h.liveV2OutgoingUntil()==switched+(targetInner?850:400),"held display owns only its original bounded return deadline");
  check(h.startupFrameUntil(session)==0,"the ordinary held return has no startup layer");
  LiveV2WindowReadiness.defer=true;
  IDisplayManager.swap=!targetInner;
  IDisplayManager.primaryState=IDisplayManager.secondaryState=1;
  Handler.drain();advance(32);
  check(writes(0)==0&&LiveV2WindowReadiness.pending==null,"both OFF cannot complete the return");
  IDisplayManager.primaryState=IDisplayManager.secondaryState=2;
  IDisplayManager.staleRoles=true;advance(32);
  check(writes(0)==0&&LiveV2WindowReadiness.pending==null,"old geometry with the new identity cannot complete the return");
  IDisplayManager.staleRoles=false;
  for(int i=0;i<5;i++)advance(32);
  check(writes(0)==0&&physical(targetInner).equals(LiveV2WindowReadiness.lastPhysical)&&LiveV2WindowReadiness.pending!=null,
      "a correctly sized and powered held destination waits for its own window to draw");
  LiveV2WindowReadiness.deliver();Handler.drain();
  check(writes(0)==2&&h.liveV2OutgoingSession()==0&&h.liveV2OutgoingUntil()==0,"only the current verified return releases the picture");
  h.release();Handler.drain();
 }
 private static void interruptedCoverReturn(){
  CoverHandoff h=start(false);poll(h,9,false);advance(700);
  long leg=h.liveV2Session();
  h.updateLiveV2(24,SystemClock.now,true,true,true,1,172,85,true,true,2,80,physical(true),leg,leg,leg,0,-1);
  int before=requests(h);
  advance(96);
  h.updateLiveV2(24,SystemClock.now,true,true,true,1,172,85,true,true,2,80,physical(true),0,0,0,0,-1);
  check(h.active()&&requests(h)==before+1&&h.liveV2Session()==0,"a missing return capture cannot block an interactive cover");
  h.release();Handler.drain();
  h=start(false);poll(h,9,false);advance(700);leg=h.liveV2Session();
  h.updateLiveV2(24,SystemClock.now,true,true,true,1,172,85,true,true,2,80,physical(true),leg,leg,leg,0,-1);
  tick(h,0,true,physical(true),0,0);
  check(h.liveV2Session()==0,"physical closure ends the pending return capture immediately");
  h.release();Handler.drain();
 }
 private static void heldWithDelayedIdentity(boolean resolves){
  CoverHandoff h=start(false);poll(h,7,false);advance(700);
  long session=h.liveV2Session(),original=h.liveV2CaptureAt();
  int before=requests(h);
  h.updateLiveV2(24,SystemClock.now,true,true,true,1,172,85,true,true,2,80,"",original,original,original,0,-1);
  check(requests(h)==before&&h.liveV2CaptureAt()==original,"unknown identity keeps the current presentation intact");
  advance(60);
  String source=resolves?physical(true):"";
  h.updateLiveV2(24,SystemClock.now,true,true,true,1,172,85,true,true,2,80,source,0,0,0,0,-1);
  check(requests(h)==before&&(h.liveV2CaptureAt()!=original)==resolves,"return capture starts only on a resolved source");
  advance(36);
  h.updateLiveV2(24,SystemClock.now,true,true,true,1,172,85,true,true,2,80,source,0,0,0,0,-1);
  check(h.liveV2Session()==0&&h.liveV2OutgoingSession()==session&&requests(h)==before+1,
      "late identity plus capture share a single 96 ms budget");
  h.release();Handler.drain();
 }
 private static void retryBounds(){
  CoverHandoff h=start(true);poll(h,165,true);Handler.drain();
  IDisplayManager.rejectClear=true;h.release();Handler.drain();advance(10001);
  check(h.trace().contains("ON_LEASE_TIMEOUT"),"persistent clear failure reaches the ON leases' own deadline");
  IDisplayManager.rejectClear=false;IDisplayManager.primaryState=IDisplayManager.secondaryState=2;
  DeviceStateManager.current=DeviceStateManager.base;h.selectLiveV2(false);h.selectLiveV2(true);
  input(h,7,false,true,true,false,false,2);Handler.drain();
  check(writes(2)==4,"expired tokens cannot obstruct the next startup");
 }
 private static void previewDisabled(){
  CoverHandoff h=start(false);input(h,8,false,true,true,false,false,2);Handler.drain();
  check(h.active()&&writes(2)==2&&events.contains("observe")&&!events.contains("read startup"),"preview-disabled motion keeps its own route");
  IDisplayManager.secondaryCommitted=1;
  input(h,85,false,true,true,false,false,2);check(h.active(),"saved angle waits while the peer has not committed ON");
  IDisplayManager.secondaryCommitted=2;
  input(h,85,false,true,true,false,false,2);check(h.innerActive(),"preview-disabled handoff uses the saved 85-degree threshold");
  IDisplayManager.swap=false;input(h,82,true,true,true,false,false,1);check(h.innerActive(),"native angle fallback preserves return hysteresis");
  input(h,81,true,true,true,false,false,1);check(h.active(),"native angle fallback reverses at 81 degrees");
  h.release();Handler.drain();
  h=start(true);input(h,166,true,true,true,false,false,1);Handler.drain();
  IDisplayManager.rejectClear=true;h.selectLiveV2(false);Handler.drain();long before=writes(0);
  IDisplayManager.rejectClear=false;advance(250);check(writes(0)==before+2,"failed clear retries after deselection");
 }
 // Capture, compositor commit and hinge polling have separate clocks. Replay
 // the two detailed alpha.24 strokes with the old capture-only request times.
 private static void startupCommitReplay(boolean inner,int captureMs,int oldSwitchMs,int commitMs){
  CoverHandoff h=capturing(inner);long session=h.liveV2Session();stageSource(h,inner);
  int base=inner?3:1;float angle=inner?166:4;
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=2;
  advance(captureMs);
  h.updateLiveV2(angle,SystemClock.now,true,true,inner,base,172,85,true,false,0,0,physical(inner),session,session,0,0,-1);
  advance(oldSwitchMs-captureMs);
  h.updateLiveV2(angle,SystemClock.now,true,true,inner,base,172,85,true,false,0,0,physical(inner),session,session,session-1,0,-1);
  check(requests(h)==0,"neither the early .24 request time nor a stale commit can switch primary");
  advance(commitMs-oldSwitchMs);
  settleStartup(h,angle,inner,session);
  if(commitMs<StaleHandoffGrace.MAX_AGE_MS){
   check(requests(h)==1&&(inner?h.active():h.innerActive()),"one swap after both power and the matching compositor commit");
  }else{
   check(requests(h)==0&&h.liveV2NativeLeg(),"late compositor callback cannot force a swap");
  }
  h.release();Handler.drain();
 }
 private static void unpoweredParent(boolean inner,boolean canAttach){
  CoverHandoff h=capturing(inner);long session=h.liveV2Session();stageSource(h,inner);
  float angle=inner?167:5;
  for(int n=0;n<3;n++){
   advance(20);h.updateLiveV2(angle,SystemClock.now,true,true,inner,inner?3:1,172,85,true,false,0,0,physical(inner),session,session,0,session,-1);
   check(requests(h)==0&&sourceRequests(h)==1,"sleeping secondary keeps the original primary and the same ON leases");
  }
  wakePeer();
  if(canAttach){
   settleStartup(h,angle,inner,session);
   check(requests(h)==1&&postureRequests(h)==2,"ready child and powered pair allow one physical exchange");
  }else{
   advance(LiveV2SourcePolicy.POWER_PREPARATION_MS);
   check(requests(h)==0&&writes(0)==2&&!h.active()&&!h.innerActive()&&h.liveV2NativeLeg(),"unavailable attachment releases the source posture and both leases");
  }
  h.release();Handler.drain();
 }
 // Only the GPU/root readiness values come from the external presenter. Model
 // independent source-state activation and a powered peer on the host.
 private static void presenterEvents(String file) throws Exception {
  CoverHandoff h=null;long recordSession=0,shellSession=0;int prior=0,folds=0;
  for(String line:java.nio.file.Files.readAllLines(java.nio.file.Paths.get(file))){
   String[] parts=line.split(" ");long recorded=Long.parseLong(parts[0]);
   boolean inner=parts[1].equals("1"),ready=parts[3].equals("1"),needsRoot=parts[4].equals("1");
   int elapsed=Integer.parseInt(parts[2]);
   if(recorded!=recordSession){
    if(h!=null){check(requests(h)==1&&postureRequests(h)==2,"preceding leg made exactly one exchange");h.release();Handler.drain();}
    h=capturing(inner);stageSource(h,inner);recordSession=recorded;shellSession=h.liveV2Session();prior=0;folds++;
   }
   advance(elapsed-prior);prior=elapsed;
   if(ready)IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=2;
   for(int i=0;i<3;i++){
    h.updateLiveV2(inner?166:4,SystemClock.now,true,true,inner,inner?3:1,172,85,true,false,0,0,
        physical(inner),shellSession,shellSession,ready?shellSession:0,needsRoot?shellSession:0,-1);
    Handler.drain();
   }
   check(requests(h)==(ready?1:0),"shell respected the independent parent/buffer commit at +"+elapsed);
   if(!ready)check(inner?h.innerActive():h.active(),"unready image keeps original primary selected");
  }
  check(folds==3&&h!=null&&requests(h)==1,"both directions and a sleeping parent traversed both compiled components");
  h.release();Handler.drain();
  System.out.println("LiveV2PresenterToHandoff: 3 cross-process timing replays passed");
 }
 private static void newProtocol(CoverHandoff h,boolean inner,long image,long root,long staged){
  h.updateLiveV2(inner?166:5,SystemClock.now,true,true,inner,inner?3:1,172,85,true,false,0,0,
      physical(inner),image,image,root,0,staged);
  Handler.drain();
 }
 private static CoverHandoff coldStart(boolean inner){
  CoverHandoff h=start(inner);
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  newProtocol(h,inner,0,0,0);
  check(h.liveV2Session()>0&&postureRequests(h)==0&&writes(2)==0,"observe the sleeping peer without first waking it");
  return h;
 }
 private static void coldRemap(boolean inner,int captureMs,int gpuMs,int offMs,int geometryMs){
  CoverHandoff h=coldStart(inner);long id=h.liveV2Session();
  advance(captureMs);newProtocol(h,inner,id,id,id-1);
  check(postureRequests(h)==0&&writes(2)==0,"a stale GPU acknowledgement or a root alone cannot start the swap");
  advance(gpuMs-captureMs);newProtocol(h,inner,id,0,id);
  check(requests(h)==1&&sourceRequests(h)==0&&DeviceStateManager.current==(inner?5:4)&&
      h.trace().contains("DIRECT_FROM_NATIVE")&&!events.contains("read startup"),
      "stage the outgoing GPU image offscreen and request only the native destination");
  check(writes(2)==0,"no power write targets the old logical pair");
  IDisplayManager.swap=inner;
  IDisplayManager.primaryState=IDisplayManager.primaryCommitted=IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  advance(offMs);
  check(writes(2)==0&&!h.trace().contains("BOTH_ON_CONFIRMED"),"paired OFF is still system-owned during remap");
  IDisplayManager.primaryState=IDisplayManager.primaryCommitted=2;IDisplayManager.staleRoles=true;
  advance(32);check(writes(2)==0,"torn post-swap geometry cannot acquire destination power");
  IDisplayManager.staleRoles=false;advance(geometryMs);advance(32);
  check(writes(2)==2&&!h.trace().contains("BOTH_ON_CONFIRMED"),"correct native D0 can request both panels while D1 is still off");
  IDisplayManager.secondaryState=2;advance(32);
  check(!h.trace().contains("BOTH_ON_CONFIRMED"),"the outgoing secondary must also commit ON");
  IDisplayManager.secondaryCommitted=2;advance(32);
  check(h.trace().contains("BOTH_ON_CONFIRMED")&&postureRequests(h)==1&&h.liveV2Session()==id,
      "both displays confirmed against their final native identities");
  h.release();Handler.drain();
  check(writes(0)==2,"both destination leases are released");
 }
 private static void coldInterruptions(boolean inner){
  for(String why:new String[]{"GPU timeout","physical closure","foreign posture","lock","disabled","mixed readback","capture failed"}){
   CoverHandoff h=coldStart(inner);long id=h.liveV2Session();advance(48);
   newProtocol(h,inner,id,0,0);
   switch(why){
    case "GPU timeout":advance(LiveV2SourcePolicy.POWER_PREPARATION_MS+1);break;
    case "physical closure":sample(h,0,SystemClock.now,0,inner,true);break;
    case "foreign posture":DeviceStateManager.current=7;newProtocol(h,inner,id,0,id);break;
    case "lock":sample(h,inner?166:5,SystemClock.now,1,inner,false);break;
    case "disabled":h.selectLiveV2(false);break;
    case "mixed readback":
     IDisplayManager.secondaryState=2;newProtocol(h,inner,id,0,id);advance(32);
     newProtocol(h,inner,id,0,id);advance(LiveV2SourcePolicy.POWER_PREPARATION_MS+1);break;
    case "capture failed":tick(h,inner?166:5,inner,physical(inner),id,0);break;
   }
   Handler.drain();
   check(h.liveV2Session()==0&&postureRequests(h)==0&&writes(2)==0,"abandon sleeping peer on "+why);
   h.release();Handler.drain();
  }
  CoverHandoff h=coldStart(inner);long id=h.liveV2Session();
  // The peer independently becomes lit between the worker observation and the reader decision.
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=2;
  newProtocol(h,inner,id,0,id);newProtocol(h,inner,id,0,id);
  check(sourceRequests(h)==1&&requests(h)==0&&writes(2)==2,"an already-woken pair uses powered startup");
  newProtocol(h,inner,id,0,id);
  check(requests(h)==0,"GPU alone is insufficient on the powered route");
  for(int i=0;i<3;i++)newProtocol(h,inner,id,id,id);
  check(requests(h)==1&&h.trace().contains("SOURCE_PAIR_PROTECTED"),"powered route still verifies both brightness requests and compositor readiness");
  h.release();Handler.drain();
  // The reverse race must also preserve a sleeping peer, even after a positive ON observation.
  h=start(inner);newProtocol(h,inner,0,0,0);id=h.liveV2Session();
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  newProtocol(h,inner,id,0,id);newProtocol(h,inner,id,0,id);
  check(postureRequests(h)==1&&sourceRequests(h)==0&&writes(2)==0&&h.trace().contains("DIRECT_FROM_NATIVE"),
      "an ON peer that fell asleep does not receive an intermediate wake");
  h.release();Handler.drain();

 }
 private static void directPresenterEvents(String file) throws Exception {
  CoverHandoff h=null;long recorded=0,id=0;int elapsed=0,folds=0;
  for(String line:java.nio.file.Files.readAllLines(java.nio.file.Paths.get(file))){
   String[] fields=line.split(" ");long next=Long.parseLong(fields[0]);
   boolean inner=fields[1].equals("1"),staged=fields[3].equals("1");
   if(next!=recorded){
    if(h!=null){h.release();Handler.drain();}
    h=coldStart(inner);id=h.liveV2Session();recorded=next;elapsed=0;folds++;
   }
   int at=Integer.parseInt(fields[2]);advance(at-elapsed);elapsed=at;
   newProtocol(h,inner,id,0,staged?id:0);
   check(postureRequests(h)==(staged?1:0)&&sourceRequests(h)==0&&writes(2)==0,
       "compiled presenter GPU sequence drives the shell directly at +"+at);
  }
  check(folds==2,"actual presenter exercised both sleeping-panel directions");
  h.release();Handler.drain();
  System.out.println("LiveV2PresenterToHandoff: 2 offscreen GPU timing replays passed");
 }
 private static void earlyPoll(CoverHandoff h,float angle,boolean currentInner,boolean preview,long captureDone){
  h.updateLiveV2(angle,SystemClock.now,true,true,currentInner,DeviceStateManager.base,172,85,preview,false,
      0,0,physical(currentInner),captureDone,0,sourceGlassCommitted?captureDone:0,0,-1);
  Handler.drain();
 }
 private static void parked(CoverHandoff h,float angle,boolean currentInner,int source,long token){
  h.updateLiveV2(angle,SystemClock.now,true,true,currentInner,DeviceStateManager.base,172,85,true,true,
      source,token,physical(currentInner),0,0,0,0,-1);
  Handler.drain();
 }
 // Replay the original protected-pair route with the alpha.39 comparison selected.
 private static CoverHandoff earlyStart(boolean inner,boolean preview){
  return earlyStart(inner,preview,false);
 }
 private static CoverHandoff earlyStart(boolean inner,boolean preview,boolean wakeAsPrimary){
  CoverHandoff h=start(inner);h.selectLiveV2(true,true,wakeAsPrimary);
  earlyPoll(h,inner?175:0,inner,preview,0);
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  earlyPoll(h,inner?169:5,inner,preview,0);
  check(postureRequests(h)==0&&(wakeAsPrimary&&preview?onlySourceHeld():writes(2)==2),
      "selected wake order at the first accepted hinge movement");
  return h;
 }
 private static void prewarm(CoverHandoff h,boolean inner,boolean preview){
  earlyPoll(h,inner?165:7,inner,preview,h.liveV2CaptureAt());
  check(DeviceStateManager.current==(inner?4:5),"first concurrent request retains the lit source");
 }
 private static void bothLit(){IDisplayManager.primaryState=IDisplayManager.secondaryState=
     IDisplayManager.primaryCommitted=IDisplayManager.secondaryCommitted=2;}
 private static void protectedRequest(CoverHandoff h,boolean inner,boolean preview){
  shieldCommitted=true;sourceGlassCommitted=true;bothLit();
  earlyPoll(h,inner?164:8,inner,preview,h.liveV2CaptureAt());
  advance(32);earlyPoll(h,inner?164:8,inner,preview,h.liveV2CaptureAt());
  check(DeviceStateManager.current==(inner?5:4)&&h.trace().contains("PROTECTED_EXCHANGE"),
      "opposite-primary request requires both physical writes and the selected source coverage");
 }
 // Source frame and transaction times from the alpha.39 Fold 8 flash ZIP.
 // The simulated display manager supplies power, mapping and resize independently.
 private static void wakeAsPrimaryReplay(boolean closing){
  CoverHandoff h=earlyStart(closing,true,true);
  long leg=h.liveV2CaptureAt();
  int firstWake=closing?84:81,firstFrameEvent=closing?99:115,lastFrameEvent=closing?100:118;
  advance(firstWake);newProtocol(h,closing,0,0,0);
  check(onlySourceHeld()&&postureRequests(h)==0,"leave the destination asleep through the previous build's first wake");
  advance(firstFrameEvent-firstWake);newProtocol(h,closing,closing?0:leg,leg-1,leg);
  check(onlySourceHeld()&&postureRequests(h)==0,"a stale animation commit or a staged still cannot request a wake");
  advance(lastFrameEvent-firstFrameEvent);newProtocol(h,closing,leg,leg,0);
  check(postureRequests(h)==1&&DeviceStateManager.current==(closing?5:4)&&onlySourceHeld()&&
      h.trace().contains("route=wake_as_primary peer=committed_OFF coverage=animated source"),
      "first and only posture request selects the actual destination with the outgoing glass committed");
  advance(32);
  check(onlySourceHeld()&&!events.contains("shield "+physical(closing)),"ACTIVE with the old D0 cannot prelight or cover the source");
  IDisplayManager.swap=closing;IDisplayManager.primaryState=IDisplayManager.primaryCommitted=1;
  IDisplayManager.staleRoles=true;advance(32);
  check(onlySourceHeld(),"OFF with the old physical IDs cannot transfer the source hold");
  IDisplayManager.staleRoles=false;IDisplayManager.secondaryCommitted=3;advance(32);
  check(onlySourceHeld(),"a dozing peer cannot receive an ON transfer");
  IDisplayManager.secondaryCommitted=1;IDisplayManager.primaryWidthDelta=24;advance(32);
  check(writes(2)==3&&IDisplayManager.calls.get(1).id==1&&IDisplayManager.calls.get(2).id==0&&
      h.trace().contains("PROTECTED_EXCHANGE_BOTH_OFF")&&!h.trace().contains("BOTH_ON_CONFIRMED"),
      "on the swapped OFF pair the departing D1 receives ON first, without waiting for native resize");
  IDisplayManager.primaryState=2;advance(32);
  check(writes(2)==3&&!h.trace().contains("BOTH_ON_CONFIRMED"),"partial power alone cannot confirm two ON panels");
  IDisplayManager.primaryCommitted=2;IDisplayManager.primaryWidthDelta=0;advance(32);
  check(writes(2)==3&&h.trace().contains("phase=destination_physical_mapping")&&!h.trace().contains("BOTH_ON_CONFIRMED"),
      "native resize does not repeat the physical lease or certify an unlit peer");
  bothLit();advance(32);earlyPoll(h,closing?104:35,!closing,true,0);
  check(h.trace().contains("BOTH_ON_CONFIRMED")&&h.trace().contains("DESTINATION_PRIMARY_DURING_MOTION")&&
      postureRequests(h)==1&&!h.trace().contains("FADE_SHIELD_SUBMITTED"),"continue the same animation on the native pair");
  earlyPoll(h,closing?0:175,!closing,true,0);nativeReturn(closing);LiveV2WindowReadiness.drawn=true;
  for(int i=0;i<8;i++)advance(32);
  check(writes(0)==2&&writes(1)==0&&postureRequests(h)==1&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),
      "the endpoint releases power after native draw without performing a second exchange");
  h.release();Handler.drain();
 }
 private static void destinationWakeFallbacks(boolean closing){
  CoverHandoff h=earlyStart(closing,true,true);long leg=h.liveV2CaptureAt();
  IDisplayManager.secondaryState=2;advance(32);newProtocol(h,closing,leg,leg,0);
  check(postureRequests(h)==0&&onlySourceHeld(),"an independently waking destination needs a committed power state");
  IDisplayManager.secondaryCommitted=2;advance(32);prewarm(h,closing,true);protectedRequest(h,closing,true);
  check(postureRequests(h)==2&&h.trace().contains("route=prewarmed")&&!h.trace().contains("route=wake_as_primary"),
      "a destination that woke independently takes the powered-pair route");
  h.release();Handler.drain();

  h=earlyStart(closing,true,true);leg=h.liveV2CaptureAt();
  IDisplayManager.afterSecondaryRead=LiveScreenV2HandoffTest::bothLit;
  newProtocol(h,closing,leg,leg,0);
  check(postureRequests(h)==0&&h.liveV2LegStart()==leg,"revalidate peer power at submission if it wakes after the poll");
  advance(32);prewarm(h,closing,true);protectedRequest(h,closing,true);
  check(h.trace().contains("route=prewarmed")&&postureRequests(h)==2,"race at submission resumes the warm path on the same leg");
  h.release();Handler.drain();

  h=earlyStart(closing,true,true);leg=h.liveV2CaptureAt();
  newProtocol(h,closing,leg,leg,0);IDisplayManager.swap=closing;
  IDisplayManager.afterNextOn=h::release;advance(32);
  check(writes(2)==2&&writes(0)==2&&h.liveV2Session()==0,"cancel after the D1 write releases both it and the original D0 token");
  bothLit();advance(200);
  check(writes(2)==2,"the canceled leg cannot acquire a second lease from a late ON callback");
  h.release();Handler.drain();

  h=earlyStart(closing,true,true);leg=h.liveV2CaptureAt();
  earlyPoll(h,closing?142:32,closing,true,0);advance(32);
  earlyPoll(h,closing?152:20,closing,true,leg);
  int count=postureRequests(h);
  check(h.liveV2LegStart()>leg&&DeviceStateManager.current==(closing?4:5)&&!h.trace().contains("route=wake_as_primary"),
      "reversal before commit adopts the native source and retires the old ticket");
  advance(32);earlyPoll(h,closing?157:14,closing,true,leg);
  check(postureRequests(h)==count,"a late commit from the canceled direction cannot switch back");
  h.release();Handler.drain();

  h=earlyStart(closing,true,true);leg=h.liveV2CaptureAt();
  parked(h,closing?151:19,closing,closing?1:2,992);
  check(h.liveV2Session()==0&&onlySourceHeld()&&postureRequests(h)==0,"settling on the original panel cancels a pending wake");
  h.release();Handler.drain();
  h=earlyStart(closing,true,true);earlyPoll(h,closing?0:175,closing,true,h.liveV2CaptureAt());
  check(h.liveV2Session()==0&&onlySourceHeld()&&postureRequests(h)==0,"fast endpoint before commit stays with Android");
  h.release();Handler.drain();
  h=earlyStart(closing,true,true);android.view.IWindowManager.locked=true;
  earlyPoll(h,closing?164:8,closing,true,h.liveV2CaptureAt());
  check(onlySourceHeld()&&postureRequests(h)==0,"a committed frame cannot authorize an exchange through keyguard");
  h.release();Handler.drain();
  h=earlyStart(closing,true,true);DeviceStateManager.current=99;
  earlyPoll(h,closing?164:8,closing,true,h.liveV2CaptureAt());
  check(onlySourceHeld()&&postureRequests(h)==0&&DeviceStateManager.current==99,"leave another client's posture in place");
  h.release();Handler.drain();
  h=earlyStart(closing,true,true);advance(StaleHandoffGrace.MAX_AGE_MS+1);
  earlyPoll(h,closing?164:8,closing,true,leg);
  check(h.liveV2Session()==0&&onlySourceHeld()&&postureRequests(h)==0,"expired hinge input cancels the pending direct wake");
  h.release();Handler.drain();
 }
 // Real relative timestamps from the four alpha.35 motion traces. The simulated OFF
 // is supplied independently from requests, compositor callbacks and brightness.
 private static void earlyFieldReplay(boolean closing,int oldRequest,int firstOff,int nextOn){
  CoverHandoff h=earlyStart(closing,true);long leg=h.liveV2LegStart();
  check(h.liveV2CaptureAt()==leg&&h.liveV2OriginSlot()==(closing?1:0),"capture the original native panel");
  sourceGlassCommitted=false;advance(oldRequest);prewarm(h,closing,true);
  check(!events.contains("shield "+physical(closing))&&postureRequests(h)==1,"old alpha.35 deadline cannot force the destination");
  advance(firstOff-oldRequest);IDisplayManager.secondaryState=2;advance(2);
  earlyPoll(h,closing?165:7,closing,true,leg);
  check(postureRequests(h)==1,"ON without committed power cannot promote");
  bothLit();shieldCommitted=false;advance(nextOn-firstOff);
  earlyPoll(h,closing?165:7,closing,true,leg);
  check(!events.contains("shield "+physical(closing))&&postureRequests(h)==1,"capture alone cannot promote or cover the animated source");
  protectedRequest(h,closing,true);long exchange=SystemClock.now;
  String trace=h.trace();int guard=trace.indexOf("PROTECTED_EXCHANGE"),request=trace.indexOf(closing?"REQUEST cover":"REQUEST inner");
  check(guard>0&&guard<request&&events.contains("hold "+physical(closing)+" before "+(closing?4:5)),"test both hardware-brightness calls before changing primary");
  IDisplayManager.primaryState=IDisplayManager.secondaryState=1;advance(26);
  check(h.trace().contains("PROTECTED_EXCHANGE_BOTH_OFF")&&!events.contains("shield closed"),
      "a forced paired-OFF remains a failure even with accepted writes and retains visual coverage");
  IDisplayManager.swap=closing;bothLit();advance(32);
  h.destinationDrawn(leg-1,exchange+1);h.destinationDrawn(leg,exchange-1);advance(32);
  check(!events.contains("shield "+physical(closing)),"stale leg and pre-exchange captures cannot add a still to the live layer");
  h.destinationDrawn(leg,exchange+1);advance(8);
  check(h.trace().contains("coverage=animated source")&&!h.trace().contains("FADE_SHIELD_SUBMITTED"),"a destination commit never removes or replaces the moving glass");
  advance(24);earlyPoll(h,closing?0:175,!closing,true,leg);
  if(closing)check(h.trace().contains("CLOSE_DELAY ARM"),"existing cover ownership can bridge the full-close signal");
  nativeReturn(closing);earlyPoll(h,closing?0:175,!closing,true,leg);
  for(int i=0;i<10;i++)advance(32);
  check(writes(0)==2&&writes(1)==0,"endpoint returns both leases without forcing an OFF");
  DeviceStateManager.current=DeviceStateManager.base=closing?1:3;
  // Same helper, next movement after the paired OFF. Android D0 still belongs
  // to the previous destination. Supply its new mapping only after an early request.
  int count=postureRequests(h);
  earlyPoll(h,closing?5:169,!closing,true,0);advance(32);
  prewarm(h,!closing,true);protectedRequest(h,!closing,true);
  check(postureRequests(h)==count+2,"the next fold must exchange physical primary during motion after paired OFF");
  IDisplayManager.swap=!closing;advance(32);
  long returnLeg=h.liveV2LegStart();
  earlyPoll(h,closing?84:82,closing,true,returnLeg);
  check(h.liveV2LegStart()==returnLeg&&DeviceStateManager.current==(closing?4:5)&&
      h.trace().contains("BOTH_ON_CONFIRMED session="+returnLeg+" primary="+physical(closing)),
      "the destination owns D0 by mid-fold on the second leg");
  int beforeEndpoint=postureRequests(h);
  earlyPoll(h,closing?175:0,closing,true,returnLeg);
  check(postureRequests(h)==beforeEndpoint,"finishing the second fold issues no new primary request");
  h.release();Handler.drain();
 }
 // Inject alpha.36's five endpoint timelines. The new controller has already
 // selected the destination in motion. The firmware readbacks below can still lag.
 private static void alpha36Endpoint(boolean closing,int firstOff,int firstNativeSize){
  CoverHandoff h=earlyStart(closing,true);prewarm(h,closing,true);protectedRequest(h,closing,true);
  long leg=h.liveV2LegStart();
  IDisplayManager.swap=closing;advance(32);earlyPoll(h,closing?75:103,!closing,true,leg);
  check(h.trace().contains("DESTINATION_PRIMARY_DURING_MOTION leg="+leg+" physical="+physical(!closing)),
      "report the observed destination mapping with the hinge still moving");
  int requestsAtMidstroke=postureRequests(h);
  IDisplayManager.swap=!closing;
  earlyPoll(h,closing?0:175,closing,true,leg);nativeReturn(closing);
  long endpoint=SystemClock.now;
  LiveV2WindowReadiness.drawn=true;
  for(int t=0;t<firstNativeSize;t++){
   if(firstOff>=0&&t==firstOff)IDisplayManager.primaryState=IDisplayManager.secondaryState=1;
   if(t==Math.max(0,firstNativeSize-16)){
    IDisplayManager.swap=closing;IDisplayManager.primaryState=IDisplayManager.primaryCommitted=2;
    IDisplayManager.primaryWidthDelta=-32; // Correct physical ID and aspect class, still the wrong viewport.
   }
   advance(1);
  }
  check(writes(0)==0&&LiveV2WindowReadiness.lastPhysical.isEmpty(),
      "old D0, OFF, or a partial resize cannot end the native return at +"+firstNativeSize);
  IDisplayManager.primaryWidthDelta=0;IDisplayManager.swap=closing;
  IDisplayManager.primaryState=IDisplayManager.primaryCommitted=2;
  for(int i=0;i<110;i++)advance(1);
  check(SystemClock.now-endpoint>=firstNativeSize+100,"the replay covered the stability interval");
  for(int i=0;i<64;i++)advance(1);
  check(writes(0)==2&&postureRequests(h)==requestsAtMidstroke&&
      h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE")&&!h.trace().contains("ENDPOINT_TAIL_TIMEOUT"),
      "same physical primary through endpoint, release after native size and draw at +"+firstNativeSize);
  h.release();Handler.drain();
 }
 private static void fastNativeReturn(boolean closing){
  CoverHandoff h=earlyStart(closing,true);sourceGlassCommitted=false;prewarm(h,closing,true);
  long leg=h.liveV2LegStart();int requests=postureRequests(h);
  shieldCommitted=false;bothLit();advance(32);earlyPoll(h,closing?120:43,closing,true,leg);
  advance(32);earlyPoll(h,closing?81:94,closing,true,leg);
  check(h.trace().contains("SOURCE_RELEASE_DURING_MOTION")&&DeviceStateManager.cancels==1&&postureRequests(h)==requests&&writes(0)==0,
      "when preparation is late the outgoing posture is released at midfold and existing power covers native return");
  advance(32);earlyPoll(h,closing?72:110,closing,true,leg);
  check(DeviceStateManager.cancels==1&&postureRequests(h)==requests&&h.liveV2Session()==leg,
      "pending native mapping cannot reacquire the outgoing posture or lose the animation leg");
  IDisplayManager.swap=closing;DeviceStateManager.base=DeviceStateManager.current=closing?1:3;
  advance(32);earlyPoll(h,closing?61:124,!closing,true,leg);
  check(h.liveV2Session()==leg&&h.exchangeAt()>leg&&writes(0)==0&&
      h.trace().contains("DESTINATION_PRIMARY_DURING_MOTION"),"resume native-sized rendering on the actual destination before endpoint");
  int afterNative=postureRequests(h);
  earlyPoll(h,closing?0:175,!closing,true,leg);
  check(postureRequests(h)==afterNative,"a timing fallback cannot schedule a deferred swap at the endpoint");
  h.release();Handler.drain();

  // A jump from the first motion sample directly to the endpoint cannot manufacture an early exchange.
  h=earlyStart(closing,true);prewarm(h,closing,true);requests=postureRequests(h);
  earlyPoll(h,closing?0:175,closing,true,h.liveV2LegStart());
  check(postureRequests(h)==requests&&writes(0)==0&&h.trace().contains("destinationD0DuringMotion=unobserved"),
      "a skipped endpoint sample keeps acquired tokens without issuing a last-frame exchange");
  IDisplayManager.swap=closing;DeviceStateManager.current=DeviceStateManager.base=closing?0:3;bothLit();
  for(int i=0;i<8;i++)advance(32);
  check(writes(0)==2&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),"prepared resources survive a fast endpoint until its native window is drawn");
  h.release();Handler.drain();
 }
 private static void earlyReturnBounds(boolean closing){
  CoverHandoff h=earlyStart(closing,true);prewarm(h,closing,true);protectedRequest(h,closing,true);
  long leg=h.liveV2LegStart();IDisplayManager.swap=closing;advance(32);earlyPoll(h,closing?25:147,!closing,true,leg);
  earlyPoll(h,closing?0:175,!closing,true,leg);nativeReturn(closing);
  IDisplayManager.primaryWidthDelta=-24;
  for(int i=0;i<650;i++)advance(1);
  check(writes(0)==0&&LiveV2WindowReadiness.lastPhysical.isEmpty()&&h.nativeReturnUntil()>SystemClock.now,
      "a stable but wrong-size D0 cannot reveal the old layout or tear down the prepared host");
  IDisplayManager.primaryWidthDelta=0;LiveV2WindowReadiness.drawn=false;
  for(int i=650;i<999;i++)advance(1);
  check(writes(0)==0&&permission.test(closing?202:101)&&!permission.test(closing?101:202),
      "the remaining brightness hold applies only to the destination while its window is pending");
  advance(1);
  check(writes(0)==2&&h.nativeReturnUntil()==0&&h.trace().contains("ENDPOINT_TAIL_TIMEOUT"),
      "native return without a drawn window releases and expires on both directions at one second");
  h.release();Handler.drain();
 }
 private static void alpha36HeldOpen(){
  CoverHandoff h=earlyStart(false,true);prewarm(h,false,true);protectedRequest(h,false,true);
  long opened=h.liveV2LegStart();IDisplayManager.swap=false;DeviceStateManager.base=3;
  advance(32);earlyPoll(h,103,true,true,opened);advance(32);earlyPoll(h,147,true,true,opened);
  for(int i=0;i<7;i++){advance(100);earlyPoll(h,147,true,true,opened);}
  parked(h,147,true,1,701);int requests=postureRequests(h);
  check(!h.liveV2NativeLeg()&&h.liveV2Session()==0&&DeviceStateManager.current==3&&writes(0)==0,
      "700 ms hold at 147 degrees returns the existing inner primary with its readiness tail");
  for(int i=0;i<7;i++)advance(32);
  advance(32);parked(h,98,true,1,701);
  check(postureRequests(h)==requests&&writes(0)==2,"held choice stays stable while awaiting movement across 90 degrees");
  advance(32);earlyPoll(h,86,true,true,0);
  long closing=h.liveV2LegStart();
  check(closing>opened&&h.liveV2OriginSlot()==1,"crossing back below 90 degrees starts a new closing leg before full closure");
  earlyPoll(h,82,true,true,closing);advance(32);earlyPoll(h,76,true,true,closing);
  IDisplayManager.swap=true;advance(32);earlyPoll(h,58,false,true,closing);
  check(h.active()&&postureRequests(h)==requests+2&&h.trace().contains("DESTINATION_PRIMARY_DURING_MOTION leg="+closing),
      "the return from the held opening exchanges to cover during continued movement");
  h.release();Handler.drain();
 }
 private static void earlyFailures(boolean inner){
  // The secondary can start waking between the two Samsung token writes. It may
  // join the existing primary at that point, but must commit ON before any exchange.
  CoverHandoff waking=start(inner);waking.selectLiveV2(true,true,true);
  earlyPoll(waking,inner?175:0,inner,false,0);
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  IDisplayManager.afterFirstOn=()->IDisplayManager.secondaryState=2;
  earlyPoll(waking,inner?169:5,inner,false,0);
  prewarm(waking,inner,false);
  check(postureRequests(waking)==1&&writes(2)==2&&writes(0)==0,"pending wake keeps both tokens on the same primary");
  advance(48);earlyPoll(waking,inner?165:7,inner,false,0);
  check(!waking.trace().contains("PROTECTED_EXCHANGE"),"an uncommitted panel wake cannot exchange D0");
  bothLit();protectedRequest(waking,inner,false);
  waking.release();Handler.drain();

  for(int failure=0;failure<7;failure++){
   CoverHandoff h=earlyStart(inner,false);prewarm(h,inner,false);bothLit();
   if(failure==0)fail=true;
   if(failure==1)rejectPrime=true;
   if(failure==2)rejectShield=true;
   if(failure==3)pending=true;
   if(failure==4)shieldCommitted=false;
   if(failure==5)android.view.IWindowManager.locked=true;
   if(failure==6)DeviceStateManager.current=99;
   advance(32);earlyPoll(h,inner?157:18,inner,false,0);
   advance(2600);earlyPoll(h,inner?148:25,inner,false,0);
   check(postureRequests(h)==1&&h.liveV2Session()==0&&writes(0)==2,"no blind promotion on protected startup failure "+failure);
   h.release();Handler.drain();
  }
  CoverHandoff h=start(inner);h.selectLiveV2(true,true,true);IDisplayManager.duplicate=true;
  earlyPoll(h,inner?169:5,inner,true,0);advance(400);earlyPoll(h,inner?160:10,inner,true,0);
  check(writes(2)==0&&postureRequests(h)==0,"unknown or duplicate hardware never authorizes a switch");
  h=start(inner);h.selectLiveV2(true,true,true);DeviceStateManager.current=99;
  earlyPoll(h,inner?169:5,inner,true,0);advance(32);earlyPoll(h,inner?160:10,inner,true,0);
  check(writes(2)==0&&postureRequests(h)==0,"foreign posture untouched");
  h=earlyStart(inner,false);prewarm(h,inner,false);protectedRequest(h,inner,false);
  advance(700);check(events.contains("shield closed")&&h.trace().contains("destination frame deadline"),"missing draw acknowledgement cannot strand an image");
  check(!h.trace().contains("PROTECTED_EXCHANGE_BOTH_OFF"),"missing frame is not a paired-OFF sample");
  input(h,80,!inner,true,false,false,false,0);Handler.drain();
  check(!h.innerActive()&&!h.active()&&writes(0)==2,"lock or disable releases every existing lease");
 }
 private static void earlyReversalAndHold(){
  CoverHandoff h=earlyStart(false,true);prewarm(h,false,true);protectedRequest(h,false,true);
  long original=h.liveV2Session();IDisplayManager.swap=false;DeviceStateManager.base=3;
  advance(50);earlyPoll(h,94,true,true,0);advance(30);earlyPoll(h,93,true,true,0);
  check(h.liveV2LegStart()==original,"jitter does not start a new guard");
  advance(30);earlyPoll(h,88,true,true,0);long reverse=h.liveV2LegStart();
  check(original==h.liveV2Session()&&reverse>original&&h.liveV2OutgoingPhysical().equals(physical(true))&&writes(0)==0,
      "reversal renews protection on the new physical source without dropping both leases");
  earlyPoll(h,85,true,true,reverse);advance(32);earlyPoll(h,81,true,true,reverse);
  check(h.active()&&events.contains("hold "+physical(true)+" before 4"),"reversal exchanges only after its own new protection");
  IDisplayManager.swap=true;advance(32);parked(h,14,false,2,441);int count=postureRequests(h);
  advance(80);parked(h,14,false,2,441);
  check(h.liveV2Session()==0&&h.active()&&postureRequests(h)==count,"a settled cover is held only once");
  earlyPoll(h,0,false,true,0);h.release();Handler.drain();

  h=start(true);h.selectLiveV2(true,true,true);
  earlyPoll(h,85,true,false,0);advance(32);earlyPoll(h,84,true,false,0);
  check(postureRequests(h)==0,"startup halfway through a fold awaits direction");
  advance(32);earlyPoll(h,77,true,false,0);earlyPoll(h,74,true,false,0);
  advance(StaleHandoffGrace.MAX_AGE_MS+1);earlyPoll(h,72,true,false,0);
  check(h.liveV2Session()==0&&writes(0)==2&&postureRequests(h)==1,"stale input cannot promote or renew");

  h=earlyStart(true,true);prewarm(h,true,true);DeviceStateManager.callback.onRequestCanceled(DeviceStateManager.request);advance(1);
  check(h.liveV2Session()==0&&writes(0)==2,"unexpected source cancellation revokes the preparation");

  h=start(false);h.selectLiveV2(true,true,true);earlyPoll(h,0,false,true,0);
  IDisplayManager.swap=false;DeviceStateManager.base=DeviceStateManager.current=3;advance(32);earlyPoll(h,64,true,true,0);
  check(h.innerActive()&&h.liveV2OriginSlot()==0&&h.liveV2CaptureAt()==0&&!events.contains("read startup"),
      "Android already moved D0; do not switch it back to manufacture a protected exchange");
  h.release();Handler.drain();
 }
 private static void earlyLongFold(boolean inner,boolean preview){
  CoverHandoff h=earlyStart(inner,preview);prewarm(h,inner,preview);protectedRequest(h,inner,preview);
  IDisplayManager.swap=inner;bothLit();
  for(int i=0;i<25;i++){advance(100);earlyPoll(h,inner?110-i*3:30+i*3,!inner,preview,0);}
  advance(100);earlyPoll(h,inner?7:168,!inner,preview,0);advance(32);
  check(h.trace().contains("ENDPOINT_BRIGHTNESS_ARMED"),"long fold refreshes actual brightness on the endpoint approach");
  check(h.trace().contains("ENDPOINT_FADE_SHIELD_SUBMITTED")==!preview&&events.contains("shield "+physical(!inner))==!preview,
      "static endpoint coverage is confined to the non-animated option in both directions");
  int closed=java.util.Collections.frequency(events,"shield closed");
  earlyPoll(h,inner?0:175,!inner,preview,0);Handler.drain();
  check(!permission.test(inner?101:202),"native return immediately excludes the outgoing physical panel");
  check(java.util.Collections.frequency(events,"shield closed")==closed,"native return retains the endpoint image during layout");
  nativeReturn(inner);LiveV2WindowReadiness.drawn=true;
  for(int i=0;i<7;i++)advance(32);
  check(java.util.Collections.frequency(events,"shield closed")==closed+(preview?0:1)&&writes(0)==2&&h.trace().contains("ENDPOINT_NATIVE_DRAWN_STABLE"),
      "drawn native endpoint releases both Samsung ON leases and any static coverage");
  h.release();Handler.drain();
 }
 // Alpha.37's last open and close. The shutter, renderer commit, brightness,
 // remap and destination commit are independently delivered.
 private static void alpha37MovingBackdrop(boolean closing){
  CoverHandoff h=earlyStart(closing,true);
  long leg=h.liveV2LegStart(),ticket=h.liveV2CaptureAt();
  int firstGlass=closing?35:16,shutter=closing?74:55;
  int oldShield=closing?590:613,exchange=closing?668:653,off=closing?760:705,on=closing?816:760;
  int release=closing?977:931;
  sourceGlassCommitted=false;pending=true;
  advance(firstGlass);prewarm(h,closing,true);
  bothLit();advance(shutter-firstGlass);
  earlyPoll(h,closing?158:12,closing,true,ticket); // capture completed, prior to compositor acknowledgement
  check(postureRequests(h)==1,"a completed capture alone cannot move the source");
  sourceGlassCommitted=true;
  advance(oldShield-shutter);earlyPoll(h,closing?112:50,closing,true,ticket-1);
  check(postureRequests(h)==1,"another capture ticket cannot authorize the exchange");
  pending=false;earlyPoll(h,closing?112:50,closing,true,ticket);
  advance(exchange-oldShield);earlyPoll(h,closing?111:53,closing,true,ticket);
  check(postureRequests(h)==2&&!events.contains("shield "+physical(closing)),
      "early exchange never places a still above the moving outgoing glass");
  IDisplayManager.primaryState=IDisplayManager.secondaryState=1;advance(off-exchange);
  IDisplayManager.swap=closing;bothLit();advance(on-off);
  earlyPoll(h,closing?107:60,!closing,true,ticket);
  advance(release-on);h.destinationDrawn(leg,SystemClock.now);Handler.drain();
  check(!h.trace().contains("FADE_SHIELD_SUBMITTED")&&h.trace().contains("DESTINATION_PRIMARY_DURING_MOTION"),
      "through the recorded "+(release-oldShield)+" ms shield interval only the native destination takes over");
  h.release();Handler.drain();
 }
 private static void changeOutgoingModeWhilePreparing(boolean closing){
  CoverHandoff h=earlyStart(closing,false);
  long firstLeg=h.liveV2LegStart();
  prewarm(h,closing,false);bothLit();shieldCommitted=false;
  advance(32);earlyPoll(h,closing?162:12,closing,false,0);
  check(events.contains("shield "+physical(closing)),"non-animated preparation can submit its still");
  advance(16);sourceGlassCommitted=false;
  earlyPoll(h,closing?161:13,closing,true,firstLeg);
  long newLeg=h.liveV2LegStart(),ticket=h.liveV2CaptureAt();
  check(newLeg>firstLeg&&ticket>=newLeg&&events.contains("shield closed"),
      "enabling outgoing animation revokes the old still and issues a fresh capture");
  int requests=postureRequests(h),shields=java.util.Collections.frequency(events,"shield "+physical(closing));
  advance(32);earlyPoll(h,closing?160:14,closing,true,firstLeg);
  check(postureRequests(h)==requests,"a result from the disabled animation cannot authorize the new leg");
  sourceGlassCommitted=true;
  for(int i=0;i<4;i++){advance(32);earlyPoll(h,closing?159:15,closing,true,ticket);}
  check(h.trace().contains("coverage=animated source")&&
      java.util.Collections.frequency(events,"shield "+physical(closing))==shields,
      "the new animated leg uses its own moving glass through exchange");
  h.release();Handler.drain();
 }
 public static class PhysicalPosture {
  private final int property;
  PhysicalPosture(int value){property=value;}
  public boolean hasProperty(int value){return value==property;}
 }
 private static void immediatePhysicalDeparture(){
  check(ClosureDeviceState.primarySlot(new PhysicalPosture(11),3)==0&&ClosureDeviceState.primarySlot(new PhysicalPosture(12),1)==1,
      "firmware-declared primary property takes precedence over model-specific posture IDs");
  check(ClosureDeviceState.primarySlot(new PhysicalPosture(0),2)==-1,"unknown base role preserves existing primary");
  ClosureDeviceState observer=new ClosureDeviceState();
  PhysicalHingeGate gate=new PhysicalHingeGate();
  DeviceStateManager.base=DeviceStateManager.current=0;
  long start=SystemClock.now;
  check(observer.refresh(start,0,start,172,2,true)==0,"cached physical base starts closed");
  SystemClock.now+=16;DeviceStateManager.base=1;
  check(observer.refresh(SystemClock.now,2,SystemClock.now,172,2,true)==0,"closed jitter retains the heartbeat");
  SystemClock.now+=16;
  check(observer.refresh(SystemClock.now,4,SystemClock.now,172,2,true)==1&&observer.sampledAt()==SystemClock.now,
      "first valid opening checks the physical base ahead of the 100 ms tick");
  DeviceStateManager.base=0;
  for(int raw:new int[]{3,4,3,4}){
   SystemClock.now+=4;
   check(observer.refresh(SystemClock.now,raw,SystemClock.now,172,2,true)==1,"jitter near the opening threshold does not force another read");
  }
  SystemClock.now+=100;
  int base=observer.refresh(SystemClock.now,4,SystemClock.now,172,2,true);
  check(gate.filter(4,SystemClock.now,base,observer.sampledAt(),SystemClock.now)==0,"a physically closed fold vetoes an optimistic hinge reading");
 }
 // On alpha.43 opening went 5 -> 3 -> 4 with both OFF at the remap.
 // The closing base remained OPENED all the way to the physical CLOSED event.
 private static void nativePostureReplay(boolean closing){
  CoverHandoff h=start(closing);
  h.selectLiveV2(true,true,true,true);
  earlyPoll(h,closing?175:0,closing,true,0);
  IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  earlyPoll(h,closing?167:4,closing,true,0);
  long leg=h.liveV2CaptureAt();
  advance(95);
  earlyPoll(h,closing?147:19,closing,true,leg);
  check(leg>0&&postureRequests(h)==0,"an outgoing commit alone cannot wake or swap the peer");
  h.peerFrameReady(leg-1,leg-1);
  earlyPoll(h,closing?147:19,closing,true,leg);
  check(postureRequests(h)==0,"a previous peer frame cannot authorize concurrent entry");
  h.peerFrameReady(leg,0);
  earlyPoll(h,closing?147:19,closing,true,leg);
  int originState=closing?4:5;
  check(postureRequests(h)==1&&DeviceStateManager.current==originState,"a queued buffer wakes the sleeping peer while keeping the departing D0");
  check(writes(2)==2,"obtain two ON leases on the original mapping");
  DeviceStateRequest initial=DeviceStateManager.request;
  DeviceStateRequest.Callback oldCallback=DeviceStateManager.callback;
  advance(600);earlyPoll(h,closing?123:60,closing,true,leg);
  advance(600);earlyPoll(h,closing?87:82,closing,true,leg);
  check(h.panelMappingUntil(leg)>SystemClock.now&&h.startupFrameUntil(leg)<=SystemClock.now&&
      h.panelMappingUntil(leg-1)==0,"slow fold accepts current display callbacks after startup image authority expires");
  if(!closing)DeviceStateManager.base=3;
  float cross=closing?81:92;
  IDisplayManager.secondaryState=2;
  advance(35);earlyPoll(h,cross,closing,true,leg);
  check(DeviceStateManager.current==originState&&postureRequests(h)==1&&DeviceStateManager.cancels==0,
      "hold both-screen source state while peer ON is awaiting commit");
  bothLit();advance(140);
  earlyPoll(h,cross,closing,true,leg);
  check(postureRequests(h)==1,"both panels can be ON while the queued peer image still awaits composition");
  h.peerFrameReady(leg,leg-1);earlyPoll(h,cross,closing,true,leg);
  check(postureRequests(h)==1,"a stale peer commit cannot authorize a fresh queued image");
  h.peerFrameReady(leg,leg);
  earlyPoll(h,cross,closing,true,leg-1);
  check(postureRequests(h)==1,"old outgoing surface ticket cannot switch a ready pair");
  h.peerFrameReady(0,0);earlyPoll(h,cross,closing,true,leg);
  check(postureRequests(h)==1,"a withdrawn incoming buffer cannot authorize a transfer");
  h.peerFrameReady(leg,leg);
  // The power observer can run independently of the next hinge reply.
  IDisplayManager.primaryWidthDelta=1;
  advance(36);earlyPoll(h,cross,closing,true,leg);
  check(postureRequests(h)==1,"reject a resized source even with both panels ON");
  IDisplayManager.primaryWidthDelta=0;
  advance(36);earlyPoll(h,cross,closing,true,leg);
  check(DeviceStateManager.cancels==0&&postureRequests(h)==2&&h.exchangeAt()>0&&
      DeviceStateManager.current==(closing?5:4)&&writes(0)==0,"replace the owned concurrent posture directly with both ON leases intact");
  check(h.trace().contains("replacingOwned=true")&&h.trace().contains("CONCURRENT_PRIMARY_TRANSFER"),"record direct replacement");
  oldCallback.onRequestCanceled(initial);
  advance(36);earlyPoll(h,closing?71:100,closing,true,leg);
  check(postureRequests(h)==2&&h.liveV2LegStart()==leg,"retired source callback and old D0 cannot undo a pending remap");
  check(writes(2)==2,"pending request cannot rebind power before the physical IDs move");
  // Keep the previous layout sizes while the IDs have already swapped.
  IDisplayManager.staleRoles=true;
  IDisplayManager.primaryState=IDisplayManager.primaryCommitted=IDisplayManager.secondaryState=IDisplayManager.secondaryCommitted=1;
  advance(32);
  check(writes(2)==4&&writes(0)==0&&IDisplayManager.calls.get(2).id==1&&IDisplayManager.calls.get(3).id==0,
      "rebind the two existing ON leases to departing D1 first while both are OFF with old dimensions");
  advance(32);
  check(writes(2)==4,"one successful rebind per exchange");
  IDisplayManager.swap=closing;IDisplayManager.staleRoles=false;bothLit();
  advance(40);earlyPoll(h,closing?60:108,!closing,true,leg);
  check(postureRequests(h)==2&&h.trace().contains("DESTINATION_PRIMARY_DURING_MOTION"),"accept native destination before endpoint in either direction");
  LiveV2WindowReadiness.drawn=false;
  h.destinationDrawn(leg,h.exchangeAt()-1);
  h.destinationDrawn(leg,SystemClock.now);
  check(h.nativeFrameReady()==0,"retain preview through stale frame or unready foreground");
  LiveV2WindowReadiness.drawn=true;advance(70);h.destinationDrawn(leg,SystemClock.now);
  check(h.nativeFrameReady()==leg,"native window and this leg's glass allow preview to retire");
  earlyPoll(h,closing?0:175,!closing,true,leg);
  check(h.liveV2Session()==0&&h.endpointPreviewLeg()==(closing?-leg:leg)&&h.panelMappingUntil(leg)>SystemClock.now,
      "native readiness and mapping remain leg-specific at the endpoint");
  if(closing){
   check(DeviceStateManager.cancels==0&&h.active(),"do not bounce back to inner before Samsung reports CLOSED");
   DeviceStateManager.base=0;earlyPoll(h,0,false,true,0);
  }
  advance(1050);
  check(h.endpointPreviewLeg()==0&&h.panelMappingUntil(leg)==0&&DeviceStateManager.cancels==1,
      "release posture once and expire final mapping authority");
  h.release();Handler.drain();
 }
 private static void lateClosedBase(boolean callbackArrives){
  CoverHandoff h=start(true);
  h.selectLiveV2(true,true,true,true);
  earlyPoll(h,175,true,true,0);earlyPoll(h,167,true,true,0);
  long leg=h.liveV2CaptureAt();h.peerFrameReady(leg,leg);
  earlyPoll(h,147,true,true,leg);bothLit();
  // Without the outgoing commit, even a near-closed pair cannot be forced across.
  advance(36);earlyPoll(h,55,true,true,0);
  advance(36);earlyPoll(h,3,true,true,0);
  check(DeviceStateManager.current==4,"unprepared source stays primary through near-close");
  advance(20);earlyPoll(h,0,true,true,leg);
  check(DeviceStateManager.current==4&&DeviceStateManager.cancels==0&&h.endpointPreviewLeg()==-leg,
      "early hinge zero with an unprepared source retains bounded endpoint coverage");
  advance(20);
  if(callbackArrives){DeviceStateManager.base=0;earlyPoll(h,0,true,true,0);}else advance(1000);
  check(DeviceStateManager.cancels==1&&!h.innerActive()&&!h.active(),"CLOSED or deadline releases the exact source request");
  check(postureRequests(h)==1,"first transfer is never initiated at closure");
  h.release();Handler.drain();
 }
 private static void concurrentTransferInterruption(boolean reject){
  CoverHandoff h=start(true);h.selectLiveV2(true,true,true,true);
  earlyPoll(h,175,true,true,0);earlyPoll(h,165,true,true,0);
  long leg=h.liveV2CaptureAt();h.peerFrameReady(leg,leg);
  earlyPoll(h,145,true,true,leg);advance(150);
  DeviceStateManager.rejectNextRequest=reject;
  earlyPoll(h,78,true,true,leg);
  if(reject){
   check(!h.active()&&!h.innerActive()&&h.liveV2Session()==0,"request rejection returns control to the native posture");
   int attempts=postureRequests(h);advance(64);earlyPoll(h,70,true,true,leg);
   check(postureRequests(h)==attempts&&writes(0)==2,"a rejected exchange cannot retry this leg or leak the two tokens");
  }else{
   IDisplayManager.swap=true;
   long writesBefore=writes(2);
   IDisplayManager.afterNextOn=()->h.release();
   advance(32);advance(32);
   check(writes(2)==writesBefore+1&&writes(0)==2&&h.panelMappingUntil(leg)==0,
       "loss of ownership between remap writes cancels the second write and clears both tokens");
  }
  h.release();Handler.drain();
 }
 private static void reverseDuringConcurrentTransfer(){
  CoverHandoff h=start(true);h.selectLiveV2(true,true,true,true);
  earlyPoll(h,175,true,true,0);earlyPoll(h,167,true,true,0);
  long closing=h.liveV2CaptureAt();h.peerFrameReady(closing,closing);
  earlyPoll(h,140,true,true,closing);advance(128);earlyPoll(h,80,true,true,closing);
  check(h.active()&&postureRequests(h)==2,"close submitted before reversal while physical D0 is still inner");
  advance(32);earlyPoll(h,87,true,true,closing);
  long opening=h.liveV2LegStart();
  check(opening>closing&&h.liveV2CaptureAt()==0&&h.panelMappingUntil(closing)==0,"reversal invalidates the closing ticket");
  IDisplayManager.swap=true;advance(32);earlyPoll(h,91,false,true,closing);
  long coverTicket=h.liveV2CaptureAt();
  check(coverTicket>opening&&postureRequests(h)==2,"wait for a new cover shutter when its D0 arrives after reversal");
  advance(64);earlyPoll(h,98,false,true,coverTicket);
  check(postureRequests(h)==2,"old peer buffer cannot switch the reversed leg");
  h.peerFrameReady(coverTicket,coverTicket);advance(64);earlyPoll(h,105,false,true,coverTicket);
  check(h.innerActive()&&postureRequests(h)==3&&DeviceStateManager.cancels==0&&writes(0)==0,
      "reverse from the newly prepared cover without an intermediate native cancellation");
  h.release();Handler.drain();
 }
 private static void nativePostureReversal(){
  CoverHandoff h=start(false);h.selectLiveV2(true,true,true,true);
  earlyPoll(h,0,false,true,0);advance(16);earlyPoll(h,5,false,true,0);
  long original=h.liveV2CaptureAt();h.peerFrameReady(original,original);
  advance(16);earlyPoll(h,45,false,true,original);
  advance(16);earlyPoll(h,30,false,true,original);
  check(h.liveV2LegStart()>original&&postureRequests(h)==1,"reversal on current D0 issues no opposite request");
  h.peerFrameReady(original,original);earlyPoll(h,36,false,true,original);
  sample(h,39,SystemClock.now,1,false,false);Handler.drain();
  check(h.liveV2Session()==0&&!h.active()&&!h.innerActive()&&DeviceStateManager.current==DeviceStateManager.base&&h.endpointPreviewLeg()==0,"unavailable host revokes the stroke and power request");
  h.release();Handler.drain();
 }
 public static void main(String[] args) throws Exception {
  if(args.length==0||args.length==1&&args[0].equals("--follow-native")){
   nativePostureReplay(false);nativePostureReplay(true);concurrentTransferInterruption(false);concurrentTransferInterruption(true);reverseDuringConcurrentTransfer();nativePostureReversal();lateClosedBase(false);lateClosedBase(true);
   if(args.length==1){
    System.out.println("Concurrent handoff: "+checks+" checks passed (simulated Android)");
    return;
   }
  }
  if(args.length==1&&args[0].equals("--wake-as-primary")){
   for(boolean closing:new boolean[]{false,true}){wakeAsPrimaryReplay(closing);destinationWakeFallbacks(closing);}
   System.out.println("Wake as primary: "+checks+" opening, closing and interruption checks passed (simulated Android)");return;
  }
  if(args.length==1&&args[0].equals("--alpha37")){alpha37MovingBackdrop(false);alpha37MovingBackdrop(true);return;}
  if(args.length==2&&args[0].equals("--direct")){directPresenterEvents(args[1]);return;}
  if(args.length==1){presenterEvents(args[0]);return;}
  for(boolean closing:new boolean[]{false,true}){wakeAsPrimaryReplay(closing);destinationWakeFallbacks(closing);}
  alpha37MovingBackdrop(false);alpha37MovingBackdrop(true);
  changeOutgoingModeWhilePreparing(false);changeOutgoingModeWhilePreparing(true);
  earlyFieldReplay(false,97,159,185);earlyFieldReplay(true,39,88,156);
  earlyFieldReplay(false,39,111,139);earlyFieldReplay(true,86,132,187);
  alpha36Endpoint(true,-1,25);alpha36Endpoint(false,436,497);alpha36Endpoint(true,389,469);
  alpha36Endpoint(true,26,140);alpha36Endpoint(false,386,442);
  fastNativeReturn(false);fastNativeReturn(true);alpha36HeldOpen();earlyReturnBounds(false);earlyReturnBounds(true);
  earlyFailures(false);earlyFailures(true);earlyReversalAndHold();
  for(boolean closing:new boolean[]{false,true})for(boolean animated:new boolean[]{false,true})earlyLongFold(closing,animated);
  immediatePhysicalDeparture();
  coldRemap(false,48,66,27,52);coldRemap(true,85,263,30,29);
  coldInterruptions(false);coldInterruptions(true);
  startupCommitReplay(false,48,50,147);
  startupCommitReplay(true,63,75,364);
  startupCommitReplay(true,63,75,501);
  startupCommitReplay(false,48,50,2601);
  startupCommitReplay(true,63,75,88);
  for(boolean inner:new boolean[]{false,true}){unpoweredParent(inner,true);unpoweredParent(inner,false);}
  crossing(false);crossing(true);endpointReadiness();innerTimingReplay();
  remapPowerReplay(true,54,55,107,189);remapPowerReplay(false,29,43,78,132);endpointBeforePowerLease();
  sourceProtectionLoss(false);sourceProtectionLoss(true);
  poweredSourceAcquisition(false);poweredSourceAcquisition(true);
  settleDuringPreparation(false);settleDuringPreparation(true);
  handsetReplay(false,18,803);handsetReplay(false,9,757);handsetReplay(true,137,862);
  expiredLeg(false,true);expiredLeg(true,false);
  startupFailures(false);startupFailures(true);interruptions();lateInputAndCancellation();heldReturn();retryBounds();previewDisabled();
  replayHeldSwap(false);replayHeldSwap(true);interruptedCoverReturn();heldWithDelayedIdentity(false);heldWithDelayedIdentity(true);
  System.out.println("LiveScreenV2HandoffTest: "+checks+" movement, startup ordering, endpoint and cleanup checks passed (simulated Android)");
 }
}
