package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;
public class FoldRotationPolicyTest {
 @Test public void verifiedDepartureSurvivesRemapSampleGapWithinReaderLease(){
  assertTrue(FoldRotationPolicy.departureInputAlive(false,true,1000,1000,1010));
  assertTrue(FoldRotationPolicy.departureInputAlive(true,false,1000,2690,2700));
  assertFalse(FoldRotationPolicy.departureInputAlive(false,false,1000,2690,2700));
  assertFalse(FoldRotationPolicy.departureInputAlive(true,false,1000,2990,3001));
  assertFalse(FoldRotationPolicy.departureInputAlive(true,false,3000,1000,3501));
  assertFalse(FoldRotationPolicy.departureInputAlive(true,false,5000,1000,3000));
 }
 @Test public void pauseUnwindDissolveAndResumeAtPartialAnglesInBothModes(){
  for(int mode:new int[]{0,2})for(float angle:new float[]{40,120})for(boolean movement:new boolean[]{false,true}){
   FoldRotationPolicy rotation=new FoldRotationPolicy();HingePausePolicy pause=new HingePausePolicy();
   for(long t=1000;t<=1700;t+=50){
    // Start on the outgoing panel; later samples below simulate remapping.
    pause.update(true,t,t,angle,172,angle<90?2:1,mode,movement,true);
    assertTrue(rotation.update(t,FoldRotationPolicy.animationEnabled(true,true,true,pause.settled(t),mode==2,false),true,angle,172));
   }
   assertTrue(pause.held());assertFalse(pause.settled(1979));assertTrue(pause.settled(1980));
   // Duo's dissolve can outlive the hinge unwind; rotation releases with coverage.
   assertEquals(mode==2,rotation.update(1980,FoldRotationPolicy.animationEnabled(true,true,true,true,mode==2,false),true,angle,172));
   assertFalse(rotation.update(2250,FoldRotationPolicy.animationEnabled(true,true,true,true,false,false),true,angle,172));
   pause.update(true,2300,2300,angle+4.99f,172,1,mode,movement,true);assertTrue(pause.held());
   assertFalse(rotation.update(2300,FoldRotationPolicy.animationEnabled(true,true,true,pause.settled(2300),false,false),true,angle+4.99f,172));
   pause.update(true,2350,2350,angle+5f,172,1,mode,movement,true);assertEquals(!movement,pause.held());
   assertEquals(movement,rotation.update(2350,FoldRotationPolicy.animationEnabled(true,true,true,pause.settled(2350),false,false),true,angle+5f,172));
   float opposite=angle<90?91:89;pause.update(true,2400,2400,opposite,172,1,mode,movement,true);assertEquals(mode==2&&!movement,pause.held());
   assertEquals(mode!=2||movement,rotation.update(2400,FoldRotationPolicy.animationEnabled(true,true,true,pause.settled(2400),false,false),true,opposite,172));
   assertFalse(rotation.update(2450,true,true,172,172));
  }
 }
 @Test public void startingDisabledCannotBlockMidAngleAnimation(){
  FoldRotationPolicy p=new FoldRotationPolicy();assertFalse(p.update(0,false,false,Float.NaN,172));
  assertTrue(p.update(10,true,true,90,172));assertFalse(p.update(20,false,true,90,172));
  assertTrue(p.update(30,true,true,95,172));
 }
 @Test public void offLockedThermalAndProbeNeverAcquireEvenWithRetainedScene(){
  assertFalse(FoldRotationPolicy.animationEnabled(false,true,true,false,true,false));
  assertFalse(FoldRotationPolicy.animationEnabled(true,false,true,false,true,false));
  assertFalse(FoldRotationPolicy.animationEnabled(true,true,false,false,true,false));
  assertFalse(FoldRotationPolicy.animationEnabled(true,true,true,false,true,true));
 }
 @Test public void unfoldsAndReleasesAtEndpoint(){FoldRotationPolicy p=new FoldRotationPolicy();assertFalse(p.update(0,true,true,0,172));assertTrue(p.update(10,true,true,4,172));assertTrue(p.update(200,true,true,100,172));assertFalse(p.update(300,true,true,172,172));assertFalse(p.update(749,true,true,179,172));assertFalse(p.update(750,true,true,179,172));}
 @Test public void foldsAndRestoresAtClosedEndpoint(){FoldRotationPolicy p=new FoldRotationPolicy();assertFalse(p.update(0,true,true,179,172));assertTrue(p.update(10,true,true,170,172));assertFalse(p.update(100,true,true,0,172));assertFalse(p.update(550,true,true,0,172));}
 @Test public void reversalRetainsHold(){FoldRotationPolicy p=new FoldRotationPolicy();p.update(0,true,true,40,172);p.update(10,true,true,179,172);assertTrue(p.update(200,true,true,150,172));assertTrue(p.update(600,true,true,60,172));}
 @Test public void staleAnglesReleaseAndFreshAnimationCanRearm(){FoldRotationPolicy p=new FoldRotationPolicy();assertTrue(p.update(0,true,true,50,172));assertTrue(p.update(50,true,false,50,172));assertFalse(p.update(1550,true,false,50,172));assertTrue(p.update(1560,true,true,50,172));p.update(1570,true,true,179,172);assertTrue(p.update(1580,true,true,150,172));}
 @Test public void stoppedOrLockedDeviceReleases(){FoldRotationPolicy p=new FoldRotationPolicy();p.update(0,true,true,50,172);assertFalse(p.update(10,false,true,50,172));}
 @Test public void freshAnimationRemainsLockedPastThirtySeconds(){FoldRotationPolicy p=new FoldRotationPolicy();p.update(0,true,true,50,172);assertTrue(p.update(30000,true,true,50,172));assertTrue(p.update(30001,true,true,50,172));p.update(30002,true,true,0,172);assertTrue(p.update(30003,true,true,10,172));}
 @Test public void invalidAnglesRelease(){FoldRotationPolicy p=new FoldRotationPolicy();p.update(0,true,true,50,172);assertTrue(p.update(10,true,true,Float.NaN,172));assertFalse(p.update(1510,true,true,Float.NaN,172));}
 @Test public void handoffGapDoesNotUnlock(){FoldRotationPolicy p=new FoldRotationPolicy();assertTrue(p.update(0,true,true,80,172));assertTrue(p.update(100,true,false,80,172));assertTrue(p.update(900,true,true,150,172));assertFalse(p.update(1000,true,true,179,172));assertFalse(p.update(1450,true,true,179,172));}
 @Test public void configuredOpenThresholdReleasesImmediately(){for(float open:new float[]{165,172,179}){FoldRotationPolicy p=new FoldRotationPolicy();assertTrue(p.update(0,true,true,100,open));assertFalse(p.update(1,true,true,open,open));}}
 @Test public void configuredClosedAngleReleasesImmediately(){FoldRotationPolicy p=new FoldRotationPolicy();assertTrue(p.update(0,true,true,20,172));assertFalse(p.update(1,true,true,FoldThreshold.effectiveAngle(2,2),172));}
 @Test public void endpointJitterDoesNotReacquire(){FoldRotationPolicy p=new FoldRotationPolicy();assertFalse(p.update(0,true,true,0,172));assertFalse(p.update(1,true,true,.4f,172));assertFalse(p.update(2,true,true,179,172));}
}
