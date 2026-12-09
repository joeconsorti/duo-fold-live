package org.duofold.live;
import android.os.*;
import android.graphics.Rect;
import android.view.SurfaceControl;
/** Projects the current logical primary into an owned secondary surface. */
final class InnerLiveMirror {
 private SurfaceControl mirror;private int owner;
 String status="Cover live mirror idle";
 private Object service(String name,String stub)throws Exception{
  IBinder b=(IBinder)Class.forName("android.os.ServiceManager").getMethod("getService",String.class).invoke(null,name);
  return Class.forName(stub).getMethod("asInterface",IBinder.class).invoke(null,b);
 }
 synchronized Bundle attach(int id,SurfaceControl parent,int width,int height,boolean allowed){
  long identity=Binder.clearCallingIdentity();Bundle result=new Bundle();SurfaceControl candidate=null;
  try{
   close();
   if(!allowed||parent==null||!parent.isValid())throw new IllegalStateException("Cover mirror not currently eligible");
   Object dm=service("display","android.hardware.display.IDisplayManager$Stub");
   Class<?> api=Class.forName("android.hardware.display.IDisplayManager");
   Object source=api.getMethod("getDisplayInfo",int.class).invoke(dm,0),dest=api.getMethod("getDisplayInfo",int.class).invoke(dm,1);
   if(source==null||dest==null)throw new IllegalStateException("Both panels must exist");
   int sw=source.getClass().getField("logicalWidth").getInt(source),sh=source.getClass().getField("logicalHeight").getInt(source);
   int dw=dest.getClass().getField("logicalWidth").getInt(dest),dh=dest.getClass().getField("logicalHeight").getInt(dest);
   if(java.util.Objects.equals(source.getClass().getField("uniqueId").get(source),dest.getClass().getField("uniqueId").get(dest)))throw new IllegalStateException("Refusing same-panel feedback mirror");
   boolean sourceInner=Math.min(sw,sh)/(float)Math.max(sw,sh)>.7f;
   boolean destInner=Math.min(dw,dh)/(float)Math.max(dw,dh)>.7f;
   if(sourceInner||!destInner)throw new IllegalStateException("Cover-to-inner preview only");
   Object wm=service("window","android.view.IWindowManager$Stub");
   candidate=SurfaceControl.class.getConstructor().newInstance();
   boolean accepted=(boolean)Class.forName("android.view.IWindowManager").getMethod("mirrorDisplay",int.class,SurfaceControl.class).invoke(wm,0,candidate);
   if(!accepted||!candidate.isValid())throw new IllegalStateException("WindowManager refused live mirror");
   int sr=source.getClass().getField("rotation").getInt(source),dr=dest.getClass().getField("rotation").getInt(dest);
   float[] matrix;
   if(sw>sh)matrix=LiveMirrorLayout.coverOnInner(sw,sh,sr,width,height,dr,false);
   else{
    float[] fit=LiveMirrorLayout.fit(sw,sh,width,height);
    matrix=new float[]{fit[0],0,0,fit[0],fit[1],fit[2]};
   }
   java.util.concurrent.CountDownLatch committed=new java.util.concurrent.CountDownLatch(1);
   try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){
    SurfaceControl.Transaction.class.getMethod("setMatrix",SurfaceControl.class,float.class,float.class,float.class,float.class).invoke(t,candidate,matrix[0],matrix[1],matrix[2],matrix[3]);
    t.addTransactionCommittedListener(Runnable::run,committed::countDown);
    t.reparent(candidate,parent).setLayer(candidate,1).setCrop(candidate,new Rect(0,0,sw,sh)).setPosition(candidate,matrix[4],matrix[5]).setVisibility(candidate,true).apply();
   }
   mirror=candidate;candidate=null;owner=id;
   if(!committed.await(250,java.util.concurrent.TimeUnit.MILLISECONDS))throw new IllegalStateException("Right preview commit not yet confirmed; retrying");
   status="Live cover → inner preview committed"+"; source="+sw+"x"+sh+" r="+sr+" destination="+width+"x"+height+" r="+dr+" matrix="+java.util.Arrays.toString(matrix);result.putBoolean("ok",true);
  }catch(Exception e){close();Throwable cause=e;while(cause.getCause()!=null)cause=cause.getCause();status="Cover mirror unavailable: "+cause.getClass().getSimpleName()+": "+cause.getMessage();}
  finally{if(candidate!=null)candidate.release();if(parent!=null)parent.release();Binder.restoreCallingIdentity(identity);}
  result.putString("status",status);return result;
 }
 synchronized void detach(int id){if(owner==id)close();}
 synchronized void close(){
  if(mirror!=null){try(SurfaceControl.Transaction t=new SurfaceControl.Transaction()){t.setVisibility(mirror,false).reparent(mirror,null).apply();}catch(Exception ignored){}mirror.release();mirror=null;status="Cover live mirror released";}
  owner=0;
 }
}
