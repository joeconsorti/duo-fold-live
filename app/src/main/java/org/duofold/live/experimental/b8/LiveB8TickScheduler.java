package org.duofold.live.experimental.b8;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

/** One serialized check, with a coalesced wake-up for new input/readiness.
 * Slow checks consume the newest state once; they never queue a replay burst. */
final class LiveB8TickScheduler implements AutoCloseable {
 interface Ticket { void cancel(); }
 interface Queue { Ticket post(Runnable work,long delayMs); }
 private static final long WATCHDOG_MS=25, MIN_INTERVAL_MS=8;
 private final Queue queue;
 private final LongSupplier clock;
 private final Runnable check;
 private final BooleanSupplier needsWatchdog;
 private Ticket pending;
 private long generation,due,lastStart=Long.MIN_VALUE;
 private boolean running,urgent,closed;

 LiveB8TickScheduler(ScheduledExecutorService worker,LongSupplier clock,Runnable check,BooleanSupplier needsWatchdog){
  this((work,delay)->{
   java.util.concurrent.ScheduledFuture<?> future=worker.schedule(work,delay,TimeUnit.MILLISECONDS);
   return ()->future.cancel(false);
  },clock,check,needsWatchdog);
 }
 LiveB8TickScheduler(Queue queue,LongSupplier clock,Runnable check,BooleanSupplier needsWatchdog){
  this.queue=queue;this.clock=clock;this.check=check;this.needsWatchdog=needsWatchdog;
 }
 synchronized void wake(){
  if(closed)return;
  if(running){urgent=true;return;}
  schedule(nextDelay());
 }
 private long nextDelay(){return lastStart==Long.MIN_VALUE?0:Math.max(0,MIN_INTERVAL_MS-(clock.getAsLong()-lastStart));}
 private void schedule(long delay){
  long target=clock.getAsLong()+delay;
  if(pending!=null&&due<=target)return;
  if(pending!=null)pending.cancel();
  long token=++generation;due=target;
  pending=queue.post(()->run(token),delay);
 }
 private void run(long token){
  synchronized(this){
   if(closed||token!=generation)return;
   pending=null;running=true;lastStart=clock.getAsLong();
  }
  try{check.run();}
  finally{synchronized(this){
   running=false;
   if(!closed){
    if(urgent)schedule(nextDelay());
    else if(needsWatchdog.getAsBoolean())schedule(WATCHDOG_MS);
    urgent=false;
   }
  }}
 }
 @Override public synchronized void close(){closed=true;urgent=false;generation++;if(pending!=null){pending.cancel();pending=null;}}
}
