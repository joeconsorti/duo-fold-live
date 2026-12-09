package org.duofold.live;

/** Edge notifications from the existing wallpaper log stream; a pulse carries no angle authority. */
final class HingeStartupPulse {
 private int arm,stage;
 private float closed,open,rest;
 private long latest,rearmAfter;
 void configure(boolean enabled,float raw,float closed,float open,boolean sessionActive){
  if(!enabled||sessionActive){arm=stage=0;latest=rearmAfter=0;return;}
  this.closed=closed;this.open=open;
  if(raw<=0f||raw>=180f){
   int endpoint=raw<=0?1:2;
   armAt(endpoint,raw,closed,open);
  }
 }
 void armAt(int direction,float restAngle,float closed,float open){
  this.closed=closed;this.open=open;
  if(direction==0||!Float.isFinite(restAngle)){arm=stage=0;latest=rearmAfter=0;return;}
  if(arm!=direction||rest!=restAngle){arm=direction;rest=restAngle;stage=0;rearmAfter=0;}
 }
 boolean sample(float raw,long stamp,long now){
  if(arm==0||!Float.isFinite(raw)||stamp<=latest||stamp>now||now-stamp>=150)return false;
  latest=stamp;
  float distance=arm==1?raw-rest:rest-raw;
  if(distance<1f){
   if(distance==0f&&now>=rearmAfter)stage=0;
   return false;
  }
  int current=arm==1&&raw>=ClosedHingeGate.startAngle(closed)||arm==2&&raw<=OpenHingeGate.startAngle(open)?3:distance>=2f?2:1;
  if(current<=stage)return false;
  stage=current;rearmAfter=now+250;return true;
 }
}
