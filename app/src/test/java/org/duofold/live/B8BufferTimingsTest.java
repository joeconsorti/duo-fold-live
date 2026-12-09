package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class B8BufferTimingsTest {
 @Test public void missingMeasurementsAreNotZeroLatency(){
  B8BufferTimings t=new B8BufferTimings();
  assertTrue(t.report().contains("renderCallback=unmeasured"));
  t.record(B8BufferTimings.RENDER_CALLBACK,-1);
  assertTrue(t.report().contains("renderCallback=unmeasured"));
 }
 @Test public void isolateRoutineFenceDelayFromOneRemapOutlier(){
  B8BufferTimings t=new B8BufferTimings();
  for(int n=0;n<99;n++)t.record(B8BufferTimings.RELEASE_FENCE,8_000_000);
  t.record(B8BufferTimings.RELEASE_FENCE,150_000_000);
  t.record(B8BufferTimings.RELEASE_DELIVERY,500_000);
  String s=t.report();
  assertTrue(s,s.contains("releaseFence=9.42/<=8.34/150.00 [100]"));
  assertTrue(s,s.contains("releaseDelivery=0.50/<=1.00/0.50 [1]"));
  assertTrue(s,s.contains("renderCallback=unmeasured"));
 }
 @Test public void delayedCallbacksDoNotGetReportedAsGpuOrFenceTime()throws Exception{
  B8BufferTimings t=new B8BufferTimings();
  Thread worker=new Thread(()->{for(int n=0;n<1000;n++)t.record(B8BufferTimings.RENDER_CALLBACK,2_000_000);});
  worker.start();for(int n=0;n<1000;n++)t.record(B8BufferTimings.RENDER_DELIVERY,17_000_000);worker.join();
  String s=t.report();
  assertTrue(s,s.contains("renderCallback=2.00/<=2.00/2.00 [1000]"));
  assertTrue(s,s.contains("renderDelivery=17.00/<=25.00/17.00 [1000]"));
  assertTrue(s,s.contains("releaseFence=unmeasured"));
 }
 @Test public void longStallsStayVisibleWithoutAnUnboundedEventList(){
  B8BufferTimings t=new B8BufferTimings();
  for(int n=0;n<50_000;n++)t.record(B8BufferTimings.RELEASE_CALLBACK,2_000_000_000L);
  assertTrue(t.report().contains("releaseCallback=2000.00/>1000/2000.00 [50000]"));
  assertTrue(t.report().length()<700);
 }
 @Test public void queuedWorkerDoesNotBecomeHardwareFenceDelay(){
  B8BufferTimings t=new B8BufferTimings();
  t.releaseReady(100_000_000,120_000_000,120_500_000,101_000_000);
  String s=t.releaseReport();
  assertTrue(s,s.contains("workerQueue=20.00/<=25.00/20.00 [1]"));
  assertTrue(s,s.contains("workerWait=0.50/<=1.00/0.50 [1]"));
  assertTrue(s,s.contains("signalAfterCallback=1.00/<=1.00/1.00 [1]"));
  assertTrue(s,s.contains("wakeAfterReady=0.50/<=1.00/0.50 [1]"));
 }
 @Test public void lateFenceAndLateWorkerWakeRemainDistinguishable(){
  B8BufferTimings t=new B8BufferTimings();
  t.releaseReady(100_000_000,100_100_000,134_000_000,113_000_000);
  String s=t.releaseReport();
  assertTrue(s,s.contains("workerQueue=0.10/<=1.00/0.10 [1]"));
  assertTrue(s,s.contains("signalAfterCallback=13.00/<=16.67/13.00 [1]"));
  assertTrue(s,s.contains("wakeAfterReady=21.00/<=25.00/21.00 [1]"));
 }
 @Test public void missingOrFutureSignalIsNotZeroHardwareLatency(){
  B8BufferTimings t=new B8BufferTimings();
  for(long signal:new long[]{-1,Long.MAX_VALUE,200_000_000})t.releaseReady(100_000_000,101_000_000,102_000_000,signal);
  String s=t.releaseReport();
  assertTrue(s,s.contains("signalKnown=0 unknown=3"));
  assertTrue(s,s.contains("signalAfterCallback=unmeasured"));
  assertTrue(s,s.contains("workerQueue=1.00/<=1.00/1.00 [3]"));
 }
 @Test public void fenceAlreadySignaledBeforeCallbackIsKnownZeroRemainingWait(){
  B8BufferTimings t=new B8BufferTimings();
  t.releaseReady(100_000_000,101_000_000,102_000_000,99_000_000);
  t.releaseDelivered(90_000_000,104_000_000,99_000_000);
  String s=t.releaseReport();
  assertTrue(s,s.contains("signalAfterCallback=0.00/<=1.00/0.00 [1]"));
  assertTrue(s,s.contains("signalToMain=5.00/<=8.34/5.00 [1]"));
  assertTrue(s,s.contains("bufferHeld=14.00/<=16.67/14.00 [1]"));
 }
 @Test public void pendingGpuFenceNeverInflatesFastGpuSampleCount(){
  B8BufferTimings t=new B8BufferTimings();
  t.renderFence(100_000_000,102_000_000,101_000_000);
  t.renderFence(100_000_000,102_000_000,Long.MAX_VALUE);
  t.renderFence(100_000_000,102_000_000,-1);
  t.renderFence(100_000_000,102_000_000,99_000_000);
  String s=t.gpuReport();
  assertTrue(s,s.contains("ready=1 pending=1 unknown=2"));
  assertTrue(s,s.contains("gpuReady=1.00/<=1.00/1.00 [1]"));
  assertTrue(s,s.contains("pending completion time unmeasured"));
 }
 @Test public void diagnosticRowsSurviveExistingBoundedHistory(){
  B8BufferTimings t=new B8BufferTimings();
  for(int k=0;k<=B8BufferTimings.GPU_READY;k++)for(int n=0;n<50_000;n++)t.record(k,2_000_000_000L);
  String row="BUFFER_RELEASE panel=Cover mode=duo physical=local:4630947123231501204 "+t.releaseReport()+"; "+t.gpuReport()+"; releaseToDraw includes vsync/eligibility; software evidence";
  assertTrue("row length="+row.length(),row.length()<1200);
  B8CaptureHistory history=new B8CaptureHistory();
  history.add(1,2,row);
  assertTrue(history.report(),history.report().contains("software evidence"));
  assertFalse(history.report().contains("[truncated]"));
 }
}
