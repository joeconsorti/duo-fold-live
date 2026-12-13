package org.duofold.live.experimental.b8;

import android.os.SystemClock;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Real controller: frozen outgoing + live incoming effect; no destination snapshot. */
public final class LiveIncomingControllerTest {
 private static Method tick;
 private static int source,checks;
 private static boolean liveOutgoing;
 private static boolean clientReports=true;
 private static boolean ready,sourceCommitted,incomingCommitted,paused,unwind;
 private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
 private static LiveB8Controller begin(int origin,int kind)throws Exception{
  LiveB8Controller old=LiveB8ControllerTest.fresh();old.close();tick.invoke(old);
  clientReports=true;source=origin;ready=sourceCommitted=incomingCommitted=paused=unwind=true;
  LiveB8Scene.mapping=LiveB8Scene.removal=LiveB8Scene.preparationAllowed=true;
  LiveB8Task.sourceChanged=false;LiveB8Task.home=kind==1;LiveB8Task.workspace=kind==2;
  LiveB8Power.panel=origin;LiveB8Power.base=LiveB8Power.current=origin==1?3:1;
  LiveB8Controller c=LiveB8ControllerTest.directController();c.liveMode(true,liveOutgoing);return c;
 }
 private static void step(LiveB8Controller c,float angle)throws Exception{step(c,angle,0);}
 private static void step(LiveB8Controller c,float angle,int earlyDirection)throws Exception{
  SystemClock.now+=25;c.update(true,angle,SystemClock.now,172,85,earlyDirection,earlyDirection==1?0f:178f);
  // Incoming commits refresh continuously, without any destination snapshot ack.
  boolean imageOnPrimary=LiveB8Power.panel==source;
  boolean committed=imageOnPrimary?sourceCommitted:incomingCommitted;
  String primary=LiveB8Power.physicalFor(LiveB8Power.panel);
  if(clientReports)c.presentation(c.sceneSession(),sourceCommitted,committed?primary:"",
    committed?SystemClock.now:0,paused,true,committed,c.sceneRevision(),SystemClock.now);
  c.captured(c.sceneSession(),"",-1);
  if(ready)c.primaryReady(c.sceneSession(),c.primaryCheck(),c.primaryCheckPhysical(),SystemClock.now);
  if(unwind&&committed&&c.pauseReturnAt()>0&&SystemClock.now-c.pauseReturnAt()>=280)
   c.pausePresented(c.sceneSession(),c.pauseReturnAt(),primary,SystemClock.now);
  tick.invoke(c);
  if(c.sceneSession()!=0){
   check(c.captureDisplay()==-1&&c.capturePhysical().isEmpty(),"V2 never requests a retained destination snapshot, including pause/reversal/recovery");
   check(c.liveIncoming()&&c.liveOutgoing()==liveOutgoing,"session preserves the selected live route");
  }
  check(LiveB8Bridge.arms==0,"V2 never allocates a display screenshot shield");
 }
 private static void run(LiveB8Controller c,float a,int ms)throws Exception{for(int n=0;n<ms;n+=25)step(c,a);}
 private static void stop(LiveB8Controller c)throws Exception{c.close();tick.invoke(c);check(!c.ownsRoute(),"close releases V2 ownership");}
 private static void cancel(LiveB8Controller c)throws Exception{
  Field f=LiveB8Controller.class.getDeclaredField("power");f.setAccessible(true);
  ((LiveB8Power)f.get(c)).canceled=true;
  LiveB8Power.current=LiveB8Power.base;LiveB8Power.panel=LiveB8Power.base==3?1:2;
 }
 private static void confirmedEndpointDeparture()throws Exception{
  for(int origin:new int[]{1,2}){
   int direction=origin==2?1:2;
   float lead=origin==2?2:178,ordinary=origin==2?4:169,endpoint=origin==2?0:180;
   for(boolean continueLeg:new boolean[]{false,true}){
    LiveB8Controller c=begin(origin,0);
    int[] signals={0};
    c.sourceReadySignal(()->{
     check(c.sceneSession()>0 && c.sceneTask()>=0 && c.sceneSource().equals(LiveB8Power.physicalFor(origin)),
       "client callback carries a published source session with verified task and physical panel");
     signals[0]++;
    });
    step(c,lead,direction);
    long token=c.sceneSession(),orientation=c.rotationSession();
    check(token!=0 && orientation>0,"source session begins on the genuine near-end angle");
    check((origin==1?c.closingRestFor(token)==178f:Float.isNaN(c.closingRestFor(token)))&&Float.isNaN(c.closingRestFor(token+1)),"only verified departing inner renderer receives the source-curve marker");
    for(int n=0;n<7;n++)step(c,lead,direction);
    check(signals[0]==1&&c.sceneMapped()&&LiveB8Power.panel==origin&&!c.primaryRequested(),
      "early source can render at actual angle; repeated commits cannot promote the primary");
    if(continueLeg){
     step(c,ordinary);
     check(c.sceneSession()==token&&c.rotationSession()==orientation,"ordinary movement continues the same source session and orientation");
     run(c,origin==2?48:140,650);
     check(c.primaryRequested()&&LiveB8Power.panel!=origin,"protected input authorizes normal panel promotion");
    }else{
     step(c,endpoint);
     check(!c.ownsRoute()&&LiveB8Power.panel==origin,"near-end reversal drops only the speculative source session");
    }
    stop(c);
   }
  }
 }
 private static void closingWakeOrdering()throws Exception{
  liveOutgoing=true;
  for(int kind=0;kind<3;kind++){
   for(boolean enumerated:new boolean[]{true,false}){
    LiveB8Controller c=begin(1,kind);
    LiveB8Scene.preparationAllowed=enumerated;
    LiveB8Scene.mapping=false;
    run(c,155,125);
    check(LiveB8Power.requests==(enumerated?0:1),"only request source posture for missing D1");
    LiveB8Scene.preparationAllowed=true;
    run(c,151,125);
    check(LiveB8Power.powerOns==0&&LiveB8Power.panel==1,"no wake or promotion before cover guard commit");
    check(LiveB8Power.physicalFor(2).equals(LiveB8Scene.last.openingPhysical()),"cover is guarded, never outgoing inner");
    LiveB8Scene.mapping=true;
    step(c,150);
    check(LiveB8Power.powerOns>0,"guard commit permits cover wake");
    stop(c);
   }
   LiveB8Controller flick=begin(1,kind);
   ready=sourceCommitted=incomingCommitted=false;
   run(flick,158,75);
   LiveB8Scene guard=LiveB8Scene.last;
   LiveB8Power.base=0;
   run(flick,0,2150);
   check(!guard.closed&&flick.ownsRoute(),"fast close retains black with no native cover window, kind="+kind);
   check(LiveB8Power.physicalFor(2).equals(flick.primaryCheckPhysical()),"native verification targets cover");
   ready=true;
   run(flick,0,450);
   check(guard.closed&&!flick.ownsRoute(),"native readiness releases the fast-close guard");
   stop(flick);
   LiveB8Controller reverse=begin(1,kind);
   incomingCommitted=false;
   run(reverse,160,100);
   LiveB8Scene held=LiveB8Scene.last;
   run(reverse,180,600);
   check(held.closed&&!reverse.ownsRoute()&&LiveB8Power.panel==1,"return to inner cannot wait on cover");
   stop(reverse);
  }
 }
 private static void openingWakeOrdering()throws Exception{
  for(boolean visibleAtFirst:new boolean[]{true,false}){
   LiveB8Controller c=begin(2,0);
   int attempts=LiveB8Scene.openingAttempts;
   LiveB8Scene.preparationAllowed=visibleAtFirst;
   LiveB8Scene.mapping=false;
   run(c,29,250);
   check(LiveB8Scene.openingAttempts>attempts,"actual opening path requests a guarded scene");
   check(LiveB8Power.powerOns==0&&LiveB8Power.panel==2,"no power-on or promotion before black guard transaction");
   check(LiveB8Power.requests==(visibleAtFirst?0:1),"request current cover posture only when secondary metadata is missing");
   LiveB8Scene.preparationAllowed=true;
   run(c,29,250);
   check(LiveB8Power.powerOns==0&&LiveB8Power.panel==2,"delayed scene transaction is not ready to wake");
   LiveB8Scene.mapping=true;
   step(c,29);
   check(LiveB8Power.powerOns>0,"matching completed scene permits panel wake");
   stop(c);
  }
  for(String outcome:new String[]{"slow-native","never-native","no-client","unverified-mapping"}){
   LiveB8Controller flick=begin(2,0);
   ready=sourceCommitted=incomingCommitted=false;
   clientReports=!outcome.equals("no-client");
   run(flick,20,125);
   LiveB8Power.base=3;
   step(flick,179);
   LiveB8Scene guarded=LiveB8Scene.last;
   check(!guarded.closed&&flick.ownsRoute(),"fully open before renderer attach retains the independent guard");
   if(outcome.equals("unverified-mapping"))LiveB8Scene.mapping=false;
   run(flick,179,400);
   check(!guarded.closed,"correct native task configuration alone cannot release the guard");
   if(outcome.equals("slow-native")||outcome.equals("never-native")){
    run(flick,179,2700);
    check(!guarded.closed&&flick.ownsRoute(),"live client and verified mapping protect a 3.1s wait for native layout");
    ready=outcome.equals("slow-native");
    run(flick,179,ready?400:3200);
   }else{
    run(flick,179,1700);
   }
   check(guarded.closed&&!flick.ownsRoute(),"bounded guard retirement after "+outcome);
   stop(flick);
  }
  LiveB8Controller abandoned=begin(2,0);
  LiveB8Scene.mapping=false;
  step(abandoned,32);
  int closes=LiveB8Scene.closes;
  run(abandoned,32,6150);
  check(LiveB8Scene.closes>closes&&LiveB8Power.powerOns==0&&LiveB8Power.panel==2,"commit timeout releases stale scene without waking the inner");
  stop(abandoned);

  LiveB8Controller raced=begin(2,0);
  LiveB8Scene.mapping=false;
  run(raced,35,150);
  LiveB8Power.panel=1;
  LiveB8Scene.mapping=true;
  step(raced,35);
  check(LiveB8Power.powerOns==0&&!raced.ownsRoute(),"primary changed before black commit: relinquish instead of exposing wrong screen");
  stop(raced);
 }
 private static void fold8Motion(boolean opening)throws Exception{
  // Angles and relative milliseconds from the last alpha.43 fold and unfold.
  // Only the hinge input is replayed. Display callbacks and power are simulated.
  int[] times=opening?new int[]{0,405,605,806,1007,1208,1408,1609,1812,2011,2212,2420,2801,3016,3214,3416,3595}
                     :new int[]{0,85,360,486,692,882,1080,1285,1494,1689,1919,2117,2306,2486,2686,2889,3002};
  int[] angles=opening?new int[]{4,16,25,36,47,56,65,75,94,97,97,97,97,154,163,164,178}
                      :new int[]{172,172,162,142,128,117,103,84,65,48,39,30,20,13,5,2,0};
  int target=opening?1:2;
  LiveB8Controller c=begin(3-target,0);
  int releases=LiveB8Power.releases;
  long start=SystemClock.now;
  for(int i=0;i<angles.length;i++){
   while(SystemClock.now-start<times[i])step(c,angles[i-1]);
   if(opening&&angles[i]>=94)LiveB8Power.base=3;
   step(c,angles[i]);
   if(angles[i]==94||angles[i]==84){
    check(c.primaryRequested()&&LiveB8Power.panel==target,"primary promotion completed before the reported midpoint");
    check(LiveB8Power.requests==2&&LiveB8Power.releases==releases,"only prewarm and destination requests across the midpoint");
   }
  }
  if(!opening){run(c,0,325);LiveB8Power.base=0;}
  run(c,opening?178:0,1000);
  check(!c.ownsRoute()&&!c.report().contains("ABORT"),"Fold 8 motion replay releases to the native endpoint");
  stop(c);
 }
 private static void rotationOwnership()throws Exception{
  liveOutgoing=true;
  for(int origin:new int[]{1,2}){
   float moving=origin==1?145:35, endpoint=origin==1?175:0;
   for(int kind=0;kind<3;kind++){
    LiveB8Controller c=begin(origin,kind);
    LiveB8Power.rotation=3;LiveB8Power.secondaryRotation=1;ready=false;run(c,moving,300);
    check(LiveB8Power.requests==1,"wrong secondary orientation blocks the primary switch despite stale proof");
    LiveB8Power.secondaryRotation=3;run(c,moving,500);
    check(c.rotationSession()>0&&c.heldSceneRotation()==3,"landscape departure held after panel remap");
    LiveB8Power.base=origin==1?3:0;
    cancel(c);LiveB8Power.rotation=1;ready=true;
    run(c,endpoint,400);
    check(c.ownsRoute()&&c.primaryCheck()==0&&c.heldSceneRotation()==3,
          "native endpoint with wrong rotation cannot release retained orientation: "+kind);
    LiveB8Power.rotation=3;run(c,endpoint,400);
    check(!c.ownsRoute()&&c.rotationSession()==0,"verified native return releases rotation");
    stop(c);

    c=begin(origin,kind);
    int destination=3-origin;
    LiveB8Power.rotation=LiveB8Power.secondaryRotation=1;
    run(c,moving,650);
    long original=c.rotationSession();
    check(original>0&&c.heldSceneRotation()==1,"full handoff locks departure even after the incoming frame");
    LiveB8Power.base=destination==1?3:0;
    ready=false;
    float arrival=destination==1?180:0;
    run(c,arrival,150);
    check(c.rotationSession()==original&&c.heldSceneRotation()==1,"endpoint waits for a fresh native frame under the departure rotation");
    LiveB8Power.rotation=3;
    ready=true;run(c,arrival,200);
    check(c.ownsRoute()&&c.rotationSession()==original,"stale endpoint orientation does not release rotation");
    LiveB8Power.rotation=1;run(c,arrival,destination==2?1350:600);
    check(!c.ownsRoute()&&c.rotationSession()==0,"verified native endpoint restores rotation after the full handoff");
    stop(c);
   }
   LiveB8Controller c=begin(origin,0);
   run(c,moving,650);
   long original=c.rotationSession();
   check(original>0&&c.heldSceneRotation()==0,"first destination frame retains the departure orientation");
   // A conflicting system rotation after promotion cannot replace the departure.
   LiveB8Power.rotation=2;LiveB8ControllerTest.pairVerified=false;
   int requests=LiveB8Power.requests;
   float reverse=origin==1?162:12;
   run(c,reverse,300);
   check(c.rotationSession()==original&&c.heldSceneRotation()==0&&LiveB8Power.requests==requests,
       "reverse waits under the original orientation");
   LiveB8Power.rotation=0;LiveB8ControllerTest.pairVerified=true;
   for(int n=0;n<60&&c.pauseFadeAt()==0;n++)step(c,reverse);
   check(c.pauseFadeAt()>0&&c.rotationSession()==original&&c.heldSceneRotation()==0,
       "completed reverse unwind retains the original orientation through native dissolve");
   step(c,reverse);
   check(c.rotationSession()==original,"orientation remains owned during dissolve");
   run(c,reverse,500);
   check(c.paused()&&c.rotationSession()==0&&LiveB8Power.panel==origin,"verified settle releases rotation");
   LiveB8Power.rotation=1;LiveB8Task.primaryUnavailable=true;
   float across=origin==1?65:125;
   run(c,across,250);
   check(c.heldSceneRotation()==1,"parked switch retains the departure until the native layout catches up");
   LiveB8Task.primaryUnavailable=false;run(c,across,250);
   check(c.paused()&&c.rotationSession()==0&&LiveB8Power.panel!=origin,"verified parked native switch releases rotation");
   stop(c);
  }
  for(int origin:new int[]{1,2}){
   LiveB8Controller slow=begin(origin,0);
   LiveB8Brightness.failPrepared=true;
   float start=origin==1?160:15;
   run(slow,start,500);
   long id=slow.rotationSession();int sign=origin==1?-1:1;
   for(int n=1;n<=16;n++){
    run(slow,start+sign*6*n,1000);
    check(id>0&&slow.rotationSession()==id&&slow.heldSceneRotation()==0,
        "continuous progress retains the original orientation beyond 15s");
   }
   stop(slow);
  }
  LiveB8Controller c=begin(1,0);
  LiveB8Brightness.failPrepared=true;run(c,145,500);
  check(c.rotationSession()>0,"blocked handoff still owns its departure rotation");
  run(c,145,15500);
  check(!c.ownsRoute()&&c.rotationSession()==0&&c.report().contains("ROTATION_RECOVERY_TIMEOUT"),
        "deadline retires the incomplete handoff instead of accepting unguarded pixels");
  stop(c);
 }
 private static void rendererRemovalKeepsRotation()throws Exception{
  liveOutgoing=true;
  for(int origin:new int[]{1,2})for(boolean endpoint:new boolean[]{false,true}){
   LiveB8Controller c=begin(origin,0);
   float pose=origin==1?145:35;
   run(c,pose,650);
   long token=c.rotationSession();int rotation=c.heldSceneRotation();
   check(token>0,"renderer still owns departure after handoff");
   LiveB8Scene visible=LiveB8Scene.last;
   int closes=LiveB8Scene.closes;
   LiveB8Scene.removal=false;
   if(endpoint){
    LiveB8Power.base=origin==1?0:3;pose=origin==1?0:180;
   }else{
    c.pause(true,origin);
   }
   run(c,pose,endpoint&&origin==1?1600:900);
   check(LiveB8Scene.closes>closes&&!visible.closed,"renderer removal submitted but not complete");
   check(c.rotationSession()==token&&c.heldSceneRotation()==rotation,
       "retain physical orientation until compositor removal acknowledgement; endpoint="+endpoint);
   expectParked(c,0,"pending renderer teardown");
   LiveB8Scene.removal=true;
   if(!endpoint){
    LiveB8Power.secondaryRotation=3;
    run(c,pose,200);
    check(visible.closed&&c.rotationSession()==token,"physical peer still has stale rotation after renderer removal");
    expectParked(c,0,"stale peer cannot grant photo ownership");
    LiveB8Power.secondaryRotation=rotation;
   }
   run(c,pose,500);
   check(visible.closed&&c.rotationSession()==0,"acknowledged teardown restores user orientation");
   expectParked(c,endpoint?0:origin,"acknowledged source dissolve");
   stop(c);
  }
 }
 private static void interruptedSettle()throws Exception{
  liveOutgoing=true;
  for(int origin:new int[]{1,2})for(boolean canceled:new boolean[]{false,true}){
   float partial=origin==1?160:35;
   float endpoint=origin==1?180:0;
   LiveB8Controller c=begin(origin,0);
   ready=false;run(c,partial,500);
   c.pause(true,origin);run(c,partial,100);
   check(c.pauseReturnAt()>0&&c.sceneSession()>0,"pause owns visible scene before interruption");
   int requests=LiveB8Power.requests;long session=c.sceneSession();
   LiveB8Power.base=origin==1?3:0;
   if(canceled)cancel(c);
   float angle=canceled?partial:endpoint;run(c,angle,150);
   check(c.sceneSession()==session&&LiveB8Power.requests==requests,"unready native destination keeps original coverage without another posture request");
   ready=true;run(c,angle,600);
   check(!c.ownsRoute()&&LiveB8Power.requests==requests,"ready native window completes interrupted settle");
   stop(c);
  }
 }
 private static void settleLosesWindow()throws Exception{
  liveOutgoing=true;
  LiveB8Controller c=begin(1,0);
  run(c,160,500);c.pause(true,1);
  for(int n=0;n<30&&c.pauseFadeAt()==0;n++)step(c,160);
  check(c.pauseFadeAt()!=0,"reverse settle begins native dissolve");
  ready=false;c.primaryReady(c.sceneSession(),0,"",0);
  run(c,160,225);
  check(c.pauseFadeAt()==0&&c.sceneSession()>0,"lost window during dissolve restores retained scene");
  ready=true;run(c,160,175);
  check(c.pauseFadeAt()!=0&&c.sceneSession()>0,"recovered native window begins a fresh dissolve");
  run(c,160,250);check(c.paused()&&c.sceneSession()==0,"recovered settle finishes once");
  stop(c);
 }
 private static void expectParked(LiveB8Controller c,int active,String reason) {
  LiveB8Controller.SettledPanels pair=c.settledPanels();
  if(active==0){
   check(pair.activePhysical==null&&pair.parkedPhysical==null,reason+" must release both identities");
  }else{
   check(LiveB8Power.physicalFor(active).equals(pair.activePhysical)
       &&LiveB8Power.physicalFor(3-active).equals(pair.parkedPhysical),reason+" physical roles");
  }
 }
 private static void settledPhotoRouting()throws Exception{
  liveOutgoing=true;
  for(int origin:new int[]{1,2})for(int kind=0;kind<3;kind++){
   for(int settleOn:new int[]{origin,3-origin}){
    LiveB8Controller c=begin(origin,kind);
    LiveB8Power.localIds=true;
    float pose=settleOn==1?130:40;
    expectParked(c,0,"fresh motion");
    run(c,origin==1?145:35,650);
    expectParked(c,0,"normal promoted handoff");
    c.pause(true,settleOn);unwind=false;run(c,pose,475);
    expectParked(c,0,"uncommitted dissolve");
    unwind=true;run(c,pose,950);
    check(c.paused()&&c.sceneSession()==0,"completed hold kind="+kind+" origin="+origin+" settleOn="+settleOn);
    expectParked(c,settleOn,"confirmed partial settle");
    c.pause(false,settleOn);
    expectParked(c,0,"immediate motion restart");
    step(c,pose);
    stop(c);
    expectParked(c,0,"closed controller");
   }
  }
  for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);LiveB8Power.localIds=true;
   float moving=origin==1?145:35,reverse=origin==1?162:12,across=origin==1?65:125;
   run(c,moving,650);run(c,reverse,1100);
   expectParked(c,origin,"reverse onto outgoing");
   LiveB8Task.primaryUnavailable=true;run(c,across,225);
   expectParked(c,0,"roles changing across midpoint under native hold");
   LiveB8Task.primaryUnavailable=false;run(c,across,500);
   expectParked(c,3-origin,"fresh pair after native D0/D1 swap");
   android.view.IWindowManager.locked=true;step(c,across);
   expectParked(c,0,"lock releases physical roles");
   stop(c);
  }
 }
 private static void interruptedPartialBlack()throws Exception{
  liveOutgoing=true;
  for(int origin:new int[]{1,2})for(int exit=0;exit<6;exit++){
   LiveB8Controller c=begin(origin,0);
   LiveB8Power.smallPanels=LiveB8Power.localIds=true;
   float pose=origin==1?140:40;
   run(c,pose,650);
   ready=false;c.pause(true,origin);run(c,pose,100);
   check(c.pauseReturnAt()>0&&c.sceneSession()>0&&!c.paused(),"interruption starts before the partial dissolve completes");
   cancel(c);run(c,pose,150);
   check(c.ownsRoute()&&!c.paused(),"native remap still awaits the destination window");
   IdlePanelPixels.checkBoth(0,"unsettled native recovery");
   ready=true;
   for(int n=0;n<50&&c.ownsRoute();n++)step(c,pose);
   check(!c.ownsRoute()&&!c.paused()&&c.sceneSession()==0&&LiveB8Scene.last.closed,
       "Android returned to the native display without entering the retained pause");
   IdlePanelPixels.checkBoth(0,"native cleanup alone does not blacken the peer");
   int requests=LiveB8Power.requests,ons=LiveB8Power.powerOns;
   run(c,pose,200);
   IdlePanelPixels.checkBoth(0,"new native mapping and stillness need confirmation");
   run(c,pose,1000);
   check(LiveB8Power.requests==requests&&LiveB8Power.powerOns==ons&&c.sceneSession()==0,
       "the native idle path makes no power, animation or posture request");
   IdlePanelPixels.checkBoth(3-origin,"confirmed native-only partial settle");
   switch(exit){
    case 0: c.pause(false,origin);step(c,origin==1?110:70);break;
    case 1:
     // AngleReader sends enabled=false on its next lock observation.
     android.view.IWindowManager.locked=true;c.update(false,pose,SystemClock.now,172,85);tick.invoke(c);break;
    case 2: c.liveMode(true,false);step(c,pose);break;
    case 3: step(c,origin==1?180:0);break;
    case 4:
     for(int n=0;n<36;n++){
      step(c,origin==1?110-n:70+n);
      IdlePanelPixels.checkBoth(0,"continuing hinge travel with delayed pause release");
     }
     break;
    default:
     // Hinge IPC may still reflect the last unlocked sample. The independent
     // native state check must withdraw the mask and may not reinstall it.
     android.view.IWindowManager.locked=true;run(c,pose,1300);
   }
   IdlePanelPixels.checkBoth(0,"native idle route exits on renewed movement, lock, route or endpoint "+exit);
   stop(c);
  }
 }
 private static void settledBlackPixels()throws Exception{
  liveOutgoing=true;
  for(int origin:new int[]{1,2})for(int destination:new int[]{1,2})for(int rotation=0;rotation<4;rotation++){
   LiveB8Controller c=begin(origin,rotation%3);
   LiveB8Power.smallPanels=LiveB8Power.localIds=true;LiveB8Power.rotation=rotation;
   float moving=origin==1?145:35,pose=destination==1?130:40;
   IdlePanelPixels.checkBoth(0,"before motion");run(c,moving,650);
   IdlePanelPixels.checkBoth(0,"live handoff");
   c.pause(true,destination);unwind=false;run(c,pose,475);
   IdlePanelPixels.checkBoth(0,"waiting for unwind");
   LiveB8Scene.removal=false;unwind=true;run(c,pose,650);
   IdlePanelPixels.checkBoth(0,"dissolved with old scene still present");
   LiveB8Scene.removal=true;run(c,pose,500);
   expectParked(c,destination,"settled surface proof");
   IdlePanelPixels.checkBoth(3-destination,"complete partial settle");
   int tx=android.view.SurfaceControl.transactions;
   run(c,pose,15500);
   IdlePanelPixels.checkBoth(3-destination,"long settle");
   check(android.view.SurfaceControl.transactions==tx,"no repeat color transactions on stationary idle panel");
   c.pause(false,destination);step(c,pose);
   IdlePanelPixels.checkBoth(0,"motion starts");
   stop(c);
  }
  for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);
   LiveB8Power.smallPanels=LiveB8Power.localIds=true;
   float moving=origin==1?145:35,reverse=origin==1?162:12,across=origin==1?65:125;
   run(c,moving,650);run(c,reverse,1100);
   IdlePanelPixels.checkBoth(3-origin,"reverse settled onto original primary");
   int requests=LiveB8Power.requests;
   LiveB8Task.primaryUnavailable=true;
   android.view.SurfaceControl.autoComplete=false;
   run(c,across,100);
   check(LiveB8Power.requests==requests,"new primary request must wait for idle cover removal");
   IdlePanelPixels.checkBoth(0,"withdrawal before role switch");
   android.view.SurfaceControl.finish();android.view.SurfaceControl.autoComplete=true;
   run(c,across,125);IdlePanelPixels.checkBoth(0,"role switch with unavailable native window");
   LiveB8Task.primaryUnavailable=false;run(c,across,500);
   expectParked(c,3-origin,"verified other native primary");
   IdlePanelPixels.checkBoth(origin,"native remap parks only previous primary");
   stop(c);IdlePanelPixels.checkBoth(0,"stopped");
  }
  for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);
   LiveB8Power.smallPanels=LiveB8Power.localIds=true;
   float pose=origin==1?130:40;
   run(c,pose,650);c.pause(true,origin);run(c,pose,1000);
   long settledAt=c.settledPanels().settledAt;
   check(settledAt>0,"settle completed before mapping observation");
   c.observeIdleMapping(settledAt-1,"stale",0,"stale",0,0,0,false);
   IdlePanelPixels.checkBoth(3-origin,"out-of-order mapping cannot discard current surface");
   LiveB8Power.peerStack=LiveB8Power.primaryStack;
   c.observeIdleMapping(SystemClock.now,LiveB8Power.physicalFor(origin),LiveB8Power.primaryStack,
       LiveB8Power.physicalFor(3-origin),LiveB8Power.peerStack,41,41,true);
   IdlePanelPixels.checkBoth(0,"ambiguous map immediately detaches the cover");
   run(c,pose,800);
   IdlePanelPixels.checkBoth(0,"shared stack cannot install a new cover");
   LiveB8Power.peerStack=37;run(c,pose,650);
   IdlePanelPixels.checkBoth(3-origin,"new independent stack restores the verified peer");
   LiveB8Power.rotation=1;run(c,pose,600);
   IdlePanelPixels.checkBoth(3-origin,"post-settle rotation keeps full black bounds");
   stop(c);
  }
  for(int reason=0;reason<8;reason++){
   int origin=reason%2+1;LiveB8Controller c=begin(origin,0);
   LiveB8Power.smallPanels=LiveB8Power.localIds=true;
   float pose=origin==1?130:40;
   run(c,pose,650);c.pause(true,origin);run(c,pose,1000);
   IdlePanelPixels.checkBoth(3-origin,"settled before exit");
   switch(reason){
    case 0: android.view.IWindowManager.locked=true;step(c,pose);break;
    case 1: android.os.IPowerManager.interactive=false;step(c,pose);android.os.IPowerManager.interactive=true;break;
    case 2: c.update(false,pose,SystemClock.now,172,85);tick.invoke(c);break;
    case 3: c.thermal(3);step(c,pose);break;
    case 4: c.liveMode(false,false);step(c,pose);break;
    case 5: cancel(c);step(c,pose);break;
    case 6: SystemClock.now+=2500;tick.invoke(c);break;
    default: LiveB8Power.base=origin==1?3:0;run(c,origin==1?180:0,100);
   }
   IdlePanelPixels.checkBoth(0,"idle cover withdrawn on exit "+reason);stop(c);
  }
  for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);LiveB8Power.smallPanels=LiveB8Power.localIds=true;
   float pose=origin==1?145:35;
   run(c,pose,650);c.pause(true,origin);LiveB8Scene.removal=false;run(c,pose,900);
   check(c.sceneSession()==0&&!LiveB8Scene.last.closed,"native dissolve ended, compositor removal outstanding");
   LiveB8Power.secondaryRotation=3;LiveB8Scene.removal=true;run(c,pose,400);
   check(c.paused()&&LiveB8Scene.last.closed,"both transition surfaces retired during partial settle");
   IdlePanelPixels.checkBoth(3-origin,"idle peer rotated independently after native settle");
   stop(c);
  }
  interruptedPartialBlack();
  System.out.println("Partial-settle composed pixel checks: "+IdlePanelPixels.samples()+" (software transaction replay)");
 }
 private static void midpointHold(){
  for(int current:new int[]{1,2})for(float held:new float[]{35,89,90,91,160}){
   org.duofold.live.HingePausePolicy p=new org.duofold.live.HingePausePolicy();
   int duration=org.duofold.live.V2Settle.holdMillis(700);
   for(int t=1000;t<=2100;t+=25){
    p.update(true,t,t,held,172,current,org.duofold.live.HingePausePolicy.V2_LATCH,false,true,duration);
    if(t<2100)check(!p.held(),"early hold "+held);
   }
   check(p.held()&&p.sourcePrimary()==(held<90?2:held>90?1:current),"angle chooses panel at 1100 ms");
   int sign=held>=90?-1:1;
   p.update(true,2125,2125,held+19*sign,172,current,org.duofold.live.HingePausePolicy.V2_LATCH,false,true,duration);
   check(p.held(),"19 degrees remains parked");
   p.update(true,2150,2150,held+20*sign,172,current,org.duofold.live.HingePausePolicy.V2_LATCH,false,true,duration);
   check(!p.held(),"20 degrees of return motion resumes");
  }
 }

 private static void closingContinuity() throws Exception {
  liveOutgoing=true;
  for(int kind=0;kind<3;kind++)for(int exit=0;exit<5;exit++){
   LiveB8Controller c=begin(1,kind);run(c,140,650);
   int requests=LiveB8Power.requests,releases=LiveB8Power.releases,powerOns=LiveB8Power.powerOns;
   LiveB8Power.base=0;step(c,0);
   check(c.report().contains("CLOSE_DELAY ARM"),"full close retains the owned cover at native CLOSED "+kind);
   run(c,0,225);
   check(c.ownsRoute()&&LiveB8Power.releases==releases,"no early cancellation");
   if(exit==0){
    int refreshes=LiveB8Scene.refreshes;
    run(c,0,750);check(LiveB8Power.releases==releases,"fixed hold still owned at 975ms");
    check(LiveB8Scene.refreshes>refreshes,"guarded scene lease survives cover release delay");
    step(c,0);check(LiveB8Power.releases>releases,"fixed one second deadline despite repeated zeros");
   }else if(exit==1){
    cancel(c);run(c,0,500);check(!c.ownsRoute(),"Android cancellation exits early");
   }else if(exit==2){
    step(c,15);check(!c.report().contains("ABORT")&&LiveB8Power.releases==releases,"reverse retains request without late timer");
   }else if(exit==3){
    android.view.IWindowManager.locked=true;step(c,0);
    check(!c.ownsRoute(),"manual lock aborts the tail");
   }else{
    SystemClock.now+=800;tick.invoke(c);
    check(LiveB8Power.releases>releases,"watchdog releases without further sensor input");
   }
   check(requests==LiveB8Power.requests&&powerOns==LiveB8Power.powerOns,"never reassert or pulse power");stop(c);
  }
 }
 private static void testRotationDeadline() throws Exception {
  liveOutgoing=true;
  for(boolean timeout:new boolean[]{false,true})for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);
   LiveB8Power.rotation=LiveB8Power.secondaryRotation=1;
   run(c,origin==1?145:35,650);
   LiveB8Power.base=origin==1?0:3;
   long[] retired={-1};
   LiveB8Power.onClose=()->{LiveB8Power.rotation=3;retired[0]=SystemClock.now;};
   float end=origin==1?0:180;
   for(int n=0;n<120&&retired[0]<0;n++)step(c,end);
   check(retired[0]>0,"native release must have occurred");
   long owner=c.rotationSession();
   run(c,end,1000);
   check(owner>0&&c.rotationSession()==owner,"orientation held past the old half-second timeout");
   LiveB8Power.rotation=1;run(c,end,50);
   check(c.rotationSession()==owner,"one sample is insufficient");
   LiveB8Power.rotation=3;run(c,end,100);
   check(c.rotationSession()==owner,"unstable readback resets confirmation");
   if(timeout){
    run(c,end,2200);
    check(c.rotationSession()==0&&c.report().contains("UNRESOLVED native orientation settling"),"bounded failed recovery");
   }else{
    LiveB8Power.rotation=1;run(c,end,200);
    check(c.rotationSession()==0,"stable correct orientation releases ownership");
   }
   stop(c);
  }
 }
 private static void testIdleGap() throws Exception {
  for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);
   LiveB8Power.smallPanels=LiveB8Power.localIds=true;
   float pose=origin==1?130:40, sign=origin==1?-1:1;
   run(c,origin==1?145:35,650);
   org.duofold.live.HingePausePolicy latch=new org.duofold.live.HingePausePolicy();
   for(int t=0;t<1900;t+=25){
    long now=SystemClock.now+25;
    latch.update(true,now,now,pose,172,origin,4,false,true,1100);
    c.pause(latch.held(),latch.sourcePrimary());step(c,pose);
   }
   expectParked(c,origin,"initially parked");
   IdlePanelPixels.checkBoth(3-origin,"original settle");
   long proof=c.settledPanels().settledAt;
   for(int change:new int[]{0,4,5,10,15,19}){
    long now=SystemClock.now+25;float angle=pose+sign*change;
    latch.update(true,now,now,angle,172,origin,4,false,true,1100);
    c.pause(latch.held(),latch.sourcePrimary());step(c,angle);
    check(latch.held()&&c.sceneSession()==0&&c.settledPanels().settledAt==proof,"same settled pair through sub-threshold motion");
    IdlePanelPixels.checkBoth(3-origin,"keep black at delta "+change);
   }
   long now=SystemClock.now+25;float resume=pose+sign*20;
   latch.update(true,now,now,resume,172,origin,4,false,true,1100);
   c.pause(latch.held(),latch.sourcePrimary());step(c,resume);
   check(!latch.held(),"real motion ends the latch");
   IdlePanelPixels.checkBoth(0,"withdraw before new animation");
   stop(c);
  }
 }
 public static void main(String[] args)throws Exception{
  LiveB8ControllerTest.root=new File(args[0]);tick=LiveB8Controller.class.getDeclaredMethod("tick");tick.setAccessible(true);
  // Run the ordinary Live V2 route before any developer button has been pressed.
  liveOutgoing=true;
  check(!org.duofold.live.DiagnosticWindow.active(),"fresh reader is unarmed");
  File quietRoot=new File(args[0],"unarmed");check(quietRoot.mkdir(),"isolated quiet-session root");
  LiveB8ControllerTest.root=quietRoot;
  confirmedEndpointDeparture();
  openingWakeOrdering();
  closingWakeOrdering();
  fold8Motion(true);
  fold8Motion(false);
  check(LiveB8Evidence.writes==0 && LiveB8Task.densityReports==0,"no optional journal entries or density lookups");
  check(quietRoot.list().length==0,"no diagnostic session directories in either direction");
  LiveB8ControllerTest.root=new File(args[0]);
  org.duofold.live.DiagnosticWindow.setDeadline(Long.MAX_VALUE);
  fold8Motion(true);
  rotationOwnership();
  closingContinuity();
  testRotationDeadline();
  testIdleGap();
  rendererRemovalKeepsRotation();
  settledBlackPixels();
  settledPhotoRouting();
  midpointHold();
  settleLosesWindow();
  interruptedSettle();
  check(LiveB8Evidence.writes>0,"armed controller collects evidence");
  for(boolean refreshBoth:new boolean[]{false,true})for(int origin:new int[]{1,2})for(int kind=0;kind<3;kind++){
   liveOutgoing=refreshBoth;
   float angle=origin==1?145:35;int target=3-origin;
   LiveB8Controller c=begin(origin,kind);
   int releases=LiveB8Power.releases;
   sourceCommitted=false;run(c,angle,300);
   check(LiveB8Power.requests==1,"no primary promotion before outgoing image commits");
   sourceCommitted=true;LiveB8Brightness.pending=true;run(c,angle,300);
   check(LiveB8Power.requests==1,"V2 preserves brightness preparation");
   LiveB8Brightness.pending=false;LiveB8ControllerTest.pairVerified=false;run(c,angle,150);
   check(LiveB8Power.requests==1,"V2 preserves physical rotation gate");
   LiveB8ControllerTest.pairVerified=true;ready=false;LiveB8Task.primaryUnavailable=true;run(c,angle,300);
   check(LiveB8Power.requests==2&&LiveB8Power.panel==target,"one primary switch after outgoing coverage and gates");
   check(c.primaryCheck()==0&&!c.report().contains("HANDOFF_COMPLETE"),"stale native geometry cannot complete");
   LiveB8Task.primaryUnavailable=false;
   if(refreshBoth){
    LiveB8Power.rotation=1;run(c,angle,150);
    check(c.primaryCheck()==0&&c.heldSceneRotation()==0,"wrong destination orientation retains the starting lock");
    LiveB8Power.rotation=0;
   }
   run(c,angle,150);
   check(c.primaryCheck()>0&&!c.report().contains("HANDOFF_COMPLETE"),"verified mapping still requires native window evidence");
   long token=c.sceneSession(),checkId=c.primaryCheck();String physical=c.primaryCheckPhysical();
   c.primaryReady(token,checkId,physical,SystemClock.now);run(c,angle,100);
   check(!c.report().contains("HANDOFF_COMPLETE"),"one repeated ready observation is not a readiness streak");
   ready=true;incomingCommitted=false;run(c,angle,200);
   check(!c.report().contains("HANDOFF_COMPLETE"),"native readiness alone cannot replace incoming live animation");
   incomingCommitted=true;run(c,angle,100);
   check(c.report().contains("HANDOFF_COMPLETE primary="+target)&&c.report().contains("V2_NATIVE_READY"),"incoming live effect completes without a retained snapshot: origin="+origin+" kind="+kind);
   check(c.primaryRequested()&&LiveB8Power.releases==releases,"direct promotion never releases to native-only in the middle");
   check(c.sceneSession()==token&&!LiveB8Scene.last.closed,"outgoing screenshot remains through moving gesture");
   if(kind==0)check(LiveB8Task.moves==0&&LiveB8Task.focuses==0&&LiveB8Task.retargets==0,"native app placement is not moved or focused");
   LiveB8Power.base=target==1?3:0;run(c,target==1?175:0,refreshBoth&&target==2?1600:900);
   check(!c.ownsRoute()&&LiveB8Scene.last.closed,"endpoint cleans up outgoing coverage for apps/Home/workspace");
   check(!c.report().contains("ABORT"),"normal V2 handoff has no controller abort");stop(c);
  }
  for(int origin:new int[]{1,2}){
   LiveB8Controller c=begin(origin,0);ready=false;run(c,origin==1?140:35,500);
   long token=c.sceneSession(),oldCheck=c.primaryCheck();String oldTarget=c.primaryCheckPhysical();
   LiveB8Power.base=origin==1?3:0;float end=origin==1?175:0;step(c,end);
   check(c.directStage().equals("CANCEL_RECOVERY"),"opposite endpoint abandons incomplete live handoff");
   c.primaryReady(token,oldCheck,oldTarget,SystemClock.now);run(c,end,150);
   check(c.ownsRoute(),"old destination readiness cannot release original endpoint image");
   ready=true;run(c,end,250);
   check(!c.ownsRoute()&&!c.report().contains("ABORT"),"reversal settles with native evidence and no new snapshot");stop(c);
   c=begin(origin,0);run(c,origin==1?140:35,650);
   // A partial reversal needs no snapshot of the panel that has become live.
   run(c,origin==1?155:20,1100);
   check(c.paused()&&c.sceneSession()==0&&c.report().contains("V2_REVERSE_NATIVE"),"completed handoff reverses through native continuation");
   check(LiveB8Power.panel==(origin==1?1:2),"reversal uses native 90-degree panel selection");stop(c);
   c=begin(origin,0);run(c,origin==1?120:65,650);
   int incoming=3-origin;c.pause(true,incoming);unwind=false;run(c,origin==1?60:120,600);
   check(!c.paused()&&c.sceneSession()!=0,"incoming animation must unwind before pause completes");
   unwind=true;run(c,origin==1?60:120,500);
   check(c.paused()&&c.sceneSession()==0,"incoming pause completes after live effect unwind");stop(c);
   c=begin(origin,0);run(c,origin==1?140:35,650);c.pause(true,origin);unwind=false;run(c,origin==1?140:35,600);
   check(!c.paused()&&c.sceneSession()!=0,"pause on outgoing still requires its animated unwind commit");
   unwind=true;run(c,origin==1?140:35,500);check(c.paused(),"outgoing pause completes after its real frame acknowledgement");stop(c);
  }
  // Reproduce alpha.9: angle 0 precedes native CLOSED; don't cancel back to OPENED.
  for(boolean androidCancels:new boolean[]{false,true}){
   LiveB8Controller c=begin(1,0);run(c,120,700);int requests=LiveB8Power.requests;
   int powerOns=LiveB8Power.powerOns;
   LiveB8Power.base=3;run(c,0,250);
   check(c.report().contains("V2_CLOSE_NATIVE_WAIT")&&c.ownsRoute(),"wallpaper zero waits for native CLOSED");
   check(LiveB8Power.current==5&&LiveB8Power.panel==2,"cover remains primary; no OPENED intermediate state");
   check(LiveB8Power.requests==requests,"close wait never issues another concurrent request");
   check(LiveB8Power.powerOns==powerOns,"close wait never renews power");
   LiveB8Power.base=0;if(androidCancels)cancel(c);run(c,0,1000);
   check(!c.ownsRoute()&&!c.report().contains("ABORT"),"native close/cancellation cleans up without reassertion");stop(c);
  }
  for(boolean reopen:new boolean[]{false,true}){
   LiveB8Controller c=begin(1,0);incomingCommitted=false;run(c,120,650);
   check(c.directStage().equals("AFTER_PRIMARY")&&!c.report().contains("HANDOFF_COMPLETE"),"fast close starts before incoming animation readiness");
   int powerOns=LiveB8Power.powerOns,requests=LiveB8Power.requests;
   run(c,0,250);
   check(c.report().contains("fromPhase=5")&&LiveB8Power.current==5,"fast close waits without an OPENED intermediate state");
   check(LiveB8Power.powerOns==powerOns&&LiveB8Power.requests==requests,"fast-close wait has no power renewal or request");
   if(reopen){
    step(c,5);run(c,5,100);
    check(c.directStage().equals("AFTER_PRIMARY")&&!c.report().contains("HANDOFF_COMPLETE"),"reopen resumes incomplete incoming readiness");
    incomingCommitted=true;run(c,5,300);
    check(c.report().contains("HANDOFF_COMPLETE"),"reopened live animation completes its original handoff");
   }
   LiveB8Power.base=0;run(c,0,1000);
   check(!c.ownsRoute()&&!c.report().contains("ABORT"),"fast close completes with native evidence even if no live frame arrived");stop(c);
  }
  LiveB8Controller bounded=begin(1,0);run(bounded,120,700);LiveB8Power.base=3;
  run(bounded,0,2600);
  check(bounded.report().contains("1000ms bound")&&!bounded.ownsRoute(),"missing CLOSED is bounded, never an indefinite power hold");stop(bounded);
  LiveB8Controller reversed=begin(1,0);run(reversed,120,700);LiveB8Power.base=3;run(reversed,0,100);step(reversed,5);
  check(reversed.report().contains("V2_CLOSE_WAIT_REVERSED")&&LiveB8Power.current==5,"reopening during wait preserves existing cover route");stop(reversed);
  // Every exit still releases without a destination snapshot gate.
  for(int reason=0;reason<7;reason++){
   LiveB8Controller c=begin(1,0);run(c,140,650);int requests=LiveB8Power.requests;
   if(reason==0){cancel(c);run(c,140,500);}
   if(reason==1){android.view.IWindowManager.locked=true;step(c,140);}
   if(reason==2){c.thermal(3);step(c,140);}
   if(reason==3){SystemClock.now+=3000;tick.invoke(c);}
   if(reason==4){c.update(false,140,SystemClock.now,172,85);tick.invoke(c);}
   if(reason==5){c.liveMode(false,false);step(c,140);}
   if(reason==6){ready=false;cancel(c);run(c,140,1900);}
   check(!c.ownsRoute()&&LiveB8Scene.last.closed,"bounded V2 cleanup reason="+reason);
   check(LiveB8Power.requests==requests,"V2 cleanup never reasserts concurrent state reason="+reason);stop(c);
  }
  LiveB8Controller c=begin(1,0);LiveB8Brightness.failPrepared=true;run(c,140,700);
  check(LiveB8Power.requests==1&&c.report().contains("BRIGHTNESS_BLOCKED"),"V2 does not bypass failed brightness validation");stop(c);
  // Switching between the two live modes must retire the old roots even though
  // both expose a transparent destination.
  liveOutgoing=true;
  fold8Motion(true);fold8Motion(false);
  LiveB8Controller changed=begin(2,0);run(changed,35,650);
  int requests=LiveB8Power.requests;
  changed.liveMode(true,false);step(changed,36);
  check(!changed.ownsRoute()&&LiveB8Scene.last.closed&&requests==LiveB8Power.requests,"switching live render routes tears down once without a new request");stop(changed);
  System.out.println("Live incoming V2 controller: "+checks+" checks passed");
 }
}
