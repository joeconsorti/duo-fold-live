package org.duofold.live;
/** Fixed, non-renewable endpoint delay. Identity prevents an old timer releasing a new request. */
public final class ClosingReleaseDelay {
 public static final long DURATION_MS=1000;
 private Object owner,used;
 private long start;
 public boolean arm(Object request,long now){
  if(request==null || request==used || owner!=null)return false;
  used=request;owner=request;start=now;return true;
 }
 public boolean active(){return owner!=null;}
 public boolean matches(Object request){return owner!=null && owner==request;}
 public boolean hold(Object request,long now){return matches(request)&&now>=start&&now<deadline();}
 public long started(){return start;}
 public long deadline(){return active()?start+DURATION_MS:0;}
 public void clear(){owner=null;start=0;}
}
