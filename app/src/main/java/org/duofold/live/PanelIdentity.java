package org.duofold.live;
import android.os.*;
import android.view.Display;
import android.graphics.Point;
/** Shell observations are independent of capture content; never infer identity from dimensions. */
public final class PanelIdentity {
 private static volatile Bundle latest;
 public static synchronized void accept(Bundle snapshot){
  // The startup observer and the hinge reader can deliver out of order.
  if(snapshot==null||latest==null||snapshot.getLong("stamp")>=latest.getLong("stamp"))latest=snapshot;
 }
 static boolean currentMappingSample(Bundle sample,long leg,long now){
  return sample!=null&&leg>0&&sample.getLong("mappingLeg")==leg&&now<sample.getLong("mappingUntil")&&
      recentPanelRead(sample,leg,now);
 }
 private static boolean recentPanelRead(Bundle sample,long leg,long now){
  long stamp=sample.getLong("stamp");
  return stamp>=leg&&now>=stamp&&now-stamp<=64;
 }
 static boolean currentStartupSample(Bundle sample,long session,long now){
  if(sample==null||session<=0||sample.getLong("startupSession")!=session||
     now>=sample.getLong("startupUntil")||now>=session+LiveV2SourcePolicy.MAX_LAYER_AGE_MS)return false;
  return recentPanelRead(sample,session,now);
 }
 static boolean startupSecondaryMapped(Bundle sample,long session,long now,Display display,
                                        String physical,int width,int height,int rotation){
  return currentStartupSample(sample,session,now)&&secondaryMapped(sample,display,physical,width,height,rotation);
 }
 // The source panel may already have its own dimensions while the incoming D0
 // still reports its old bounds. Its ID establishes the swap independently.
 static boolean outgoingWindowMapped(Display display,String physical,int width,int height,int rotation,long ticket){
  Bundle sample=latest;
  if(ticket<=0||sample==null||sample.getLong("stamp")<ticket)return false;
  long age=SystemClock.elapsedRealtime()-sample.getLong("stamp");
  return age>=0&&age<=PanelIdentityPolicy.MAX_AGE_MS&&outgoingMappedOn(sample,display,physical,width,height,rotation);
 }
 // Resolve the destination by its two learned physical IDs, even while WM is
 // resizing D0. An OFF peer has usable native bounds for staging its first buffer.
 static Bundle transitionPanel(String source,long ticket,boolean requireNativeSize){
  Bundle all=latest;
  if(all==null||ticket<=0||!LiveV2SourcePolicy.localPanel(source))return null;
  long stamp=all.getLong("stamp"),age=SystemClock.elapsedRealtime()-stamp;
  if(stamp<ticket||age<0||age>PanelIdentityPolicy.MAX_AGE_MS)return null;
  String cover=all.getString("nativeCover",""),inner=all.getString("nativeInner","");
  if(!LiveV2SourcePolicy.localPanel(cover)||!LiveV2SourcePolicy.localPanel(inner)||cover.equals(inner))return null;
  String target=source.equals(cover)?inner:source.equals(inner)?cover:"";
  Bundle a=all.getBundle("d0"),b=all.getBundle("d1");
  if(a==null||b==null||target.isEmpty())return null;
  int logical=target.equals(a.getString("id"))&&source.equals(b.getString("id"))?0:
      target.equals(b.getString("id"))&&source.equals(a.getString("id"))?1:-1;
  if(logical<0)return null;
  Bundle row=logical==0?a:b;
  int w=row.getInt("w"),h=row.getInt("h"),r=row.getInt("r",-1);
  if(r<0||r>3||!startupPowerState(row.getInt("state"))||!startupPowerState(row.getInt("committed")))return null;
  if(requireNativeSize&&(w<=1||h<=1||(Math.min(w,h)/(float)Math.max(w,h)>.7f)!=target.equals(inner)))return null;
  Bundle out=new Bundle();out.putString("id",target);out.putInt("display",logical);
  out.putInt("w",w);out.putInt("h",h);out.putInt("r",r);
  return out;
 }
 // A display-attached producer owns its native buffer dimensions. A D1
 // WindowManager resize and the incoming D0 layout are independent of this mapping.
 static boolean departingSurfaceMapped(String physical,int width,int height,int rotation,long ticket,Bundle previousPeer){
  Bundle all=latest;
  if(all==null||ticket<=0||!LiveV2SourcePolicy.localPanel(physical))return false;
  long stamp=all.getLong("stamp"),age=SystemClock.elapsedRealtime()-stamp;
  if(stamp<ticket||age<0||age>PanelIdentityPolicy.MAX_AGE_MS)return false;
  Bundle primary=all.getBundle("d0"),secondary=all.getBundle("d1");
  if(primary==null||secondary==null||width<=0||height<=0||rotation<0||rotation>3)return false;
  boolean inner=Math.min(width,height)/(float)Math.max(width,height)>.7f;
  String peer=all.getString(inner?"nativeCover":"nativeInner","");
  if(!physical.equals(all.getString(inner?"nativeInner":"nativeCover",""))||
      !LiveV2SourcePolicy.localPanel(peer)||peer.equals(physical)||!peer.equals(primary.getString("id"))||
      !physical.equals(secondary.getString("id"))||rotation!=secondary.getInt("r",-1)||
      !startupPowerState(primary.getInt("state"))||!startupPowerState(primary.getInt("committed"))||
      !startupPowerState(secondary.getInt("state"))||!startupPowerState(secondary.getInt("committed")))return false;
  int w=secondary.getInt("w"),h=secondary.getInt("h");
  if(w==width&&h==height)return true;
  // At remap D1 may still report its previous occupant's layout. The secure
  // producer has already queued a fixed native buffer for the confirmed source.
  return previousPeer!=null&&previousPeer.getInt("display",-1)==1&&peer.equals(previousPeer.getString("id"))&&
      previousPeer.getInt("r",-1)==rotation&&w==previousPeer.getInt("w")&&h==previousPeer.getInt("h");
 }
 // D1 can resume at native size while D0 is still reporting the outgoing dimensions.
 static boolean startupOutgoing(Bundle sample,long leg,int origin,long now,Display secondary){
  if(sample==null||leg<=0||(origin!=0&&origin!=1)||now<leg||now-leg>=LiveV2SourcePolicy.STARTUP_LAYER_MS)return false;
  long stamp=sample.getLong("stamp");
  if(stamp<leg||stamp>now||now-stamp>64)return false;
  Bundle row=sample.getBundle("d1");
  if(row==null)return false;
  String source=sample.getString(origin==1?"nativeInner":"nativeCover","");
  return outgoingMappedOn(sample,secondary,source,row.getInt("w"),row.getInt("h"),row.getInt("r",-1));
 }
 private static boolean outgoingMappedOn(Bundle sample,Display display,String physical,int width,int height,int rotation){
  Bundle row=sample.getBundle("d1");
  return display!=null&&display.getState()==Display.STATE_ON&&
      row!=null&&row.getInt("state")==Display.STATE_ON&&row.getInt("committed")==Display.STATE_ON&&
      secondaryMapped(sample,display,physical,width,height,rotation);
 }
 private static boolean secondaryMapped(Bundle sample,Display display,String physical,int width,int height,int rotation){
  if(!LiveV2SourcePolicy.localPanel(physical)||
      display==null||display.getDisplayId()!=1||
      display.getRotation()!=rotation||!startupPowerState(display.getState()))return false;
  Bundle d0=sample.getBundle("d0"),d1=sample.getBundle("d1");
  boolean inner=Math.min(width,height)/(float)Math.max(width,height)>.7f;
  String other=sample.getString(inner?"nativeCover":"nativeInner","");
  if(d0==null||d1==null||!LiveV2SourcePolicy.localPanel(other)||physical.equals(other)||
      !physical.equals(sample.getString(inner?"nativeInner":"nativeCover",""))||!other.equals(d0.getString("id"))||
      !startupPowerState(d1.getInt("state"))||!startupPowerState(d1.getInt("committed")))return false;
  Point actual=new Point();display.getRealSize(actual);
  return actual.x==width&&actual.y==height&&LiveV2SourcePolicy.samePanel(
      d1.getString("id"),physical,d1.getInt("w"),d1.getInt("h"),d1.getInt("r",-1),width,height,rotation);
 }
 // Once the source is mapped to D1 the buffer can be armed before scanout
 // resumes. Doze and unknown states are never eligible.
 private static boolean startupPowerState(int state){return state==Display.STATE_ON||state==Display.STATE_OFF;}
 // Only a committed logical D0 at the learned panel's own aspect can signal
 // the host. The app then checks the current Display again before using it.
 static String readyNativePrimary(Bundle panels,long now){
  if(panels==null)return "";
  Bundle row=panels.getBundle("d0");
  if(row==null||row.getInt("state")!=Display.STATE_ON||row.getInt("committed")!=Display.STATE_ON)return "";
  String id=row.getString("id","");
  int w=row.getInt("w"),h=row.getInt("h");
  long age=now-panels.getLong("stamp");
  if(!LiveV2SourcePolicy.localPanel(id)||w<=0||h<=0||age<0||age>PanelIdentityPolicy.MAX_AGE_MS)return "";
  String role=Math.min(w,h)/(float)Math.max(w,h)>.7f?"nativeInner":"nativeCover";
  return id.equals(panels.getString(role,""))?id:"";
 }
 // A display callback can identify the destination independently of capture.
 static boolean startupDestination(Bundle sample,long leg,int origin,long now){
  if((origin!=0&&origin!=1)||!currentStartupSample(sample,leg,now))return false;
  String destination=readyNativePrimary(sample,now);
  String source=sample.getString(origin==1?"nativeInner":"nativeCover","");
  Bundle peer=sample.getBundle("d1");
  return !destination.isEmpty()&&destination.equals(sample.getString(origin==1?"nativeCover":"nativeInner",""))
      &&LiveV2SourcePolicy.localPanel(source)&&!source.equals(destination)&&peer!=null&&source.equals(peer.getString("id"));
 }
 // Use a capture's companion display read only for that leg's destination.
 static boolean captureMatches(Bundle panels,String physical,int width,int height,int rotation,
                               int destination,long leg,long captureAt,long now){
  if(panels==null||leg<=0||captureAt<leg||captureAt>now||panels.getLong("stamp")<captureAt||rotation<0||rotation>3||
     (destination!=0&&destination!=1)||!LiveV2SourcePolicy.localPanel(physical)||
     !physical.equals(readyNativePrimary(panels,now)))return false;
  String other=panels.getString(destination==1?"nativeCover":"nativeInner","");
  Bundle d0=panels.getBundle("d0"),d1=panels.getBundle("d1");
  return physical.equals(panels.getString(destination==1?"nativeInner":"nativeCover",""))&&
      LiveV2SourcePolicy.localPanel(other)&&!physical.equals(other)&&d1!=null&&other.equals(d1.getString("id"))&&
      width==d0.getInt("w")&&height==d0.getInt("h")&&rotation==d0.getInt("r",-1);
 }
 static synchronized boolean acceptCapture(Bundle panels,String physical,int width,int height,int rotation,
                                            int destination,long leg,long captureAt,long now){
  if(!captureMatches(panels,physical,width,height,rotation,destination,leg,captureAt,now)||
     latest!=null&&latest.getLong("stamp")>panels.getLong("stamp"))return false;
  latest=panels;
  return true;
 }
 // A logical D0 can already have the new ID and still report the old size.
 // Check the actual host bounds, native role and rotation against one fresh read.
 static boolean nativePrimaryMatches(Display primary,int slot,int width,int height,long session){
  Bundle all=latest;
  if(session<=0||all==null||all.getLong("stamp")<session||primary==null||
     primary.getDisplayId()!=0||primary.getState()!=Display.STATE_ON||(slot!=0&&slot!=1))return false;
  String expected=all.getString(slot==1?"nativeInner":"nativeCover","");
  if(!LiveV2SourcePolicy.localPanel(expected)||!expected.equals(readyNativePrimary(all,SystemClock.elapsedRealtime())))return false;
  Bundle row=all.getBundle("d0"),peer=all.getBundle("d1");
  if(peer!=null&&expected.equals(peer.getString("id")))return false;
  Point actual=new Point();primary.getRealSize(actual);
  return width==actual.x&&height==actual.y&&width==row.getInt("w")&&height==row.getInt("h")
      &&row.getInt("r",-1)==primary.getRotation();
 }
 // Identify one recent pair, including native dimensions and committed power on D1.
 // A partial display remap must never give the other panel an image from the previous mapping.
 static String pairedPrimary(Display secondary,int width,int height,long session){
  Bundle all=latest;
  long now=SystemClock.elapsedRealtime();
  if(session<=0||all==null||all.getLong("stamp")<session)return "";
  String primary=readyNativePrimary(all,now);
  if(primary.isEmpty()||secondary==null||secondary.getDisplayId()!=1||secondary.getState()!=Display.STATE_ON||
     width<=0||height<=0)return "";
  Bundle row=all.getBundle("d1");
  if(row==null||row.getInt("state")!=Display.STATE_ON||row.getInt("committed")!=Display.STATE_ON)return "";
  String id=row.getString("id","");
  boolean inner=Math.min(width,height)/(float)Math.max(width,height)>.7f;
  if(!LiveV2SourcePolicy.localPanel(id)||id.equals(primary)||!id.equals(all.getString(inner?"nativeInner":"nativeCover"))||
     !primary.equals(all.getString(inner?"nativeCover":"nativeInner")))return "";
  Point size=new Point();secondary.getRealSize(size);
  return size.x==width&&size.y==height&&row.getInt("w")==width&&row.getInt("h")==height&&
      row.getInt("r",-1)==secondary.getRotation()?primary:"";
 }
 // Only V2 supplies the roles learned from the two native panels.
 static int nativeSlot(String id){
  Bundle all=latest;
  if(all==null||!PanelIdentityPolicy.known(id))return -1;
  if(id.equals(all.getString("nativeCover")))return 0;
  if(id.equals(all.getString("nativeInner")))return 1;
  return -1;
 }
 public static boolean committedOn(Display display){
  Bundle all=latest;
  Bundle row=all==null?null:all.getBundle("d"+display.getDisplayId());
  return row!=null&&row.getInt("committed")==Display.STATE_ON;
 }
 public static String identity(Display display){return identity(display,null);}
 static String identity(Display display,Point measured){
  if(display==null)return "unknown";
  Bundle all=latest;
  if(all!=null){int logical=display.getDisplayId();Bundle row=all.getBundle(logical==0?"d0":logical==1?"d1":"d"+logical);
   if(row!=null){Point size=measured;
    if(size==null){size=new Point();display.getRealSize(size);}
    String id=row.getString("id");
    if(PanelIdentityPolicy.usable(id,SystemClock.elapsedRealtime()-all.getLong("stamp"),row.getInt("w"),row.getInt("h"),row.getInt("r"),size.x,size.y,display.getRotation())&&row.getInt("state")==display.getState())return id;
   }
   // A received but invalid mapping must not revive an older identity.
   return "unknown";
  }
  try{String id=String.valueOf(Display.class.getMethod("getUniqueId").invoke(display));return PanelIdentityPolicy.known(id)?id:"unknown";}catch(Exception e){return "unknown";}
 }
}
