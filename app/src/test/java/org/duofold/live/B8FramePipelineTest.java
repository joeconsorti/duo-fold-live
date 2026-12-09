package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;

public class B8FramePipelineTest {
 @Test public void bufferWaitIgnoresLatchCompletionAndInputUntilRelease(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);p.submitted(a);
  long miss=p.begin(108);p.discard(miss);p.awaitBuffer();
  assertFalse(p.canBegin());p.latched(a);assertFalse(p.canBegin());
  assertTrue(p.complete(a));assertFalse(p.canBegin());
  p.bufferAvailable();assertTrue(p.canBegin());
  long b=p.begin(116);p.bufferAvailable();assertFalse(p.canBegin());
  p.submitted(b);assertTrue(p.canBegin());
 }
 @Test public void releaseNeverBypassesOutstandingPresentationLimit(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);p.submitted(a);
  long b=p.begin(108);p.submitted(b);p.awaitBuffer();p.bufferAvailable();
  assertFalse(p.canBegin());assertTrue(p.complete(a));assertTrue(p.canBegin());
  assertTrue(p.contains(b));
 }
 @Test public void submissionAllowsNextVsyncWithoutWaitingForLatch(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);
  assertFalse(p.canBegin());p.submitted(a);assertTrue(p.canBegin());
  assertTrue(p.pending());assertEquals(8,p.oldestAge(108));
  long b=p.begin(108);p.submitted(b);assertFalse(p.canBegin());
  // Delayed or duplicate latch callbacks cannot remove the outstanding bound.
  p.latched(a);p.latched(b);assertFalse(p.canBegin());
  assertTrue(p.complete(a));assertTrue(p.canBegin());
  long c=p.begin(116);p.submitted(b);p.latched(a);assertFalse(p.canBegin());
  p.discard(c);assertTrue(p.complete(b));assertFalse(p.pending());
 }
 @Test public void latchAllowsOverlapWhileCompletionRemainsIndependent(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);
  assertFalse(p.canBegin());p.latched(a);assertTrue(p.canBegin());
  long b=p.begin(117);p.latched(b);assertFalse(p.canBegin());
  assertEquals(40,p.oldestAge(140)); // newer submissions cannot reset the watchdog
  assertTrue(p.complete(a));assertTrue(p.canBegin());
  assertEquals(23,p.oldestAge(140));assertTrue(p.complete(b));assertFalse(p.pending());
 }
 @Test public void outOfOrderOrDuplicateCompletionCannotRegressEvidence(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);p.latched(a);long b=p.begin(117);
  assertTrue(p.complete(b));assertFalse(p.complete(a));assertFalse(p.complete(b));
  assertTrue(p.canBegin());assertEquals(0,p.oldestAge(200));
 }
 @Test public void lateLatchCannotUnblockAnotherGpuDraw(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);p.complete(a);long b=p.begin(117);
  p.latched(a);assertFalse(p.canBegin());p.discard(a);assertFalse(p.canBegin());
  p.discard(b);assertTrue(p.canBegin());assertFalse(p.complete(b));
 }
 @Test public void rejectedFrameFreesPacingWithoutAcknowledgingIt(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);p.discard(a);
  assertFalse(p.contains(a));assertFalse(p.pending());assertFalse(p.complete(a));
  long b=p.begin(117);assertTrue(b>a);assertTrue(p.contains(b));
 }
 @Test(expected=IllegalStateException.class) public void gpuWorkCannotOverlap(){
  B8FramePipeline p=new B8FramePipeline();p.begin(100);p.begin(117);
 }
 @Test(expected=IllegalStateException.class) public void outstandingPresentationsAreBounded(){
  B8FramePipeline p=new B8FramePipeline();long a=p.begin(100);p.latched(a);long b=p.begin(117);p.latched(b);p.begin(134);
 }
}
