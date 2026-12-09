package org.duofold.live;
import android.os.*;
import android.hardware.display.DisplayManagerGlobal;
public final class EndpointPowerTraceTest {
 static int checks;
 static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
 static void advance(long ms){SystemClock.now+=ms;Handler.drain();}
 static EndpointPowerTrace start(){
  Handler.reset();DisplayManagerGlobal.reset();EndpointWindowTrace.starts=0;SystemClock.now+=10000;
  EndpointPowerTrace trace=new EndpointPowerTrace();
  trace.motion("MOTION angle=167; route=live");Handler.drain();advance(25);
  trace.arm("ENDPOINT angle=176; route=live");Handler.drain();advance(25);
  check(trace.report().contains("destination dimensions="),"endpoint has measured state");
  return trace;
 }
 static String summary(EndpointPowerTrace t){return t.report().split("Endpoint power trace")[0].replace("IN PROGRESS: ","").replace("\n\n","\n").trim();}
 public static void main(String[] args){
  EndpointPowerTrace quiet=new EndpointPowerTrace();
  quiet.motion("ordinary fold");quiet.arm("ordinary endpoint");Handler.drain();
  check(!quiet.report().contains("ordinary"),"unarmed folds enqueue no endpoint sampler");
  DiagnosticWindow.setDeadline(SystemClock.now+100);
  quiet.motion("armed fold");Handler.drain();
  check(quiet.report().contains("armed fold"),"same path samples while armed");
  advance(101);check(!DiagnosticWindow.active(),"recording expires without another request");
  quiet.motion("expired fold");Handler.drain();
  check(!quiet.report().contains("expired fold"),"expired recording cannot restart a sampler");
  DiagnosticWindow.setDeadline(Long.MAX_VALUE);
  EndpointPowerTrace t=start();String measured=summary(t);t.stop("STOP: trace host unavailable");
  DisplayManagerGlobal.remap();DisplayManagerGlobal.panels[1].state=1;advance(25);
  check(summary(t).equals(measured.replace("IN PROGRESS: ","")),"next mode cannot append OFF observations to prior endpoint");
  check(EndpointWindowTrace.starts==0,"next mode cannot start a stale endpoint window watch");
  advance(4000);check(EndpointWindowTrace.starts==0,"canceled tail never restarts");
  t=start();final EndpointPowerTrace overlap=t;String before=summary(t);
  DisplayManagerGlobal.duringRead=()->overlap.stop("STOP during display read");
  DisplayManagerGlobal.remap();advance(25);
  check(summary(t).equals(before.replace("IN PROGRESS: ","")),"in-flight old sample cannot publish after mode boundary");
  check(EndpointWindowTrace.starts==0,"in-flight remap cannot arm a late window watch");
  t=start();t.motion("MOTION angle=165; route=live");Handler.drain();
  DisplayManagerGlobal.remap();advance(25);
  check(!t.report().contains("IN PROGRESS"),"new motion finalizes the prior endpoint immediately");
  check(summary(t).contains("additional OFF episode=false"),"new episode remap does not contaminate old summary");
  t=start();int canceled=EndpointWindowTrace.cancels;t.motion("MOTION angle=160; route=live");
  t.stop("STOP before queued motion");Handler.drain();advance(25);
  check(EndpointWindowTrace.cancels>canceled&&EndpointWindowTrace.starts==0,"stop revokes queued motion and window work");
  Handler.reset();DisplayManagerGlobal.reset();SystemClock.now+=10000;t=new EndpointPowerTrace();
  final EndpointPowerTrace slow=t;FixedTaskRoute.duringPrepare=()->slow.stop("STOP during task selection");
  t.motion("MOTION angle=140; route=live");Handler.drain();advance(25);
  check(!t.report().contains("interactive=true"),"task selection finishing after stop cannot restart polling");
  System.out.println("EndpointPowerTraceTest: "+checks+" real polling/episode-boundary checks passed (fake Android)");
 }
}
