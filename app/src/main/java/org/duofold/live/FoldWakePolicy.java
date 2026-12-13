package org.duofold.live;
/** Only a recent, explicitly fold-triggered sleep may be recovered. */
final class FoldWakePolicy {
 // The reader has already filtered endpoint noise. Match the 3.5.1
 // departure threshold and require a downward sample, never a held angle.
 static boolean closingMotion(float peak,float previous,float angle){
  return Float.isFinite(peak)&&Float.isFinite(previous)&&Float.isFinite(angle)
       &&peak>20f&&peak-angle>=1f&&angle<previous;
 }
 static boolean resumedClose(float low,float angle){return low>6f&&angle<=low-5f;}
 static long holdUntil(long sessionStarted,long now){return Math.min(sessionStarted+30000,now+5000);}
 static boolean recent(long started,long now){return started>0&&now>=started&&now-started<=5000;}
 static boolean validLease(long started,long now,long deadline){return recent(started,now)&&deadline>started&&deadline<=started+5000&&now<deadline;}
 static boolean recover(long started,long now,int reason){return recent(started,now)&&reason==13;}
}
