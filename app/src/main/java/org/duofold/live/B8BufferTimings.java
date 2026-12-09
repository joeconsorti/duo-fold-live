package org.duofold.live;

import java.util.Locale;

/** Bounded per-session timings. Callback arrival does not prove GPU completion or
 * visible pixels; a release fence alone authorizes reuse. No timers or polling. */
final class B8BufferTimings {
 static final int RECORD=0,RENDER_CALLBACK=1,RENDER_DELIVERY=2,
   RELEASE_CALLBACK=3,RELEASE_FENCE=4,RELEASE_DELIVERY=5,
   RELEASE_QUEUE=6,WORKER_WAIT=7,FENCE_PENDING=8,WAKE_AFTER_READY=9,
   SIGNAL_TO_MAIN=10,BUFFER_HELD=11,RELEASE_TO_DRAW=12,GPU_READY=13;
 private static final String[] NAMES={"record","renderCallback","renderDelivery",
   "releaseCallback","releaseFence","releaseDelivery","workerQueue","workerWait",
   "signalAfterCallback","wakeAfterReady","signalToMain","bufferHeld","releaseToDraw","gpuReady"};
 private static final double[] BOUNDS_MS={1,2,4,8.34,12,16.67,25,33.34,50,100,250,1000};
 private final long[] count=new long[NAMES.length],sum=new long[NAMES.length],max=new long[NAMES.length];
 private final long[][] buckets=new long[NAMES.length][BOUNDS_MS.length+1];
 private long releaseSignalKnown,releaseSignalUnknown,renderReady,renderPending,renderUnknown;
 synchronized void record(int kind,long nanos){
  if(kind<0||kind>=NAMES.length||nanos<0)return;
  count[kind]++;sum[kind]+=nanos;max[kind]=Math.max(max[kind],nanos);
  int b=0;while(b<BOUNDS_MS.length&&nanos>BOUNDS_MS[b]*1_000_000.0)b++;
  buckets[kind][b]++;
 }
 // SyncFence timestamps and System.nanoTime share CLOCK_MONOTONIC. Queue and
 // fence intervals overlap; these fields must not be summed as serial stages.
 synchronized void releaseReady(long callback,long worker,long done,long signal){
  record(RELEASE_QUEUE,worker-callback);record(WORKER_WAIT,done-worker);
  if(signal>0&&signal!=Long.MAX_VALUE&&signal<=done&&callback<=worker&&worker<=done){
   releaseSignalKnown++;
   record(FENCE_PENDING,Math.max(0,signal-callback));
   record(WAKE_AFTER_READY,done-Math.max(worker,signal));
  }else releaseSignalUnknown++;
 }
 synchronized void releaseDelivered(long heldAt,long deliveredAt,long signal){
  record(BUFFER_HELD,deliveredAt-heldAt);
  if(signal>0&&signal!=Long.MAX_VALUE&&signal<=deliveredAt)record(SIGNAL_TO_MAIN,deliveredAt-signal);
 }
 // A callback can arrive with GPU work still pending. Do not report its arrival
 // as GPU completion, or turn pending/invalid fences into zero-duration samples.
 synchronized void renderFence(long requested,long observed,long signal){
  if(signal==Long.MAX_VALUE)renderPending++;
  else if(signal>=requested&&signal>0&&signal<=observed){renderReady++;record(GPU_READY,signal-requested);}
  else renderUnknown++;
 }
 synchronized String report(){return ranges("bufferTimingMs avg/p95Bound/max [n]: ",0,6);}
 synchronized String releaseReport(){return ranges("releaseTimingMs avg/p95Bound/max [n]: ",6,13)+
   "; signalKnown="+releaseSignalKnown+" unknown="+releaseSignalUnknown+"; overlapping intervals, not additive";}
 synchronized String gpuReport(){return "GPU fence at render delivery: ready="+renderReady+" pending="+renderPending+" unknown="+renderUnknown+
   "; "+ranges("ready-sample-only ms avg/p95Bound/max [n]: ",13,14)+"; pending completion time unmeasured";}
 private String ranges(String prefix,int first,int end){
  StringBuilder out=new StringBuilder(prefix);
  for(int k=first;k<end;k++){
   if(k>first)out.append("; ");out.append(NAMES[k]).append('=');
   if(count[k]==0){out.append("unmeasured");continue;}
   long threshold=count[k]-(count[k]/20),seen=0;int b=0;
   for(;b<BOUNDS_MS.length;b++){seen+=buckets[k][b];if(seen>=threshold)break;}
   String p95=b==BOUNDS_MS.length?">1000":String.format(Locale.US,"<=%.2f",BOUNDS_MS[b]);
   out.append(String.format(Locale.US,"%.2f/%s/%.2f [%d]",sum[k]/(count[k]*1_000_000.0),p95,max[k]/1_000_000.0,count[k]));
  }
  return out.toString();
 }
}
