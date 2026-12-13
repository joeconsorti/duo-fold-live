package org.duofold.live;
import java.util.Arrays;import java.util.IdentityHashMap;
import android.content.Context;import android.os.SystemClock;import kotlin.Unit;
public class B8LiveIncomingTest {
 static int checks,changes; static String changedPanel;
 static void check(boolean condition,String text){checks++;if(!condition)throw new AssertionError(text);}
 static GlassFrame image(Context host){android.view.Display d=host.displays.display;return new GlassFrame(d.physical,d.width,d.height,d.rotation,SystemClock.now);}
 // Paint the actual incoming-content decision over a native four-region test app.
 // Cover has one column. Each side of the inner app has its own controls.
 static int[] paint(B8LiveIncoming stream,Context host,int[] nativeApp,IdentityHashMap<GlassFrame,int[]> pixels){
  android.view.Display panel=host.displays.display;
  int[] result=nativeApp.clone();
  check(stream.paintIncoming(panel.physical,panel.width,panel.height,panel.rotation,SystemClock.now,false,texture->{
   int[] content=pixels.get(texture);
   if(content==null)throw new AssertionError("Fallback or unrecognized bitmap reached the incoming painter");
   System.arraycopy(content,0,result,0,result.length);
   return true;
  }),"transparent or verified own-panel paint");
  return result;
 }
 static void nativeHandoff(boolean unfolding,int rotation){
  Context host=new Context();
  android.view.Display d=host.displays.display;
  String source=unfolding?"local:cover":"local:inner",dest=unfolding?"local:inner":"local:cover";
  int coverW=1248,coverH=1972,innerW=2448,innerH=1848;
  int sw=unfolding?coverW:innerW,sh=unfolding?coverH:innerH;
  int dw=unfolding?innerW:coverW,dh=unfolding?innerH:coverH;
  int[] cover={11,11,22,22},inner={31,71,42,82};
  int[] sourceUi=unfolding?cover:inner,destinationUi=unfolding?inner:cover;
  int[] underlay={41,42,43,44};
  IdentityHashMap<GlassFrame,int[]> pixels=new IdentityHashMap<>();
  B8RasterGeometry destinationRaster=new B8RasterGeometry(dw,dh,0);
  if(rotation==1){int previous=sw;sw=sh;sh=previous;previous=dw;dw=dh;dh=previous;}
  d.physical=source;d.width=sw;d.height=sh;d.rotation=rotation;SystemClock.now+=1000;
  B8LiveIncoming stream=new B8LiveIncoming(host,SystemClock.now,source,50,true,physical->Unit.INSTANCE);
  host.power.thermal=rotation==1?2:1;host.contentRate=12;
  stream.bindDestination(dest,destinationRaster);
  stream.update(true,0,true);
  check(stream.report().contains("contentCapFps=120 "),"outgoing requests 120 even with low saved rate and thermal 1 or 2");
  GlassFrame sourceFrame=image(host);pixels.put(sourceFrame,sourceUi);GlassFrames.deliver(sourceFrame);
  check(stream.getOutgoingFrame()==sourceFrame&&stream.getFrame()==null,"live source is published only for the outgoing renderer");
  SystemClock.now+=100;stream.update(true,0,true);
  GlassFrame tooLate=image(host);
  d.physical=dest; // Samsung can report the new identity with the old logical size.
  GlassFrames.deliver(tooLate);
  check(tooLate.getBitmap().recycled&&stream.getOutgoingFrame()==sourceFrame,"late outgoing result cannot displace retained coverage");
  stream.nativeWindow(dest,sw,sh,rotation,true);
  int calls=GlassFrames.calls;
  SystemClock.now+=100;stream.update(true,1,false);
  check(GlassFrames.calls==calls&&Arrays.equals(paint(stream,host,underlay,pixels),underlay),"even HAS_DRAWN at the old size leaves the native window visible");
  d.width=dw;d.height=dh;stream.update(true,1,false);
  check(GlassFrames.calls==calls&&Arrays.equals(paint(stream,host,underlay,pixels),underlay),"destination geometry alone cannot unlock the cover image");
  stream.nativeWindow(dest,dw,dh,rotation,true);
  SystemClock.now+=100;stream.update(true,1,false);
  check(stream.report().contains("contentCapFps=120 "),"incoming requests 120 after remap");
  GlassFrame mislabeled=new GlassFrame(source,dw,dh,rotation,SystemClock.now);GlassFrames.deliver(mislabeled);
  check(mislabeled.getBitmap().recycled&&Arrays.equals(paint(stream,host,underlay,pixels),underlay),"source image scaled to destination dimensions is rejected");
  SystemClock.now+=150;stream.update(true,1,false);
  GlassFrame nativeFrame=image(host);pixels.put(nativeFrame,destinationUi);GlassFrames.deliver(nativeFrame);
  check(Arrays.equals(paint(stream,host,underlay,pixels),destinationUi),"native app layout reaches its physical panel");
  check(stream.getOutgoingFrame()==sourceFrame,"outgoing pixels remain on the original physical panel");
  SystemClock.now+=10;
  calls=GlassFrames.calls;
  stream.renderOpportunity(source,sw,sh,rotation);
  stream.renderOpportunity(dest,sw,sh,rotation);
  check(GlassFrames.calls==calls,"wrong panel or old native bounds cannot refresh from a render tick");
  stream.renderOpportunity(dest,dw,dh,rotation);
  stream.renderOpportunity(dest,dw,dh,rotation);
  check(GlassFrames.calls==calls+1,"one capture between control replies, shared by both scheduling paths");
  GlassFrames.deliver(image(host));
  SystemClock.now+=100;stream.update(true,1,false);GlassFrame obsolete=image(host);
  stream.invalidateNativeLayout();GlassFrames.deliver(obsolete);
  check(obsolete.getBitmap().recycled&&Arrays.equals(paint(stream,host,underlay,pixels),underlay),"layout change revokes in-flight texture and its paint");
  stream.close();
 }
 static void runningContent(){
  Context host=new Context();
  B8LiveIncoming stream=new B8LiveIncoming(host,5000,"local:inner",25,false,physical->Unit.INSTANCE);
  boolean[] compare={false,true,true,false,false,false,true,true};
  for(int i=0;i<compare.length;i++){
   SystemClock.now+=100;stream.update(true,0,false);
   check((GlassFrames.prior!=null)==compare[i],"comparison schedule for capture "+i);
   GlassFrame fresh=image(host);
   fresh.same=compare[i] ? i>=6 : null;
   GlassFrames.deliver(fresh);
   check(stream.getFrame()==fresh,"every changing shutter is still accepted");
  }
  for(int i=0;i<2;i++){
   SystemClock.now+=100;stream.update(true,0,false);GlassFrame fresh=image(host);fresh.same=false;GlassFrames.deliver(fresh);
  }
  stream.setMeasureContent(true);
  for(int i=0;i<5;i++){
   SystemClock.now+=100;stream.update(true,0,false);check(GlassFrames.prior!=null,"diagnostics compare every capture");
   GlassFrame fresh=image(host);fresh.same=false;GlassFrames.deliver(fresh);
  }
  stream.close();
 }
 public static void main(String[] args){
  Context host=new Context();host.displays.display.physical="local:inner";
  B8LiveIncoming live=new B8LiveIncoming(host,1000,"local:inner",25,false,physical->{changedPanel=physical;changes++;return Unit.INSTANCE;});
  live.update(true,0,false);check(GlassFrames.calls==0,"outgoing native primary is never streamed");
  host.displays.display.physical="local:cover";live.update(true,1,false);check(GlassFrames.calls==1&&GlassFrames.side==493,"first incoming request uses selected raster bound");
  for(int n=0;n<100;n++){SystemClock.now++;live.update(true,1,false);}
  check(GlassFrames.calls==1,"polls cannot pile up live capture requests");
  GlassFrame first=image(host);GlassFrames.deliver(first);check(live.getFrame()==first && "local:cover".equals(changedPanel),"fresh incoming pixels wake only their owning panel");
  SystemClock.now++;live.update(true,1,false);check(GlassFrames.calls==2,"continued fold requests new content instead of freezing first frame");
  GlassFrame second=image(host);GlassFrames.deliver(second);check(live.getFrame()==second&&!first.getBitmap().recycled,"published older pixels are not recycled while GPU may reference them");
  int prior=GlassFrames.calls;live.update(false,1,false);SystemClock.now+=1000;live.update(false,1,false);check(GlassFrames.calls==prior,"endpoint/cleanup stops live capture work");
  live.update(true,1,false);GlassFrame late=image(host);live.update(false,1,false);GlassFrames.deliver(late);check(late.getBitmap().recycled&&late.getLevels().stream().allMatch(b->b.recycled),"late stopped capture and mipmaps discarded");
  SystemClock.now++;live.update(true,1,false);GlassFrame published=image(host);GlassFrames.deliver(published);
  SystemClock.now+=100;live.update(true,1,false);
  check(GlassFrames.prior==published,"only the immutable published frame is eligible for reuse");
  check(GlassFrames.needed.invoke(),"active worker can capture and prepare mips");
  live.update(false,1,false);check(!GlassFrames.needed.invoke(),"worker cancels before capture or another mip when eligibility ends");GlassFrames.deliver(published);
  check(!published.getBitmap().recycled&&published.getLevels().stream().noneMatch(b->b.recycled),"late matching pixels remain owned by the old renderer");
  SystemClock.now++;live.update(true,1,false);GlassFrame oldRotation=image(host);host.displays.display.rotation=1;GlassFrames.deliver(oldRotation);check(oldRotation.getBitmap().recycled,"remap between request and delivery cannot publish old rotation");
  SystemClock.now++;live.update(true,2,false);GlassFrame oldGeometry=image(host);host.displays.display.width=1972;host.displays.display.height=1248;GlassFrames.deliver(oldGeometry);check(oldGeometry.getBitmap().recycled,"wrong delivered geometry rejected");
  SystemClock.now++;live.update(true,2,false);GlassFrame stale=image(host);SystemClock.now+=251;GlassFrames.deliver(stale);check(stale.getBitmap().recycled,"stale texture is never presented as live");
  SystemClock.now+=100;live.update(true,2,false);GlassFrame closed=image(host);live.close();GlassFrames.deliver(closed);check(closed.getBitmap().recycled&&live.getFrame()==null,"session close invalidates pending frame and clears reference");
  prior=GlassFrames.calls;SystemClock.now+=1000;live.update(true,2,false);check(GlassFrames.calls==prior,"closed stream cannot restart");
  host.power.thermal=3;B8LiveIncoming hot=new B8LiveIncoming(host,2000,"local:inner",100,false,physical->Unit.INSTANCE);hot.update(true,1,false);check(GlassFrames.calls==prior,"thermal pause does not start capture");hot.close();
  check(changes>0,"accepted pixels and eligibility changes wake renderer");
  runningContent();
  for(int rotation:new int[]{0,1}){nativeHandoff(true,rotation);nativeHandoff(false,rotation);}
  System.out.println("B8LiveIncomingTest: "+checks+" compiled production capture lifecycle checks passed (fake display)");
 }
}
