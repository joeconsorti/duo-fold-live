package org.duofold.live;
/** One read-only capture per motion, with a tail at the endpoint and a hard bound. */
final class HandoffTracePolicy {
 private boolean tracking,tail,blocked;private long started;private String route="";
 String update(float angle,boolean fresh,boolean allowed,float open,long now){
  return update(angle,fresh,allowed,open,now,"");
 }
 String update(float angle,boolean fresh,boolean allowed,float open,long now,String nextRoute){
  if(!route.equals(nextRoute)){
   route=nextRoute;boolean hadTrace=tracking||tail;tracking=tail=blocked=false;
   if(hadTrace)return "STOP: trace route changed";
  }
  if(!allowed||!fresh||!Float.isFinite(angle)){if(tracking||tail){tracking=tail=false;blocked=true;return "STOP: trace host unavailable";}return "";}
  boolean endpoint=angle<=0f||angle>=open;
  if(endpoint){blocked=false;if(tracking){tracking=false;tail=true;return "ENDPOINT angle="+angle;}return "";}
  if(tracking&&now-started>=30000){tracking=false;blocked=true;return "STOP: 30-second trace limit";}
  if(!tracking&&!blocked){tracking=true;tail=false;started=now;return "MOTION angle="+angle;}
  return "";
 }
}
