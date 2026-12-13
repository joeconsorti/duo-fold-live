package org.duofold.live.experimental.b8;
import java.io.File;
final class FrameworkServices {static Object service(String n,String c){return n.equals("window")?new android.view.IWindowManager():new android.os.IPowerManager();}}
final class LiveB8Power {
 static final int ON_LEASE_MS=10000;
 static int endpointReleases,rotation,secondaryRotation=-1;
 static boolean localIds;
 static String physicalFor(int panel){return localIds?(panel==1?"local:4619827124789512193":"local:4619827124789512192"):(panel==1?"inner":"cover");}
 static boolean smallPanels;static int primaryStack=7,peerStack=19;
 static int panel=1,base=3,current=3,requests,powerOns,releases,cleanupFailures,reportedState=2,reportedCommittedState=2;static boolean deferRemap,allowReady=true;boolean canceled;static Runnable onClose;
 static void reset(){android.view.SurfaceControl.finish();android.view.SurfaceControl.all.clear();android.view.SurfaceControl.autoComplete=true;smallPanels=false;primaryStack=7;peerStack=19;localIds=false;rotation=0;secondaryRotation=-1;endpointReleases=0;LiveB8Task.endpointReads=LiveB8Task.endpointRepairs=0;LiveB8Task.endpointIssue="";LiveB8Task.endpointRecheck=null;panel=1;base=current=3;requests=powerOns=releases=cleanupFailures=0;reportedState=reportedCommittedState=2;allowReady=true;deferRemap=false;onClose=null;}
 static final class Info {String id;int w,h,slot;Info(int p,int slot){this.slot=slot;id=physicalFor(p);w=p==1?2448:1248;h=p==1?1848:1972;if(smallPanels){w=p==1?43:19;h=p==1?31:41;if((rotation&1)!=0){int swap=w;w=h;h=swap;}}}}
 Object info(int id){return new Info(id==0?panel:3-panel,id);}static String physical(Object o){return ((Info)o).id;}
 static int number(Object o,String f){Info i=(Info)o;return f.equals("layerStack")?(i.slot==0?primaryStack:peerStack):f.equals("logicalWidth")?i.w:f.equals("logicalHeight")?i.h:f.equals("rotation")?(i.slot==1&&secondaryRotation>=0?secondaryRotation:rotation):f.equals("state")?reportedState:reportedCommittedState;}
 static int baseState(){return base;}
 static int primary(Object info){return physical(info).equals(physicalFor(1))?1:2;}
 Object coverRequest; Object coverOwner(){return canceled?null:coverRequest;}
 int primary(){return panel;}void on(){powerOns++;}void park(){}void request(int p){coverRequest=p==2?new Object():null;panel=p;current=p==1?4:5;requests++;}int state(boolean b){return b?base:current;}boolean ready(){return allowReady;}
 void nativeRelease(){coverRequest=null;releases++;current=base;if(!deferRemap)panel=base==3?1:2;}
 boolean releaseEndpointOverride(int base,int observed,java.util.function.BooleanSupplier eligible){if(!eligible.getAsBoolean()||(observed!=4&&observed!=5))return false;endpointReleases++;current=base;return true;}
 boolean close(){if(onClose!=null)onClose.run();if(cleanupFailures>0){cleanupFailures--;return false;}nativeRelease();return true;}
}
final class LiveB8Brightness {static int begun,homePrepared,tails,closed,earlyReads,refreshPermits;static boolean failPrepared,pending;static Runnable onBegin,onPrepare;boolean running,stopped,homeWake;LiveB8Brightness(File f){}String preparationStatus(){return failPrepared?"failed":"completed";}boolean preparing(){return pending;}void prepareEarlyAsync(boolean home){homeWake=home;earlyReads++;if(home)homePrepared++;prepare();}boolean canContinueAtPowerReady(long ageMs){return !homeWake||ageMs<2000;}void allowRefresh(){refreshPermits++;}void prepareAsync(){prepare();}void prepareHomeAsync(){homePrepared++;prepare();}void prepare(){if(onPrepare!=null)onPrepare.run();}void requirePrepared(){if(onPrepare!=null)onPrepare.run();if(pending||failPrepared||stopped)throw new IllegalStateException("test brightness unavailable");}String flashReport(){return "";}void beginAppHandoff(String physical){begin("live-handoff");}void begin(String p){begun++;running=true;if(onBegin!=null)onBegin.run();}boolean retainCoverTail(String p){if(!running||stopped||!p.equals("cover"))return false;tails++;return true;}void close(){if(!stopped)closed++;stopped=true;running=false;}}
final class LiveB8Bridge {
 static boolean allowCommit=true,failArm,allowRemoval=true;static LiveB8Bridge last;static int arms;boolean closed;
 LiveB8Bridge(File f,boolean freeze){last=this;}void arm(){arms++;if(failArm)throw new IllegalStateException("test arm failure");}boolean ready(){return allowCommit;}boolean isClosed(){return closed;}void followPhysicalStacks(){}String resources(){return "removeCommitted="+closed;}void reveal(){closed=allowRemoval;}void close(){closed=allowRemoval;}
}
final class LiveB8Task {
 String sourceKey(){return "fake-selected-source";}
 boolean nativePlacement;
 boolean observesNativePlacement(){return nativePlacement;}
 static boolean sourceChanged;
 static int endpointReads,endpointRepairs;static String endpointIssue="";static Runnable endpointRecheck;
 String endpointLayout(String physical){endpointReads++;return endpointIssue;}
 boolean repairEndpointLayout(String physical,String issue,java.util.function.BooleanSupplier eligible){
  if(endpointRecheck!=null)endpointRecheck.run();
  if(!eligible.getAsBoolean())return false;endpointRepairs++;return true;
 }
 static int densityReports; String configurationReport(){densityReports++;return "fake density";}
 static int moves,retargets,focuses;static boolean workspace;boolean isWorkspace(){return workspace;}int[] workspaceTasks(){return workspace?new int[]{42,43,44}:new int[0];}static boolean home;boolean isHome(){return home;}String verifyHomePrimary(String p){return verifyNativePrimary(p);}static boolean primaryUnavailable;static String selected="test.app";static Runnable onRestore,onVerify;
 static String focusedPackage(){return selected;}LiveB8Task(File d,String p){}LiveB8Task(File d,String p,LiveB8Task remembered){}int taskId(){return 42;}void selectSourceOnly(){}void selectOnly(){}void selectNativePrimary(){nativePlacement=!home&&!workspace;}void verifyHandoffSource(String p){if(sourceChanged)throw new IllegalStateException("source foreground changed");}void moveSelected(){if(nativePlacement)throw new AssertionError("native task moved");moves++;}void selectAndMove(){moveSelected();}
 String destinationGeometry(){return "destination";}String verifyPrimary(String p){if(!nativePlacement)retargets++;if(onVerify!=null)onVerify.run();if(primaryUnavailable)throw new IllegalStateException("mapping pending");return p;}String verifyNativePrimary(String p){if(onVerify!=null)onVerify.run();if(primaryUnavailable)throw new IllegalStateException("native pending");return p;}void focus(){if(!nativePlacement)focuses++;}void restore(){if(onRestore!=null)onRestore.run();}
}

