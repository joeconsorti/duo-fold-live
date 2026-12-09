package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class HingeDepartureStartTest {
 private static int read(HingeDepartureStart h,float raw,long t){return h.update(true,raw,raw,t,t,2,172,true);}

 @Test public void bothEndpointsNeedTwoDistinctFreshDirectionalSamples(){
  for(boolean opening:new boolean[]{false,true}){
   HingeDepartureStart h=new HingeDepartureStart();
   int direction=opening?1:2;float end=opening?0:180;int d=opening?1:-1;
   assertEquals(0,read(h,end,100));
   assertEquals(0,read(h,end+d,116));
   assertEquals(0,read(h,end+d,120));
   assertEquals(0,read(h,end+2*d,120));
   assertEquals(direction,read(h,end+2*d,136));
   assertEquals(direction,read(h,end+2*d,150));
   assertEquals(0,read(h,opening?4:169,166));
  }
 }
 @Test public void rawAloneCannotBreakClosedOrUnknownPosture(){
  HingeDepartureStart h=new HingeDepartureStart();read(h,0,100);
  assertEquals(0,h.update(true,1,0,110,110,2,172,true));
  assertEquals(0,h.update(true,2,0,120,120,2,172,true));
  assertEquals(0,h.update(true,3,Float.NaN,130,130,2,172,true));
  assertEquals(0,read(h,3,140));
 }
 @Test public void reversalQuietStaleAndLockRequireANewEndpoint(){
  for(int reason=0;reason<4;reason++){
   HingeDepartureStart h=new HingeDepartureStart();read(h,180,100);read(h,179,104);
   assertEquals(2,read(h,178,108));
   int result=reason==0?read(h,179,112):reason==1?read(h,178,365):
    reason==2?h.update(true,177,177,110,275,2,172,true):h.update(false,177,177,112,112,2,172,true);
   assertEquals(0,result);assertEquals(0,read(h,175,380));
  }
 }
 @Test public void normalFastMovementDoesNotWaitForASecondSample(){
  HingeDepartureStart h=new HingeDepartureStart();read(h,180,100);
  assertEquals(0,read(h,168,102));
  assertEquals(0,read(h,165,104));
 }
 @Test public void observedFlatAndClosedOffsetsCanArmUnderNativeEndpointProof(){
  for(boolean opening:new boolean[]{false,true}){
   HingeDepartureStart h=new HingeDepartureStart();
   int dir=opening?1:2,step=opening?1:-1;float anchor=opening?1f:178f;
   for(int t=100;t<=700;t+=50)
    assertEquals(0,h.update(true,anchor,opening?0f:anchor,t,t,2,172,true,dir));
   assertEquals(dir,h.direction());assertEquals(anchor,h.restingAngle(),0);
   HingeStartupPulse pulse=new HingeStartupPulse();pulse.armAt(h.direction(),h.restingAngle(),2,172);
   assertFalse(pulse.sample(anchor,703,703));
   assertTrue(pulse.sample(anchor+step,706,706));
   assertEquals(0,h.update(true,anchor+step,anchor+step,706,706,2,172,true,0));
   assertEquals(dir,h.update(true,anchor+2*step,anchor+2*step,715,715,2,172,true,0));
   assertEquals(anchor,h.restingAngle(),0);
  }
 }
 @Test public void intermediateOrUnprovenPlateausAndRepeatedOldReadsCannotArm(){
  for(float value:new float[]{178,1,75}){
   HingeDepartureStart h=new HingeDepartureStart();
   for(int t=100;t<=800;t+=25)h.update(true,value,value,t,t,2,172,true,0);
   assertEquals(0,h.direction()); // partial hold or unverified posture
   for(int t=900;t<=1600;t+=25)
    h.update(true,value,value,t,t,2,172,true,value==1?2:1);
   assertEquals(0,h.direction()); // wrong native role or out of the endpoint band
   for(int t=1800;t<=1950;t+=10)h.update(true,value,value,1800,t,2,172,true,value==1?1:2);
   assertEquals(0,h.direction());
  }
  HingeDepartureStart creeping=new HingeDepartureStart();
  for(int t=100;t<=1000;t+=25)creeping.update(true,179-(t-100)/125,179-(t-100)/125,t,t,2,172,true,2);
  assertEquals(0,creeping.direction());
 }
 @Test public void restAndNoiseDoNotCreateAContinuousNotifier(){
  HingeStartupPulse p=new HingeStartupPulse();
  p.configure(true,0,2,172,false);
  for(int t=1;t<5000;t++)assertFalse(p.sample(0,t,t));
  assertTrue(p.sample(1,5000,5000));assertFalse(p.sample(1,5001,5001));
  assertTrue(p.sample(2,5002,5002));assertTrue(p.sample(5,5003,5003));
  for(int t=5004;t<5200;t++){p.configure(true,t%2,2,172,false);assertFalse(p.sample(t%2,t,t));}
  assertFalse(p.sample(0,5300,5300));assertTrue(p.sample(1,5310,5310));
  p.configure(true,180,2,172,false);
  assertFalse(p.sample(179,5400,5600));assertTrue(p.sample(179,5600,5600));assertTrue(p.sample(178,5610,5610));
  p.configure(true,178,2,172,true);assertFalse(p.sample(168,5620,5620));
 }
}
