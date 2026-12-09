package org.duofold.live.experimental.b8;

import java.util.ArrayList;
import java.util.Comparator;
import org.junit.Test;
import static org.junit.Assert.*;

/** Deterministic scheduling replay: no sleeps or wall-time performance claims. */
public class LiveB8TickSchedulerTest {
 static final class Job implements LiveB8TickScheduler.Ticket {
  final long due;final Runnable work;boolean canceled;
  Job(long due,Runnable work){this.due=due;this.work=work;}
  public void cancel(){canceled=true;}
 }
 static final class Loop implements LiveB8TickScheduler.Queue {
  long now;final ArrayList<Job> jobs=new ArrayList<>();
  public LiveB8TickScheduler.Ticket post(Runnable work,long delay){assertTrue(delay>=0);Job j=new Job(now+delay,work);jobs.add(j);return j;}
  Job next(){return jobs.stream().filter(j->!j.canceled).min(Comparator.comparingLong(j->j.due)).orElse(null);}
  void step(){Job j=next();assertNotNull(j);jobs.remove(j);now=Math.max(now,j.due);j.work.run();}
  long queued(){return jobs.stream().filter(j->!j.canceled).count();}
 }
 @Test public void newInputPreemptsPeriodicWaitAndNeverQueuesTwice(){
  Loop l=new Loop();ArrayList<Long> ran=new ArrayList<>();LiveB8TickScheduler p=new LiveB8TickScheduler(l,()->l.now,()->ran.add(l.now),()->true);
  p.wake();l.step();assertEquals(25,l.next().due);
  l.now=1;for(int i=0;i<1000;i++)p.wake();assertEquals(1,l.queued());assertEquals(8,l.next().due);
  l.step();assertEquals(java.util.Arrays.asList(0L,8L),ran);assertEquals(33,l.next().due);
  p.close();assertEquals(0,l.queued());
 }
 @Test public void motionAfterIdleHasNoExtraTwentyFiveMillisecondWait(){
  Loop l=new Loop();LiveB8TickScheduler p=new LiveB8TickScheduler(l,()->l.now,()->{},()->true);
  p.wake();l.step();l.now=20;p.wake();assertEquals(20,l.next().due);l.step();p.close();
 }
 @Test public void slowChecksCoalesceAllArrivalsIntoOneNewestState(){
  Loop l=new Loop();int[] input={0},runs={0};ArrayList<Integer> seen=new ArrayList<>();LiveB8TickScheduler[] holder=new LiveB8TickScheduler[1];
  holder[0]=new LiveB8TickScheduler(l,()->l.now,()->{
   seen.add(input[0]);
   if(runs[0]++==0){for(int i=1;i<=100;i++){l.now++;input[0]=i;holder[0].wake();}assertEquals(0,l.queued());}
  },()->true);
  holder[0].wake();l.step();assertEquals(1,l.queued());assertEquals(100,l.next().due);
  l.step();assertEquals(java.util.Arrays.asList(0,100),seen);assertEquals(125,l.next().due);holder[0].close();
 }
 @Test public void canceledTimerCannotRunAnObsoleteCheck(){
  Loop l=new Loop();int[] calls={0};LiveB8TickScheduler p=new LiveB8TickScheduler(l,()->l.now,()->calls[0]++,()->true);
  p.wake();l.step();Job old=l.next();l.now=10;p.wake();old.work.run();assertEquals(1,calls[0]);
  l.step();assertEquals(2,calls[0]);p.close();old.work.run();assertEquals(2,calls[0]);p.wake();assertEquals(0,l.queued());
 }
 @Test public void closeDuringCheckDoesNotRescheduleShutdownWorker(){
  Loop l=new Loop();LiveB8TickScheduler[] holder=new LiveB8TickScheduler[1];
  holder[0]=new LiveB8TickScheduler(l,()->l.now,()->{holder[0].wake();holder[0].close();},()->true);
  holder[0].wake();l.step();assertEquals(0,l.queued());
 }
 @Test public void watchdogContinuesWithoutIncomingEvents(){
  Loop l=new Loop();ArrayList<Long> ran=new ArrayList<>();LiveB8TickScheduler p=new LiveB8TickScheduler(l,()->l.now,()->ran.add(l.now),()->true);
  p.wake();for(int i=0;i<4;i++)l.step();assertEquals(java.util.Arrays.asList(0L,25L,50L,75L),ran);p.close();
 }
 @Test public void settledEndpointParksUntilNewInputAndTeardownKeepsItsWatchdog(){
  Loop loop=new Loop();boolean[] pending={false};int[] checks={0};
  LiveB8TickScheduler scheduler=new LiveB8TickScheduler(loop,()->loop.now,()->checks[0]++,()->pending[0]);
  scheduler.wake();loop.step();
  assertEquals(1,checks[0]);assertEquals(0,loop.queued());
  loop.now=60000;pending[0]=true;scheduler.wake();
  assertEquals(60000,loop.next().due);loop.step();
  assertEquals(60025,loop.next().due);loop.step();
  pending[0]=false;loop.step();assertEquals(0,loop.queued());
  scheduler.close();
 }

}