final class LiveB8Evidence {static int writes; LiveB8Evidence(File f,boolean c){}String report(){return "test evidence";}void record(File f,String s){writes++;}}

final class LiveB8Scene {
 static boolean preparationAllowed=true;
 static LiveB8Scene prepare(File f,LiveB8Power p){return preparationAllowed?new LiveB8Scene(f,p):null;}
 static LiveB8Scene prepare(File f,LiveB8Power p,String source){return prepare(f,p);}
 static int openingAttempts;
 String guardedPhysical="";
 String openingPhysical(){return guardedPhysical;}
 boolean openingRouteVerified(){return !guardedPhysical.isEmpty()&&mapping;}
 static LiveB8Scene prepare(File f,LiveB8Power p,String source,boolean opening){
  if(opening){openingAttempts++;if(!LiveB8Power.physicalFor(LiveB8Power.panel).equals(source))return null;}
  LiveB8Scene scene=prepare(f,p,source);
  if(scene!=null&&opening)scene.guardedPhysical=LiveB8Power.physicalFor(3-LiveB8Power.panel);
  return scene;
 }
 static boolean mapping=true,removal=true;static int starts,refreshes,closes;static LiveB8Scene last;
 boolean closed;LiveB8Scene(File f,LiveB8Power p){starts++;last=this;}static boolean supported(){return true;}
 void refresh(LiveB8Power p){refreshes++;}boolean mapped(){return mapping;}Object handles(){return null;}
 float alpha=1;void opacity(float a){alpha=a;}
 boolean closed(){return closed;}void close(){closes++;closed=removal;}
}
