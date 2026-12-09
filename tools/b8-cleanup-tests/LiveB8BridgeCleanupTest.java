package org.duofold.live.experimental.b8;
import java.io.File;import java.lang.reflect.Field;import java.util.List;import android.view.SurfaceControl;
final class FrameworkServices {static Object service(String n,String c){return n.equals("window")?new android.view.IWindowManager():new android.hardware.display.IDisplayManager();}}
public class LiveB8BridgeCleanupTest {
 static Object get(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return f.get(o);}
 static List<Object> list(Object o,String n)throws Exception{Field f=o.getClass().getDeclaredField(n);f.setAccessible(true);return (List<Object>)f.get(o);}
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 private static void protectedExchange(File dir,boolean inner)throws Exception{
  String origin=inner?"inner":"cover";
  android.hardware.display.IDisplayManager.swapped=inner;
  android.hardware.display.IDisplayManager.stack0=10;
  LiveB8Bridge bridge=new LiveB8Bridge(dir);
  bridge.arm(origin,()->true,()->true);
  check(!bridge.readyForExchange(),"submission alone cannot authorize a protected exchange");
  SurfaceControl.Transaction.commit.run();
  check(bridge.readyForExchange(),"fresh source commit permits the primary exchange");
  List<Object> buffers=list(bridge,"bufferLayers");
  java.util.Map<?,?> owners=(java.util.Map<?,?>)get(bridge,"physicalContainers");
  check(buffers.size()==1&&owners.size()==1&&owners.containsKey(origin),"only the supplying physical panel owns a shield");
  SurfaceControl layer=(SurfaceControl)buffers.get(0),root=(SurfaceControl)owners.get(origin);
  check(layer.buffer!=null&&layer.buffer.getWidth()==(inner?2448:1248)&&layer.buffer.getHeight()==(inner?1848:1972)&&layer.scale==1f,
      "source buffer uses its unscaled native layout in either direction");
  android.hardware.display.IDisplayManager.swapped=!inner;
  bridge.followPhysicalStacks();check(root.stack==20,"the shield follows its source to D1");
  android.hardware.display.IDisplayManager.stack0=20;
  bridge.followPhysicalStacks();check(root.stack==-1,"ambiguous shared stack cannot carry a source image");
  android.hardware.display.IDisplayManager.stack0=10;
  android.hardware.display.IDisplayManager.wrongPeerSize=true;
  bridge.followPhysicalStacks();check(root.stack==-1,"mixed remap geometry detaches the source image");
  android.hardware.display.IDisplayManager.wrongPeerSize=false;
  bridge.followPhysicalStacks();check(root.stack==20,"native geometry restores the source image only on its supplying panel");
  android.hardware.display.IDisplayManager.swapped=inner;
  for(Object o:list(bridge,"surfaces")){SurfaceControl item=(SurfaceControl)o;
   check(item.secure&&item.skipScreenshot&&item.shown,"visible cover is secure and excluded from subsequent captures");}
  check(bridge.resources().contains("captures=1")&&bridge.resources().contains("localBufferHandlesClosed=1"),
     "one D0 capture, one closed local handle");
  android.os.SystemClock.now+=550;
  check(!bridge.readyForExchange(),"a shield close to expiry cannot authorize a late exchange");
  bridge.close();SurfaceControl.Transaction.commit.run();
  for(int pixel:new int[]{0xff000000,0x00000000}){
   android.graphics.Bitmap.pixel=pixel;
   LiveB8Bridge blank=new LiveB8Bridge(dir);
   try{blank.arm(origin,()->true,()->true);throw new AssertionError("empty source accepted");}
   catch(java.io.IOException expected){check(!blank.ready(),"blank or omitted source cannot arm a shield");}
   SurfaceControl.Transaction.commit.run();
  }
  android.graphics.Bitmap.pixel=0xff667788;
  LiveB8Bridge locked=new LiveB8Bridge(dir);
  try{locked.arm(origin,()->true,()->false);throw new AssertionError("revoked cover accepted");}
  catch(IllegalStateException expected){check(!locked.ready(),"lock during capture prevents submission");}
  SurfaceControl.Transaction.commit.run();
 }
 public static void main(String[] args)throws Exception{
  org.duofold.live.DiagnosticWindow.setDeadline(Long.MAX_VALUE);

  LiveB8Bridge bridge=new LiveB8Bridge(new File(args[0]),true);
  bridge.arm();check(!bridge.ready(),"arm submission without commit cannot authorize promotion");
  check(SurfaceControl.Transaction.applies==1,"both panels arm in one transaction");
  for(Object o:list(bridge,"surfaces")){SurfaceControl s=(SurfaceControl)o;check(s.shown&&s.skipScreenshot,"arm makes all containers and buffers visible and capture-excluded");}
  check(bridge.resources().contains("captures=2")&&bridge.resources().contains("localBufferHandlesClosed=2"),"arm captured both panels and closed local buffer handles");
  SurfaceControl.Transaction.commit.run();check(bridge.ready(),"single arm commit supplies complete shield evidence");
  check(SurfaceControl.Transaction.applies==1,"readiness does not enqueue a redundant transaction");
  java.util.Map<String,Object> physical=(java.util.Map<String,Object>)get(bridge,"physicalContainers");
  SurfaceControl layer=(SurfaceControl)physical.get("cover"),container=(SurfaceControl)physical.get("inner");
  bridge.followPhysicalStacks();check(layer.stack==10&&container.stack==20,"frozen images initially follow physical panels");
  android.hardware.display.IDisplayManager.swapped=true;bridge.followPhysicalStacks();check(layer.stack==20&&container.stack==10,"frozen images follow physical identity through swap");
  check(SurfaceControl.Transaction.removals==0&&SurfaceControl.Transaction.clears==0,"arm retains buffer ownership");
  check(layer.skipScreenshot,"primary refresh must exclude held screenshot pixels");
  bridge.followPhysicalStacks();check(layer.stack==20&&container.stack==10,"held screenshots remain on original physical panels after commit");
  android.hardware.display.IDisplayManager.stack0=30;bridge.followPhysicalStacks();check(container.stack==30&&layer.stack==20,"physical panel stack changes are followed");
  check(SurfaceControl.Transaction.hides==0,"hold must never hide screenshot before reveal");
  bridge.close();check(!bridge.ready(),"removal revokes promotion even before commit");check(!bridge.isClosed(),"must wait for removal commit");check(!layer.released,"keep handle until commit");check(SurfaceControl.Transaction.removals==4&&SurfaceControl.Transaction.clears==2,"remove all layers and detach both frozen buffers");
  bridge.close();check(SurfaceControl.Transaction.removals==4,"pending removal is not submitted repeatedly");
  SurfaceControl.Transaction.commit.run();check(bridge.isClosed()&&layer.released&&container.released,"commit releases handles");check(list(bridge,"surfaces").isEmpty()&&list(bridge,"bufferLayers").isEmpty(),"clear strong references");check(bridge.resources().contains("removeCommitted=true"),"report confirmation");
  protectedExchange(new File(args[0]),false);
  protectedExchange(new File(args[0]),true);
  System.out.println("LiveB8BridgeCleanupTest: native-sized shield on its source only in both directions, blank and lock rejection, delayed commit, buffer detach, idempotency, handle release and reference cleanup passed");
 }
}
