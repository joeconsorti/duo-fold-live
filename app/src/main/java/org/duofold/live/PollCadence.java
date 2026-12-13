package org.duofold.live;
/** Completion-paced: never queue overlapping Binder polls or catch-up bursts. */
final class PollCadence {
 private long endpointSince=-1;

 private int endpointBand;
 private float parkedAngle=Float.NaN;
 private long stillSince;
 // Only a confirmed, motionless partial settle may use the slower heartbeat.
 // Preserve endpoint departure latency and the active animation cadence.
 int livePeriod(int target,boolean fastEndpoints,boolean parked,boolean active,float angle,long now){
  if(!parked||active||!Float.isFinite(angle)){
   parkedAngle=Float.NaN;
  }else if(Float.compare(parkedAngle,angle)!=0){
   parkedAngle=angle;stillSince=now;
  }else if(now-stillSince>=250)return 32;
  return fastEndpoints?Math.min(target,16):target;
 }
 int next(boolean duo,boolean legacyNativeTest,float angle,float open,boolean sessionActive,long now){
  int band=Float.isFinite(angle)?angle<=2?1:angle>=open?2:0:0;
  // A live session, unknown input, or movement immediately restores the fast
  // path. Endpoint heartbeats still update freshness/base state every 32 ms.
  if(!duo||sessionActive||band==0){endpointSince=-1;endpointBand=band;return period(duo,legacyNativeTest,angle,open);}
  if(endpointSince<0||band!=endpointBand)endpointSince=now;
  endpointBand=band;
  return now-endpointSince>=250?32:4;
 }
 static int period(boolean duo,boolean legacyNativeTest,float angle,float open){
  // Active motion keeps the original cadence. next() only backs off at rest.
  if(duo||!legacyNativeTest)return 4;
  return angle<=2||angle>=open?32:16;
 }
 static long delay(boolean interactive, long elapsedMs, boolean urgent) {
  if (urgent && interactive) return 0;
  return Math.max(1, (interactive ? 4 : 500) - Math.max(0, elapsedMs));
 }
}
