package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;

public class OutgoingPrefetchPolicyTest {
 private int step(OutgoingPrefetchPolicy p,long t,float angle){return p.update(t,t,angle,2,172,true,false);}
 @Test public void opensAtThreeWithoutChangingTheFourDegreeAnimationGate(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();ClosedHingeGate gate=new ClosedHingeGate();
  assertEquals(0,step(p,1000,0));assertEquals(1,step(p,1100,3));
  assertEquals(0,gate.filter(3,2,true,true),0);assertEquals(4,gate.filter(4,2,true,true),0);
 }
 @Test public void closesAt170WithoutChangingThe169DegreeAnimationGate(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();OpenHingeGate gate=new OpenHingeGate();
  assertEquals(0,step(p,1000,178));assertEquals(0,step(p,1050,171));assertEquals(2,step(p,1100,170));
  assertEquals(172,gate.filter(170,172,true,true),0);assertEquals(169,gate.filter(169,172,true,true),0);
 }
 @Test public void noIdleCapturesOrMidTravelInitialization(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();
  for(int t=1000;t<2000;t+=4)assertEquals(0,step(p,t,0));
  p.reset();for(float a:new float[]{90,3,170,90})assertEquals(0,step(p,2200,a));
 }
 @Test public void fastFoldsSkippingTheEarlyBandUseNormalCapture(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);assertEquals(0,step(p,1100,6));
  step(p,2000,178);assertEquals(0,step(p,2100,168));
 }
 @Test public void repeatedRepliesCannotCreateMoreCaptureJobs(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);assertEquals(1,step(p,1100,3));
  for(int t=1104;t<1450;t+=4)assertEquals(0,step(p,t,3));
  assertEquals(0,step(p,1451,3));assertFalse(p.valid(1451));
  assertEquals(0,step(p,2000,3));
 }
 @Test public void reversingEitherDirectionInvalidatesTheSnapshot(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);step(p,1100,3);
  step(p,1150,2);assertFalse(p.valid(1150));
  step(p,2200,178);step(p,2300,170);step(p,2350,171);assertFalse(p.valid(2350));
 }
 @Test public void continuedRealMotionPreservesAnInFlightCapture(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);step(p,1100,3);
  assertEquals(0,p.update(1200,1200,8,2,172,true,true));assertTrue(p.valid(1200));
 }
 @Test public void rapidJitterDoesNotContinuouslyScreenshot(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);step(p,1100,3);
  for(int t=1200;t<2100;t+=100){step(p,t,0);assertEquals(0,step(p,t+1,3));}
  step(p,2200,0);assertEquals(1,step(p,2201,3));
 }
 @Test public void staleFutureUnknownOrDisabledInputInvalidatesAndRequiresAnEndpoint(){
  for(int scenario=0;scenario<5;scenario++){
   OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);step(p,1100,3);
   p.update(1200,scenario==0?1050:scenario==1?1201:scenario==2?0:1200,scenario==3?Float.NaN:3,2,172,scenario!=4,false);
   assertFalse(p.valid(1200));assertEquals(0,step(p,1300,3));
  }
 }
 @Test public void cacheExpiresAndAJoinHasBothAnAgeAndAWaitBound(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();step(p,1000,0);step(p,1100,3);
  assertTrue(p.valid(1450));assertFalse(p.valid(1451));assertFalse(p.valid(1099));
  assertEquals(1400,p.deadline(1150));assertEquals(1450,p.deadline(1400));
 }
 @Test public void configuredThresholdsKeepTheOneDegreeLead(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();
  p.update(1000,1000,0,5,175,true,false);assertEquals(1,p.update(1100,1100,6,5,175,true,false));
  p.update(2200,2200,178,5,175,true,false);assertEquals(2,p.update(2300,2300,173,5,175,true,false));
 }
 @Test public void activeSessionsCannotArmAnotherAttempt(){
  OutgoingPrefetchPolicy p=new OutgoingPrefetchPolicy();
  p.update(1000,1000,0,2,172,true,true);assertEquals(0,step(p,1100,3));
 }
}
