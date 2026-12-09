package org.duofold.live.experimental.b8;

import android.view.SurfaceControl;

public class LiveB8IdleBlackTest {
 private static int checks;
 private static void check(boolean value,String reason){checks++;if(!value)throw new AssertionError(reason);}
 private static SurfaceControl layer(){return SurfaceControl.all.get(SurfaceControl.all.size()-1);}

 private static void knownPeer(boolean reversed)throws Exception{
  LiveB8Power power=new LiveB8Power();
  LiveB8Power.Info a=power.rows[0],b=power.rows[1];
  if(reversed){power.rows[0]=b;power.rows[1]=a;}
  a=power.rows[0];b=power.rows[1];
  String primary=a.uniqueId,peer=b.uniqueId;
  int start=SurfaceControl.all.size(),was=SurfaceControl.transactions;
  LiveB8IdleBlack guard=LiveB8IdleBlack.show(power,primary,peer,()->true);
  check(guard!=null,"verified settle installed mask");
  check(SurfaceControl.all.size()==start+1&&SurfaceControl.transactions==was+1,"one color plane and one transaction");
  SurfaceControl color=layer();
  check(color.parent==null&&color.colorLayer&&color.opaque&&color.alpha==1f&&color.skipScreenshot,"opaque, independent, excluded from captures");
  check(color.color[0]==0&&color.color[1]==0&&color.color[2]==0,"true black");
  check(color.visible&&color.stack==b.layerStack&&color.stack!=a.layerStack&&color.layer==Integer.MAX_VALUE,"peer only, above app and photo");
  for(int rotation=0;rotation<4;rotation++){
   b.rotation=rotation;
   int w=rotation%2==0?b.logicalWidth:b.logicalHeight,h=rotation%2==0?b.logicalHeight:b.logicalWidth;
   check(guard.matches(primary,a.layerStack,peer,b.layerStack,w,h,true),"same physical panel after rotation");
   check(color.crop.left==0&&color.crop.top==0&&color.crop.right>=w&&color.crop.bottom>=h,"full orientation coverage");
  }
  for(int n=0;n<100;n++)guard.renew(1000+n);
  check(SurfaceControl.transactions==was+1,"renewal does not redraw");
  check(!guard.matches(primary,b.layerStack,peer,a.layerStack,b.logicalWidth,b.logicalHeight,true),"stack exchange invalidates");
  check(!guard.matches(peer,a.layerStack,primary,b.layerStack,b.logicalWidth,b.logicalHeight,true),"physical exchange invalidates");
  check(!guard.matches(primary,a.layerStack,peer,b.layerStack,b.logicalWidth,b.logicalHeight,false),"sleep invalidates");
  check(!guard.matches(primary,a.layerStack,peer,b.layerStack,color.crop.right+1,b.logicalHeight,true),"new larger configuration needs a new plane");
  check(!guard.close()&&guard.removing(),"removal awaits compositor");
  check(!color.visible&&color.stack<0&&!color.released,"hidden and unrouted atomically before removal acknowledgement");
  check(!guard.close()&&SurfaceControl.transactions==was+2,"repeated removal produces no transactions");
  SurfaceControl.finish();
  check(guard.close()&&color.released,"resource released after compositor acknowledgement");
 }

 public static void main(String[] args)throws Exception {
  knownPeer(false);knownPeer(true);
  // Simulate a missing completion notification. Synchronous retry retires only
  // the color layer; the shared capture and hinge services keep running.
  LiveB8IdleBlack lost=LiveB8IdleBlack.show(new LiveB8Power(),"inner","cover",()->true);
  SurfaceControl withdrawn=layer();
  check(!lost.close(),"waiting for missing acknowledgement");
  java.lang.reflect.Method retry=LiveB8IdleBlack.class.getDeclaredMethod("removeTimeout");
  retry.setAccessible(true);retry.invoke(lost);
  check(lost.close()&&withdrawn.released&&withdrawn.stack<0&&!withdrawn.visible,"sync retry retires only this layer");
  check(android.os.Process.kills==0,"missing callback does not terminate helper");
  SurfaceControl.finish();
  LiveB8Power power=new LiveB8Power();
  check(LiveB8IdleBlack.show(power,"cover","inner",()->true)==null,"wrong primary rejected");
  check(LiveB8IdleBlack.show(power,"inner","inner",()->true)==null,"duplicate identity rejected");
  check(LiveB8IdleBlack.show(power,"inner","cover",()->false)==null,"ineligible settle never allocates");
  int tx=SurfaceControl.transactions;
  power.rows[1].layerStack=power.rows[0].layerStack;
  check(LiveB8IdleBlack.show(power,"inner","cover",()->true)==null,"shared stack rejected");
  power=new LiveB8Power();final LiveB8Power switched=power;
  power.afterPair=()->{LiveB8Power.Info first=switched.rows[0];switched.rows[0]=switched.rows[1];switched.rows[1]=first;};
  check(LiveB8IdleBlack.show(power,"inner","cover",()->true)==null,"remap during creation rejected");
  check(!layer().visible&&layer().released,"discarded layer was never shown");
  power=new LiveB8Power();int[] eligible={0};
  check(LiveB8IdleBlack.show(power,"inner","cover",()->++eligible[0]==1)==null,"motion between reads rejected");
  check(SurfaceControl.transactions==tx,"failed validations cannot display black");
  power.rows[0].committedState=1;
  check(LiveB8IdleBlack.show(power,"inner","cover",()->true)==null,"primary going OFF rejected");
  System.out.println("LiveB8IdleBlackTest: "+checks+" idle color-layer transaction checks passed");
 }
}
