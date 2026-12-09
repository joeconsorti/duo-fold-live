package org.duofold.live;

import java.util.Locale;

/** Per-renderer, per-session software rates. Gaps remain in the denominator. */
final class DuoFrameRate {
 private static final class Rate {
  long first=-1,last=-1,count,maxGap,longGaps;
  void record(long now){
   if(now<0||now<last)return;
   if(first<0)first=now;
   else{
    long gap=now-last;
    maxGap=Math.max(maxGap,gap);
    if(gap>=50)longGaps++;
   }
   last=now;
   count++;
  }
  String report(){
   long span=last-first;
   return count<2||span<=0?"unmeasured (fewer than two timed frames)":
    String.format(Locale.US,"%.1f FPS (%d frames / %d ms first-to-last)",(count-1)*1000.0/span,count,span);
  }
 }
 private final Rate submissions=new Rate(),completions=new Rate();
 void submitted(long now){submissions.record(now);}
 void completed(long now){completions.record(now);}
 String compact(){
  if(completions.count<2||completions.last==completions.first)return "callback FPS and gaps unmeasured";
  return String.format(Locale.US,"%.1f callback FPS, %d gaps ≥50 ms, longest %d ms",
    (completions.count-1)*1000.0/(completions.last-completions.first),completions.longGaps,completions.maxGap);
 }
 String report(){return "Duo session submitted="+submissions.report()+"; presentation-callback="+completions.report()+"; software rates, not panel Hz or optical FPS";}
}
