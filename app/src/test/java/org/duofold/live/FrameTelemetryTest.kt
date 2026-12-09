package org.duofold.live

import org.junit.Assert.*
import org.junit.Test

class FrameTelemetryTest {
 @Test fun consecutiveWindowsCountTheBoundaryIntervalOnce() {
  val owner=Any()
  for(i in 0..200)FrameTelemetry.record(false,owner,1_000_000_000L+i*10_000_000L,300_000,120f)
  val report=FrameTelemetry.report(3_500_000_000)
  assertTrue(report.contains("Cover: 100.0 submitted fps; 0.30 ms draw; 120 Hz requested; 100 intervals / 1000 ms"))
  assertTrue(report.contains("sampleEndedMs=3000; ageMs=500"))
 }
 @Test fun replacingRendererCannotPoolTwoHalfWindows() {
  val first=Any();val second=Any()
  for(i in 0..100)FrameTelemetry.record(false,first,10_000_000_000L+i*10_000_000L,100_000,120f)
  for(i in 101..150)FrameTelemetry.record(false,first,10_000_000_000L+i*10_000_000L,100_000,120f)
  for(i in 0..50)FrameTelemetry.record(false,second,11_510_000_000L+i*10_000_000L,100_000,120f)
  assertTrue(FrameTelemetry.report(12_010_000_000).contains("sampleEndedMs=11000"))
  for(i in 51..100)FrameTelemetry.record(false,second,11_510_000_000L+i*10_000_000L,100_000,120f)
  assertTrue(FrameTelemetry.report(12_510_000_000).contains("sampleEndedMs=12510"))
 }
 @Test fun v2KeepsShortMovementsWithSeparatePrimaryRatesAndMissingSamples(){
  FrameTelemetry.liveSession(30000);val owner=Any()
  for(i in 0..10)FrameTelemetry.record(false,owner,30_020_000_000L+i*10_000_000,100_000,120f,i>=2)
  FrameTelemetry.record(true,owner,30_140_000_000L,100_000,120f)
  FrameTelemetry.liveSession(0)
  val report=FrameTelemetry.report(30_500_000_000L)
  assertTrue(report.contains("session=30000  Cover 11 posts, 100.0 submitted fps, max gap 10 ms, first matching content 40 ms"))
  assertTrue(report.contains("Inner 1 post, unmeasured submitted fps, max gap unmeasured ms, first matching content unmeasured ms"))
 }
 @Test fun recordsSecondaryCommitsOnlyForTheirOwnFold(){
  FrameTelemetry.liveSession(41000)
  FrameTelemetry.secondaryCommit(40990,true,41010)
  FrameTelemetry.secondaryCommit(41000,true,41120)
  FrameTelemetry.secondaryCommit(41000,true,41133)
  FrameTelemetry.secondaryCommit(41000,false,43500)
  FrameTelemetry.liveSession(44000)
  FrameTelemetry.secondaryCommit(41000,false,44002)
  val report=FrameTelemetry.report(44_010_000_000L)
  assertTrue(report.contains("inner own frame +120 ms, cover own frame +2500 ms"))
  assertTrue(report.substringAfter("session=44000").contains("both screens sampled ON: unmeasured"))
  FrameTelemetry.liveSession(0)
 }
 @Test fun nativeShadeAndFirstTexturedContentHaveIndependentTimes(){
  val owner=Any()
  FrameTelemetry.liveSession(61000)
  FrameTelemetry.record(true,owner,61_025_000_000L,0,120f,shade=true)
  val early=FrameTelemetry.report(61_025_000_000L).substringAfter("session=61000")
  assertTrue(early.contains("first matching content unmeasured ms, first native fold shade +25 ms"))
  FrameTelemetry.record(true,owner,61_144_000_000L,0,120f,matched=true)
  FrameTelemetry.liveSession(0)
  assertTrue(FrameTelemetry.report(61_180_000_000L).substringAfter("session=61000")
      .contains("first matching content 144 ms, first native fold shade +25 ms"))
 }
 @Test fun panelsAndLongGapsStaySeparate() {
  val cover=Any();val inner=Any()
  for(i in 0..100)FrameTelemetry.record(false,cover,20_000_000_000L+i*10_000_000L,300_000,120f)
  for(i in 0..50)FrameTelemetry.record(true,inner,20_000_000_000L+i*20_000_000L,2_000_000,120f)
  val report=FrameTelemetry.report(21_000_000_000)
  assertTrue(report.contains("Cover: 100.0 submitted fps"))
  assertTrue(report.contains("Inner: 50.0 submitted fps"))
  for(i in 0..25)FrameTelemetry.record(true,inner,22_000_000_000L+i*20_000_000L,2_000_000,120f)
  assertTrue(FrameTelemetry.report(22_500_000_000).contains("sampleEndedMs=21000; ageMs=1500"))
  assertTrue(report.contains("Duo: use the per-session"))
 }
 @Test fun outgoingDrawsAreMeasuredIndependentlyAcrossReversalAndStalls(){
  FrameTelemetry.liveSession(51000)
  for(i in 0..120)FrameTelemetry.secondaryDraw(51000,51000,false,51_100_000_000L+i*8_333_334L)
  FrameTelemetry.secondaryDraw(51000,51000,false,52_200_000_000L)
  FrameTelemetry.secondaryDraw(51000,52210,true,52_220_000_000L)
  FrameTelemetry.secondaryDraw(51000,52210,true,52_240_000_000L)
  FrameTelemetry.secondaryDraw(51000,51000,false,52_250_000_000L)
  FrameTelemetry.secondaryDraw(51000,52210,false,52_250_000_000L)
  FrameTelemetry.secondaryDraw(50999,52210,true,52_260_000_000L)
  val report=FrameTelemetry.report(52_300_000_000L).substringAfter("session=51000")
  assertTrue(report.contains("Cover no primary glass posts"))
  assertTrue(report.contains("cover 122 draws, 110.0 draws/s, max gap 99 ms, first +100 ms"))
  assertTrue(report.contains("inner 2 draws, 50.0 draws/s, max gap 20 ms, first +10 ms"))
  FrameTelemetry.liveSession(53000)
  FrameTelemetry.secondaryDraw(51000,52210,true,53_001_000_000L)
  assertTrue(FrameTelemetry.report(53_002_000_000L).substringAfter("session=53000")
      .contains("D1 outgoing animation (View draws): unmeasured"))
  FrameTelemetry.liveSession(0)
 }
}
