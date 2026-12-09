package org.duofold.live.wallpaperlayer;
/** Readiness is sampled software evidence, with bounded failure cleanup. */
final class WakeHomeHandoffPolicy {
 static final long MAX_EXTRA_WAIT_MS=2000;
 static boolean ready(boolean committedThisWake,long activeHomeSample,long now){return committedThisWake&&activeHomeSample>=0&&now>=activeHomeSample&&now-activeHomeSample<=1000;}
 static boolean canAttach(boolean locked,boolean prepare,boolean eligible,boolean sameWindowAndPanel){
  return sameWindowAndPanel&&(!locked||prepare&&eligible);
 }

 // Window IDs can survive unlock even when Android replaces the window surface.
 // Track preparation and the post-unlock attachment acknowledgement independently.
 static final class Attachment {
  private long prepared=-1,active=-1,preparedCommit=-1,activeCommit=-1;
  void attached(long epoch,boolean locked){if(locked)prepared=epoch;else active=epoch;}
  boolean bound(long epoch,boolean locked){return epoch==(locked?prepared:active);}
  void committed(long epoch,boolean locked){
   if(!bound(epoch,locked))return;
   if(locked)preparedCommit=epoch;else activeCommit=epoch;
  }
  boolean ready(long epoch,boolean locked){return epoch==(locked?preparedCommit:activeCommit)&&bound(epoch,locked);}
 }
 private WakeHomeHandoffPolicy(){}
}
