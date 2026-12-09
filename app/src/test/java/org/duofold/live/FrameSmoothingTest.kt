package org.duofold.live
import org.junit.Assert.*
import org.junit.Test
class FrameSmoothingTest {
 @Test fun directPanelsUseFractionalVsyncIntervalsIncludingMissesAndReversals(){
  for(rate in listOf(120f,90f,60f,30f)){
   val step=(1_000_000_000.0/rate).toLong()
   var previous=0L
   var pose=40f
   for(index in 1..120){
    if(index==50)continue // No buffer was available. The next accepted frame keeps both intervals.
    val vsync=500_000_000L + index*step
    val delta=FrameSmoothing.frameIntervalMs(previous,vsync,rate)
    val frames=if(index==51)2 else 1
    assertEquals(frames*1000f/rate,delta,.0001f)
    val target=if(index<=60)105f else 30f
    val next=FrameSmoothing.handoffStep(pose,target,delta,120f,172f)
    assertTrue(next in minOf(pose,target)..maxOf(pose,target))
    pose=next;previous=vsync
   }
  }
 }
 @Test fun remapGapUsesElapsedTimeInsteadOfDiscarding116ms(){
  val before=120f;val raw=62f
  val delayed=FrameSmoothing.handoffStep(before,raw,166f,120f,172f)
  val ordinary=FrameSmoothing.step(before,raw,50f,120f)
  assertTrue(delayed<ordinary)
  assertTrue(delayed in raw..before)
 }
 @Test fun replayFinalCloseConvergesBeforeImmediateEndpointRemoval(){
  var pose=137f
  for(raw in listOf(62f,28f,18f,9f,5f,4f,0f)){
   pose=FrameSmoothing.handoffStep(pose,raw,32f,120f,172f)
   assertTrue("raw=$raw pose=$pose",pose in raw..raw*1.25f)
  }
  assertEquals(0f,pose,0f)
 }
 @Test fun openingConvergesToConfiguredEndpointAndReversalDoesNotOvershoot(){
  for(open in listOf(165f,172f,178f)){
   var pose=100f
   for(raw in listOf(open-20,open-9,open-4,open)){
    val old=pose;pose=FrameSmoothing.handoffStep(pose,raw,32f,120f,open)
    assertTrue(pose in old..raw);assertTrue(raw-pose<=(open-raw)*.25f+.0001f)
   }
   assertEquals(open,pose,0f)
   val reversed=FrameSmoothing.handoffStep(pose,open-15,32f,120f,open)
   assertTrue(reversed in open-15..pose)
  }
 }
 @Test fun invalidInputAndLongStallsRemainBounded(){
  assertEquals(70f,FrameSmoothing.handoffStep(70f,Float.NaN,100f,120f,172f),0f)
  assertEquals(85f,FrameSmoothing.handoffStep(Float.NaN,85f,17f,120f,172f),0f)
  assertEquals(FrameSmoothing.handoffStep(160f,85f,250f,120f,172f),FrameSmoothing.handoffStep(160f,85f,10000f,120f,172f),0f)
 }
 @Test fun higherSmoothnessAddsLagWithoutOvershoot(){val fast=FrameSmoothing.step(0f,100f,8.33f,12f);val slow=FrameSmoothing.step(0f,100f,8.33f,120f);assertTrue(slow>0f && slow<fast && fast<100f)}
 @Test fun invalidSmoothnessUsesDefault(){assertEquals(120f,FrameSmoothing.sanitize(Float.NaN),0f);assertEquals(12f,FrameSmoothing.sanitize(-1f),0f);assertEquals(120f,FrameSmoothing.sanitize(999f),0f)}

 @Test fun reachesSamePositionAtDifferentRefreshRates(){
  fun run(hz:Int):Float{var a=0f;repeat(hz/5){a=FrameSmoothing.step(a,170f,1000f/hz)};return a}
  assertEquals(run(60),run(120),.02f)
 }
 @Test fun liveV2UsesWallTimeAtLowFpsWithoutChangingNormalGlassMotion(){
  for(ms in listOf(12f,60f,120f)){
   fun elapsed(vararg times:Float):Float=times.fold(15f){pose,dt->FrameSmoothing.liveStep(pose,147f,dt,ms)}
   val normal=elapsed(*FloatArray(12){100f/12})
   val single=elapsed(100f)
   assertEquals(normal,single,.011f)
   assertEquals(single,elapsed(50f,50f),.011f)
   assertEquals(FrameSmoothing.step(15f,147f,16.67f,ms),elapsed(16.67f),.0001f)
   val reversed=FrameSmoothing.liveStep(single,30f,145f,ms)
   assertTrue(reversed in 30f..single)
  }
 }
 @Test fun directionChangesDoNotOvershoot(){var a=100f;repeat(30){a=FrameSmoothing.step(a,20f,8.33f);assertTrue(a in 20f..100f)};val prior=a;a=FrameSmoothing.step(a,150f,8.33f);assertTrue(a in prior..150f)}
 @Test fun initializesWithoutAnimatingFromUnknown(){assertEquals(80f,FrameSmoothing.step(Float.NaN,80f,8f),0f)}
 @Test fun standardCoverStartupStartsFromClosedOnlyWhenEasingApplies(){
  assertEquals(0f,FrameSmoothing.start(Float.NaN,6f,false,true,true),0f)
  assertTrue(FrameSmoothing.start(Float.NaN,13f,false,true,true).isNaN())
  assertTrue(FrameSmoothing.start(Float.NaN,6f,true,true,true).isNaN())
  assertTrue(FrameSmoothing.start(Float.NaN,6f,false,false,true).isNaN())
  assertTrue(FrameSmoothing.start(Float.NaN,6f,false,true,false).isNaN())
 }
 @Test fun establishedAngleNeverRestartsStartupDuringReversal(){
  assertEquals(8f,FrameSmoothing.start(8f,6f,false,true,true),0f)
 }
}
