package org.duofold.live;

/** Capture-only anticipation. Never supplies an animation angle or requests power. */
public final class OutgoingPrefetchPolicy {
 public static final long MAX_AGE_MS=350, MAX_JOIN_MS=250, COOLDOWN_MS=1000;
 private int armed, direction;
 private long started, lastAttempt=-COOLDOWN_MS;
 private float furthest, origin;
 public int update(long now,long sample,float raw,float closed,float open,boolean eligible,boolean sessionActive){
  return update(now,sample,raw,closed,open,eligible,sessionActive,false);
 }
 public int update(long now,long sample,float raw,float closed,float open,boolean eligible,boolean sessionActive,boolean coordinatedLive){
  closed=FoldThreshold.sanitizeClosed(closed);open=FoldThreshold.sanitize(open);
  if(!eligible||!Float.isFinite(raw)||sample<=0||sample>now||now-sample>=150){reset();return 0;}
  if(direction!=0&&(now<started||now-started>MAX_AGE_MS||
    direction==1&&raw<furthest-0.5f||direction==2&&raw>furthest+0.5f))direction=0;
  if(direction!=0)furthest=direction==1?Math.max(furthest,raw):Math.min(furthest,raw);
  if(sessionActive){armed=0;return 0;}
  if(coordinatedLive){
   // A confirmed endpoint arms one capture. A first degree away can overlap
   // source preparation with the protected start. Repeated samples at rest do nothing.
   if(direction!=0)return 0;
   if(armed==0){
    armed=raw<=closed?1:raw>=open?2:0;
    origin=raw;
    return 0;
   }
   origin=armed==1?Math.min(origin,raw):Math.max(origin,raw);
   if((armed==1?raw-origin:origin-raw)<1f)return 0;
   return start(now,raw);
  }
  if(raw<=closed){direction=0;armed=1;return 0;}
  if(raw>=open){direction=0;armed=2;return 0;}
  if(direction!=0)return 0;
  int candidate=armed;
  // Crossing the animation threshold without an early sample takes the ordinary path.
  if(candidate==1&&raw>=ClosedHingeGate.startAngle(closed)||candidate==2&&raw<=OpenHingeGate.startAngle(open)){armed=0;return 0;}
  boolean early=candidate==1&&raw>=closed+1f||candidate==2&&raw<=open-2f;
  if(!early)return 0;
  return start(now,raw);
 }
 private int start(long now,float raw){
  int candidate=armed;
  armed=0;
  if(now-lastAttempt<COOLDOWN_MS)return 0;
  direction=candidate;started=lastAttempt=now;furthest=raw;return direction;
 }
 public boolean valid(long now){return direction!=0&&now>=started&&now-started<=MAX_AGE_MS;}
 public int direction(){return direction;}
 public long deadline(long claimedAt){return Math.min(started+MAX_AGE_MS,claimedAt+MAX_JOIN_MS);}
 public void reset(){armed=direction=0;started=0;}
}
