package org.duofold.live;

/** One in-flight live capture, invalidated by every route/geometry/eligibility change. */
final class LiveIncomingStreamPolicy {
 private String scope="";
 private long epoch, requestEpoch, serial, pendingTicket;
 private long nextSlotNs, blockedUntilNs, lastStartNs;
 private long periodNs;
 private int consecutiveFailures;

 void configure(String next, int fps) {
  next = next == null ? "" : next;
  long interval = 1_000_000_000L / Math.max(1, Math.min(120, fps));
  if (!scope.equals(next)) {
   scope = next;
   epoch++;
   nextSlotNs = 0;
   blockedUntilNs = 0;
   consecutiveFailures = 0;
  } else if (interval != periodNs && nextSlotNs != 0) {
   nextSlotNs = lastStartNs + interval;
  }
  periodNs = interval;
 }

 long beginNanos(long now) {
  // Allow callback scheduling jitter without rounding 8.333 ms up to 9 ms.
  // Carry the fractional deadline forward, so the tolerance cannot raise the rate.
  final long tolerance = 1_000_000L;
  if (scope.isEmpty() || pendingTicket != 0 || now < blockedUntilNs ||
      now + tolerance < nextSlotNs) return 0;
  // Keep the ideal phase across uneven vsyncs. A whole missed period resets it
  // so recovery from a slow capture cannot schedule a burst.
  long slot = nextSlotNs == 0 || now - nextSlotNs >= periodNs ? now : nextSlotNs;
  nextSlotNs = slot + periodNs;
  requestEpoch = epoch;
  lastStartNs = now;
  return pendingTicket = ++serial;
 }

 boolean completeNanos(long ticket, long now) {
  if (ticket == 0 || ticket != pendingTicket) return false;
  pendingTicket = 0;
  // Never start another capture from the same event after a slow completion.
  blockedUntilNs = now + 1;
  return !scope.isEmpty() && requestEpoch == epoch;
 }

 void accepted() { consecutiveFailures = 0; }
 void failedNanos(long now) {
  // First failure uses the next scheduled frame, never a synchronous retry.
  // Persistent failures back off, independent of callback delivery speed.
  if(consecutiveFailures>0) {
   long delay=Math.min(100_000_000L,periodNs << consecutiveFailures);
   blockedUntilNs=Math.max(blockedUntilNs,now+delay);
  }
  consecutiveFailures=Math.min(4,consecutiveFailures+1);
 }
 static int fps(int selected,int thermal){return Math.min(Math.max(1,selected),thermal>=1?15:30);}
 static int captureSide(int longSide,int percent){return Math.max(128,Math.min(640,Math.max(1,longSide)*RenderQuality.resolution(percent)/100));}
 static boolean fresh(long stamp,long now){return stamp>0&&now>=stamp&&now-stamp<=250;}
}
