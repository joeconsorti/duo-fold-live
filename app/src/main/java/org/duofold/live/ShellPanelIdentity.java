package org.duofold.live;
import android.os.*;
/** Read-only shell display mapping, shared by both animation routes. */
final class ShellPanelIdentity {
 private volatile String nativeCover="",nativeInner="";
 // Establish physical roles on the native, single-active display before asking
 // Android for concurrency. Logical sizes can briefly follow the wrong panel.
 synchronized void observeNative(Bundle panels,int base){
  Bundle d=panels.getBundle("d0"),peer=panels.getBundle("d1");
  if((base!=0&&base!=1&&base!=3)||d==null||d.getInt("state")!=2||d.getInt("committed")!=2||(peer!=null&&peer.getInt("state")!=1))return;
  String id=d.getString("id","");
  int w=d.getInt("w"),h=d.getInt("h");
  if(w<=0||h<=0||!LiveV2SourcePolicy.localPanel(id))return;
  boolean inner=Math.min(w,h)/(float)Math.max(w,h)>.7f;
  if((base==0&&inner)||(base==3&&!inner))return;
  if(inner&&!id.equals(nativeCover))nativeInner=id;
  else if(!inner&&!id.equals(nativeInner))nativeCover=id;
 }
 synchronized boolean matchesNativePair(String cover,String inner){
  if(!LiveV2SourcePolicy.matchesNativePanels(cover,inner,nativeCover,nativeInner))return false;
  // The power worker checked both distinct built-in panels and their native
  // geometry. The known member of the pair anchors the other physical role.
  nativeCover=cover;nativeInner=inner;return true;
 }
 synchronized Bundle withNativeRoles(Bundle panels){
  Bundle result=new Bundle(panels);
  result.putString("nativeCover",nativeCover);result.putString("nativeInner",nativeInner);
  return result;
 }
 String outgoingPrimary(Bundle panels,boolean inner){
  Bundle row=panels.getBundle("d0");
  if(row==null||row.getInt("state")!=2||row.getInt("committed")!=2)return "";
  int w=row.getInt("w"),h=row.getInt("h");
  if(w<=0||h<=0||(Math.min(w,h)/(float)Math.max(w,h)>.7f)!=inner)return "";
  Bundle peer=panels.getBundle("d1");
  if(peer!=null&&row.getString("id","").equals(peer.getString("id")))return "";
  String learned=inner?nativeInner:nativeCover;
  return !learned.isEmpty()&&learned.equals(row.getString("id"))?learned:"";
 }
 private Object manager;private java.lang.reflect.Method getInfo;private Bundle cached;private boolean cachedStacks;private long sampled;
 Bundle snapshot(){return snapshot(32);}
 Bundle snapshot(boolean stacks){return snapshot(32,stacks);}
 Bundle startupSnapshot(){return snapshot(8);}
 synchronized Bundle captureSnapshot(){return withNativeRoles(snapshot(0));}
 private Bundle snapshot(int maxAgeMs){return snapshot(maxAgeMs,false);}
 private synchronized Bundle snapshot(int maxAgeMs,boolean stacks){
  long now=SystemClock.elapsedRealtime();if(cached!=null&&(!stacks||cachedStacks)&&now-sampled<maxAgeMs)return cached;
  Bundle result=new Bundle();result.putLong("stamp",now);
  long caller=Binder.clearCallingIdentity();
  try{
   if(manager==null){IBinder binder=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,"display");manager=Class.forName("android.hardware.display.IDisplayManager$Stub").getMethod("asInterface",IBinder.class).invoke(null,binder);getInfo=Class.forName("android.hardware.display.IDisplayManager").getMethod("getDisplayInfo",int.class);}
   for(int d=0;d<2;d++){Object info=getInfo.invoke(manager,d);if(info==null)continue;Class<?> c=info.getClass();Bundle row=new Bundle();if(stacks)row.putInt("layerStack",c.getField("layerStack").getInt(info));row.putString("id",String.valueOf(c.getField("uniqueId").get(info)));row.putInt("w",c.getField("logicalWidth").getInt(info));row.putInt("h",c.getField("logicalHeight").getInt(info));row.putInt("r",c.getField("rotation").getInt(info));row.putInt("state",c.getField("state").getInt(info));row.putInt("committed",c.getField("committedState").getInt(info));result.putBundle("d"+d,row);}
  }catch(Exception e){manager=null;result=new Bundle();result.putLong("stamp",now);}finally{Binder.restoreCallingIdentity(caller);}
  sampled=now;cachedStacks=stacks;cached=result;return result;
 }
}
