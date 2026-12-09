package org.duofold.live;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;
import java.lang.reflect.Field;

/** Production PreparedGlassHost with physical remapping independent of parent layout. */
public final class LiveV2PreparedHostTest {
 private static final String COVER="local:4630947123231501204",INNER="local:4630947004648141459";
 private static int checks;
 private static void check(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
 private static void set(Display d,boolean inner,boolean landscape,int id){
  d.physical=inner?INNER:COVER;d.id=id;d.width=inner?2448:1248;d.height=inner?1848:1972;
  d.state=d.committed=2;d.rotation=landscape?1:0;
  if(landscape){int width=d.width;d.width=d.height;d.height=width;}
 }
 private static Bundle row(Display d){
  Bundle row=new Bundle();row.putString("id",d.physical);row.putInt("w",d.width);row.putInt("h",d.height);
  row.putInt("r",d.rotation);row.putInt("state",d.state);row.putInt("committed",d.committed);return row;
 }
 private static Bundle snapshot(Context c){
  Bundle pair=new Bundle();pair.putLong("stamp",SystemClock.now);pair.putString("nativeCover",COVER);pair.putString("nativeInner",INNER);
  pair.putBundle("d0",row(c.displays.display));pair.putBundle("d1",row(c.displays.peer));return pair;
 }
 private static Bundle map(Context c){
  Bundle pair=snapshot(c);PanelIdentity.accept(pair);return pair;
 }
 private static GlassFrame image(Display d){return new GlassFrame(d.physical,d.width,d.height,d.rotation,SystemClock.now);}
 private static void run(boolean closing,boolean landscape)throws Exception{
  SystemClock.now+=3000;LiveAngles.angle=closing?165:6;
  Context c=new Context();Display d0=c.displays.display,d1=c.displays.peer;c.display=d0;
  set(d0,closing,landscape,0);set(d1,!closing,landscape,1);d1.state=d1.committed=1;
  int oldWidth=d0.width,oldHeight=d0.height;
  LiveV2Outgoing outgoing=LiveV2Outgoing.INSTANCE;outgoing.clear();
  Bundle reply=new Bundle();reply.putBundle("panelIdentity",map(c));
  reply.putLong("outgoingSession",SystemClock.now);reply.putLong("liveV2Session",SystemClock.now);reply.putLong("outgoingCaptureAt",SystemClock.now);
  reply.putLong("outgoingUntil",SystemClock.now+2000);reply.putString("outgoingPhysical",d0.physical);
  reply.putBoolean("liveV2EarlyHandoff",true);reply.putInt("liveV2OriginSlot",closing?1:0);
  reply.putBoolean("clientInteractive",true);reply.putBoolean("clientAnimation",true);
  outgoing.update(c,reply);GlassFrames.current=image(d0);GlassFrames.deliver(GlassFrames.current);
  PreparedGlassHost host=new PreparedGlassHost(c);host.layout(0,0,oldWidth,oldHeight);
  host.configure(GlassFrames.current,.5f,.5f,closing,d0.rotation,LiveAngles.angle);
  host.measure(oldWidth,oldHeight);host.layout(0,0,oldWidth,oldHeight);
  Field panelsField=PreparedGlassHost.class.getDeclaredField("panels");panelsField.setAccessible(true);
  FrostSurface[] panels=(FrostSurface[])panelsField.get(host);
  int origin=closing?1:0,target=1-origin;
  check(!panels[origin].standby&&panels[target].standby,"outgoing renderer selected before remap");
  set(d0,!closing,landscape,0);set(d1,closing,landscape,1);SystemClock.now+=120;
  GlassFrame incoming=image(d0);
  host.configure(incoming,.5f,.5f,closing,d0.rotation,LiveAngles.angle);
  check(panels[target].standby,"an image without an updated shell observation cannot swap the children");
  check(PanelIdentity.acceptCapture(snapshot(c),incoming.getPhysicalId(),d0.width,d0.height,d0.rotation,
      target,reply.getLong("liveV2Session"),incoming.getStamp(),SystemClock.now),"the native capture carries its own current panel mapping");
  GlassFrames.current=incoming;
  // Deliberately retain the old parent's bounds and old Compose inner argument.
  host.configure(GlassFrames.current,.5f,.5f,closing,d0.rotation,LiveAngles.angle);
  check(host.getWidth()==oldWidth&&host.getHeight()==oldHeight,"window layout remains delayed");
  check(!panels[target].standby&&panels[origin].standby,"native renderer selected without waiting for outer layout");
  check(panels[target].frame==GlassFrames.current&&panels[target].inner==!closing,"new native capture delivered directly to its renderer");
  check(panels[target].getWidth()==d0.width&&panels[target].getHeight()==d0.height,"pre-sized child already has native geometry");
  check(outgoing.primaryHostAllowed(d0),"host may remain active with delayed parent bounds");
  check(!outgoing.primaryAllowed(d0,oldWidth,oldHeight),"the old renderer geometry is still rejected");
  int configured=panels[target].configurations;
  d0.width=oldWidth;d0.height=oldHeight;SystemClock.now++;map(c);
  host.configure(GlassFrames.current,.5f,.5f,closing,d0.rotation,LiveAngles.angle);
  check(panels[target].configurations==configured&&panels[target].hides>0,"mixed new ID and old mode never configures content");
  set(d0,!closing,landscape,0);d0.committed=1;SystemClock.now++;map(c);
  host.configure(GlassFrames.current,.5f,.5f,closing,d0.rotation,LiveAngles.angle);
  check(panels[target].configurations==configured,"uncommitted destination remains suppressed");
  d0.committed=2;SystemClock.now++;map(c);
  host.configure(GlassFrames.current,.5f,.5f,closing,d0.rotation,LiveAngles.angle);
  check(panels[target].configurations==configured+1,"matching native evidence resumes without a layout event");
  outgoing.clear();PanelIdentity.accept(null);
 }
 public static void main(String[] args)throws Exception{
  for(boolean closing:new boolean[]{false,true})for(boolean landscape:new boolean[]{false,true})run(closing,landscape);
  System.out.println("LiveV2PreparedHostTest: "+checks+" compiled host checks passed; parent layout delayed independently; no handset timing claim");
 }
}
