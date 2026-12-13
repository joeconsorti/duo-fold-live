package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiveIncomingStreamPolicyTest {
 @Test public void latePixelsCannotCrossRemapRotationModeStopOrReenable(){
  for(String replacement:new String[]{"other-session","other-physical","rotated",""}){
   LiveIncomingStreamPolicy p=new LiveIncomingStreamPolicy();p.configure("session:inner:2448x1848:0",30);
   long ticket=p.beginNanos(1000 * 1_000_000L);assertTrue(ticket>0);
   p.configure(replacement,30);assertEquals(0,p.beginNanos(1100 * 1_000_000L));
   p.configure("session:inner:2448x1848:0",30);
   assertFalse(p.completeNanos(ticket, 1200 * 1_000_000L));
   assertTrue(p.beginNanos(1201 * 1_000_000L)>ticket);
  }
 }
 @Test public void repeatedPollsDoNotQueueCapturesAndSlowFramesNeverCatchUp(){
  LiveIncomingStreamPolicy p=new LiveIncomingStreamPolicy();p.configure("incoming",30);
  long ticket=p.beginNanos(1000 * 1_000_000L);
  for(long now=1001;now<1250;now++)assertEquals(0,p.beginNanos(now * 1_000_000L));
  assertTrue(p.completeNanos(ticket, 1250 * 1_000_000L));assertEquals(0,p.beginNanos(1250 * 1_000_000L));
  long next=p.beginNanos(1251 * 1_000_000L);assertTrue(next>ticket);
  assertFalse(p.completeNanos(ticket, 1252 * 1_000_000L));assertEquals(0,p.beginNanos(1300 * 1_000_000L));
  assertTrue(p.completeNanos(next, 1300 * 1_000_000L));
 }
 @Test public void fpsCapAndFailureBackoffBoundWork(){
  LiveIncomingStreamPolicy p=new LiveIncomingStreamPolicy();p.configure("incoming",15);
  long ticket=p.beginNanos(1000 * 1_000_000L);assertTrue(p.completeNanos(ticket, 1005 * 1_000_000L));
  assertEquals(0,p.beginNanos(1065 * 1_000_000L));ticket=p.beginNanos(1067 * 1_000_000L);assertTrue(ticket>0);
  assertTrue(p.completeNanos(ticket, 1070 * 1_000_000L));p.failedNanos(1070 * 1_000_000L);
  assertEquals(0,p.beginNanos(1131 * 1_000_000L));assertTrue(p.beginNanos(1134 * 1_000_000L)>0);
  assertEquals(30,LiveIncomingStreamPolicy.fps(120,0));assertEquals(15,LiveIncomingStreamPolicy.fps(120,1));assertEquals(12,LiveIncomingStreamPolicy.fps(12,1));
 }
 @Test public void isolatedMissRetriesOnNextSlotAndPersistentFailuresBackOff(){
  for(int fps:new int[]{12,30,60,90,120}){
   LiveIncomingStreamPolicy p=new LiveIncomingStreamPolicy();p.configure("inner",fps);
   long now=1_000_000_000L,frame=now/fps;
   for(int streak=0;streak<6;streak++){
    long ticket=p.beginNanos(now);
    assertTrue(p.completeNanos(ticket,now+2_000_000L));
    p.failedNanos(now+2_000_000L);
    long retry=streak==0?now+frame:now+2_000_000L+Math.min(100_000_000L,frame<<streak);
    assertEquals(0,p.beginNanos(retry-1_500_000L));
    now=retry;
   }
   assertTrue(p.completeNanos(p.beginNanos(now),now+2_000_000L));
   p.accepted();now+=frame;
   assertTrue(p.completeNanos(p.beginNanos(now),now+2_000_000L));p.failedNanos(now+2_000_000L);
   assertTrue(p.beginNanos(now+frame)>0);
  }
 }
 @Test public void admitsEveryNominalVsyncWhenCaptureCompletesWithinBudget(){
  for(int fps:new int[]{30,60,90,120}){
   LiveIncomingStreamPolicy policy=new LiveIncomingStreamPolicy();
   policy.configure("inner",fps);
   for(int tick=0;tick<fps*10;tick++){
    long timestamp=1_000_000_000L+tick*1_000_000_000L/fps;
    long ticket=policy.beginNanos(timestamp);
    assertTrue("missed tick "+tick+" at "+fps,ticket>0);
    assertTrue(policy.completeNanos(ticket,timestamp+2_000_000));
    assertEquals(0,policy.beginNanos(timestamp+2_500_000));
   }
  }
 }
 @Test public void unevenVsyncKeepsPhaseAtMatchedAndLowerCaptureRates(){
  for(int fps:new int[]{60,90,120}){
   LiveIncomingStreamPolicy policy=new LiveIncomingStreamPolicy();
   policy.configure("inner",fps);
   int accepted=0;
   for(int tick=0;tick<3600;tick++){
    long arrival=2_000_000_000L+(long)tick*1_000_000_000L/120+(tick%2==0?-150_000:150_000);
    long ticket=policy.beginNanos(arrival);
    if(ticket!=0){accepted++;assertTrue(policy.completeNanos(ticket,arrival+2_000_000));}
   }
   assertEquals(fps*30,accepted);
  }
 }
 @Test public void idleDoesNotStartWorkAndStaleTexturesExpire(){
  LiveIncomingStreamPolicy p=new LiveIncomingStreamPolicy();assertEquals(0,p.beginNanos(1000 * 1_000_000L));
  p.configure("incoming",30);long ticket=p.beginNanos(1000 * 1_000_000L);p.configure("",30);
  assertFalse(p.completeNanos(ticket, 1005 * 1_000_000L));assertEquals(0,p.beginNanos(9000 * 1_000_000L));
  assertTrue(LiveIncomingStreamPolicy.fresh(1000,1250));assertFalse(LiveIncomingStreamPolicy.fresh(1000,1251));assertFalse(LiveIncomingStreamPolicy.fresh(1000,999));
  assertEquals(612,LiveIncomingStreamPolicy.captureSide(2448,25));assertEquals(493,LiveIncomingStreamPolicy.captureSide(1972,25));assertEquals(640,LiveIncomingStreamPolicy.captureSide(2448,100));
 }
}
