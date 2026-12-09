package org.duofold.live;

/** A short source-animation lead at a real endpoint. It never authorizes primary promotion. */
final class HingeDepartureStart {
 static final int OPENING=1,CLOSING=2;
 private static final long REST_MS=500,MAX_SAMPLE_GAP_MS=150;
 private int armed,steps,leading,candidateRole,candidateSamples;
 private float rest=Float.NaN,furthest,candidate=Float.NaN;
 private long lastSample,lastProgress,candidateSince,candidateStamp;

 private void forgetCandidate(){candidateRole=candidateSamples=0;candidate=Float.NaN;candidateSince=candidateStamp=0;}
 void reset(){armed=steps=leading=0;rest=Float.NaN;furthest=0;lastSample=lastProgress=0;forgetCandidate();}
 boolean leading(){return leading!=0;}
 int direction(){return armed;}
 float restingAngle(){return rest;}

 private void arm(int direction,float at,long stamp,long now){
  armed=direction;rest=at;steps=leading=0;furthest=0;lastSample=stamp;lastProgress=now;forgetCandidate();
 }
 private void observeRest(int role,float raw,long sample,long now,float closed,float open){
  boolean nearEnd=role==OPENING?raw<=closed:role==CLOSING&&raw>=open;
  if(!nearEnd){forgetCandidate();return;}
  if(candidateRole!=role||candidate!=raw||sample<candidateStamp||sample-candidateStamp>=MAX_SAMPLE_GAP_MS){
   candidate=raw;candidateRole=role;candidateSamples=1;candidateSince=candidateStamp=sample;return;
  }
  if(sample==candidateStamp)return;
  candidateStamp=sample;candidateSamples++;
  if(candidateSamples>=4&&sample-candidateSince>=REST_MS)arm(role,raw,sample,now);
 }

 int update(boolean eligible,float raw,float physical,long sample,long now,float closed,float open,boolean jitter){
  return update(eligible,raw,physical,sample,now,closed,open,jitter,0);
 }
 int update(boolean eligible,float raw,float physical,long sample,long now,float closed,float open,boolean jitter,int nativeEndpoint){
  if(!eligible||!Float.isFinite(raw)||!Float.isFinite(physical)||sample<=0||sample>now||now-sample>=MAX_SAMPLE_GAP_MS){
   reset();return 0;
  }
  if((raw<=0f||raw>=180f)&&physical==raw){
   arm(raw<=0?OPENING:CLOSING,raw,sample,now);return 0;
  }
  // A Fold can report 1 or 178 at a mechanical stop. Learn only an unchanged
  // in-band read from the native posture on the matching idle primary display.
  if(armed!=0&&nativeEndpoint!=0&&nativeEndpoint!=armed)reset();
  if(armed==0){observeRest(nativeEndpoint,raw,sample,now,closed,open);return 0;}
  if(leading==0 && (armed==OPENING?raw<rest:raw>rest)){
   reset();observeRest(nativeEndpoint,raw,sample,now,closed,open);return 0;
  }
  // After an exact endpoint, the first few samples may still be device noise.
  // Let a sustained near-end plateau become the new rest without requiring
  // that the vendor angle ever returns to precisely 0/180.
  if(leading==0&&raw!=rest)observeRest(nativeEndpoint,raw,sample,now,closed,open);
  else forgetCandidate();
  if(raw==rest){steps=leading=0;furthest=0;lastSample=sample;lastProgress=now;return 0;}
  if(physical!=raw){steps=leading=0;furthest=0;lastSample=sample;lastProgress=now;return 0;}
  float distance=armed==OPENING?raw-rest:rest-raw;
  boolean protectedMotion=armed==OPENING?(jitter?raw>=ClosedHingeGate.startAngle(closed):raw>closed):
      (jitter?raw<=OpenHingeGate.startAngle(open):raw<open);
  if(protectedMotion||distance<furthest||((steps>0||leading!=0)&&now-lastProgress>=250)){
   reset();return 0;
  }
  if(sample>lastSample&&distance>=furthest+1f){
   furthest=distance;steps++;lastProgress=now;
   if(steps>=2)leading=armed;
  }
  lastSample=Math.max(lastSample,sample);
  return leading;
 }
}
