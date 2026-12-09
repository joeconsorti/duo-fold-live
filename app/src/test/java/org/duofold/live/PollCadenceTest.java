package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;
public class PollCadenceTest {
 @Test public void restingDuoBacksOffButFirstMovementImmediatelyRestoresFastPolls(){
  PollCadence cadence=new PollCadence();
  assertEquals(4,cadence.next(true,false,177,172,false,1000));
  assertEquals(32,cadence.next(true,false,177,172,false,1250));
  assertEquals(32,cadence.next(true,false,177,172,false,5000));
  assertEquals(32,cadence.next(true,false,176,172,false,5032));
  assertEquals(4,cadence.next(true,false,169,172,false,5036));
  assertEquals(4,cadence.next(true,false,169,172,true,5040));
 }
 @Test public void endpointCleanupAndUnknownInputNeverUseIdleCadence(){
  PollCadence cadence=new PollCadence();
  cadence.next(true,false,0,172,false,1000);
  assertEquals(32,cadence.next(true,false,0,172,false,1250));
  assertEquals(4,cadence.next(true,false,0,172,true,1300));
  assertEquals(4,cadence.next(true,false,Float.NaN,172,false,5000));
  assertEquals(4,cadence.next(true,false,4,172,false,6000));
  assertEquals(4,cadence.next(false,false,177,172,false,7000));
 }
 @Test public void boundedEndpointNoiseDoesNotRestartFullRatePolling(){
  for(int endpoint:new int[]{0,178}){
   PollCadence cadence=new PollCadence();
   cadence.next(true,false,endpoint,172,false,1000);
   for(int t=1300;t<3300;t+=32){
    assertEquals(32,cadence.next(true,false,endpoint+((t/32)%2),172,false,t));
   }
   assertEquals(4,cadence.next(true,false,endpoint==0?4:169,172,false,3300));
  }
 }
 @Test public void fastModeYieldsAfterEachCompletedPoll(){assertEquals(1,PollCadence.delay(true,4,false));assertEquals(4,PollCadence.delay(true,0,false));assertEquals(2,PollCadence.delay(true,2,false));}
 @Test public void slowCallsNeverCreateCatchupBursts(){assertEquals(1,PollCadence.delay(true,100,false));}
 @Test public void capturedFrameCanTriggerImmediateHandoff(){assertEquals(0,PollCadence.delay(true,4,true));}
 @Test public void screenOffUsesSlowCadence(){assertEquals(496,PollCadence.delay(false,4,true));}
 @Test public void duoMatchesLiveAtBothEndpointsDuringMotionAndOnUnknownInput(){
  for(float angle:new float[]{0,1,4,85,171,172,180,Float.NaN}){
   assertEquals(4,PollCadence.period(true,false,angle,172));
   assertEquals(PollCadence.period(false,false,angle,172),PollCadence.period(true,false,angle,172));
   assertEquals(4,PollCadence.period(true,true,angle,172));
  }
 }
 @Test public void legacyNativeExperimentRetainsItsCadence(){
  assertEquals(32,PollCadence.period(false,true,0,172));
  assertEquals(16,PollCadence.period(false,true,85,172));
  assertEquals(32,PollCadence.period(false,true,172,172));
 }
}
