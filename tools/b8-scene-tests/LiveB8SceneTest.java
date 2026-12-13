package org.duofold.live.experimental.b8;
import android.view.SurfaceControl;import java.io.File;
public class LiveB8SceneTest {
 static int checks;static void check(boolean b,String text){checks++;if(!b)throw new AssertionError(text);}
 public static void main(String[] args)throws Exception {
  LiveB8Power power=new LiveB8Power();
  int untouched=SurfaceControl.all.size();
  power.rows[1]=null;check(LiveB8Scene.prepare(new File("."),power)==null,"absent OFF-panel metadata defers preparation");
  power.rows[1]=new LiveB8Power.Info("unknown",20);check(LiveB8Scene.prepare(new File("."),power)==null,"unknown physical identity cannot allocate");
  power.rows[1]=new LiveB8Power.Info("inner",20);check(LiveB8Scene.prepare(new File("."),power)==null,"duplicate identity cannot allocate");
  power.rows[1]=new LiveB8Power.Info("cover",10);check(LiveB8Scene.prepare(new File("."),power)==null,"shared stack cannot allocate");
  power.rows[1]=new LiveB8Power.Info("cover",20);power.rows[1].logicalWidth=0;
  check(LiveB8Scene.prepare(new File("."),power)==null,"zero geometry cannot allocate");
  check(SurfaceControl.all.size()==untouched,"invalid observations create no layer handles");
  power.rows[1]=new LiveB8Power.Info("cover",20);
  // Deliberately no power-ready API on this fake: hidden preparation only needs mapping.
  LiveB8Scene scene=LiveB8Scene.prepare(new File("."),power);
  check(scene!=null,"valid pair can prepare without checking either panel's power state");
  SurfaceControl a=SurfaceControl.all.get(0),b=SurfaceControl.all.get(1);
  for(SurfaceControl layer:SurfaceControl.all)check(layer.vote==120f,"both roots and opaque guards request 120Hz");
  check(!scene.mapped(),"root creation not ready before presentation callback");
  check(!a.visible&&!b.visible,"roots remain hidden until app buffer is submitted");
  SurfaceControl.finish();check(scene.mapped(),"initial mapping completion enables readiness");
  new SurfaceControl.Transaction().setVisibility(a,true).setVisibility(b,true).apply();
  power.rows[0]=null;scene.refresh(power);check(!scene.mapped()&&a.stack==10&&b.stack==20,"missing mapping retains both stacks and invalidates readiness");
  power.rows[0]=new LiveB8Power.Info("inner",20);power.rows[1]=new LiveB8Power.Info("inner",10);scene.refresh(power);
  check(!scene.mapped()&&a.stack==10&&b.stack==20,"duplicate physical ids cannot detach the other panel");
  power.rows[0]=new LiveB8Power.Info("cover",20);power.rows[1]=new LiveB8Power.Info("inner",20);scene.refresh(power);
  check(!scene.mapped()&&a.stack==10&&b.stack==20,"duplicate layer stacks cannot merge coverage");
  new SurfaceControl.Transaction().setCrop(a,new android.graphics.Rect(0,70,1000,1800)).setCrop(b,new android.graphics.Rect(0,70,2000,1000)).apply();
  check(a.crop!=null&&b.crop!=null,"test starts with native edges exposed");
  power.rows[0]=new LiveB8Power.Info("cover",10);power.rows[1]=new LiveB8Power.Info("inner",20);
  power.rows[0].logicalWidth=2448;power.rows[0].logicalHeight=1848;
  int mixedTransactions=SurfaceControl.transactions;scene.refresh(power);
  check(!scene.mapped()&&a.stack==20&&b.stack==10&&SurfaceControl.transactions==mixedTransactions+1,"restored identity exchange does not wait for lagging logical geometry; readiness waits completion");
  check(a.crop==null&&b.crop==null,"mapping exchange atomically re-covers native bar cutouts on both screens");
  int count=SurfaceControl.transactions;scene.refresh(power);scene.refresh(power);check(count==SurfaceControl.transactions,"pending presentation is not resubmitted every poll");
  check(a.visible&&b.visible,"exchange does not hide or detach either moving root");
  SurfaceControl.finish();check(scene.mapped(),"exchange presented");
  int committedTransactions=SurfaceControl.transactions;
  power.rows[0].logicalWidth=200;scene.refresh(power);
  check(scene.mapped()&&SurfaceControl.transactions==committedTransactions,"logical geometry alone does not revoke completed identity mapping; not physical coverage proof");
  power.rows[0].logicalWidth=1248;power.rows[1].rotation=1;scene.refresh(power);
  check(scene.mapped()&&SurfaceControl.transactions==committedTransactions,"logical rotation alone does not exchange fixed physical roots");
  power.rows[1].rotation=0;scene.refresh(power);check(scene.mapped(),"coherent pair restores readiness without redundant layer writes");
  power.rows[1]=null;scene.refresh(power);SurfaceControl.finish();check(!scene.mapped(),"old callback cannot certify incomplete observation");
  power.rows[1]=new LiveB8Power.Info("inner",20);scene.refresh(power);check(scene.mapped(),"complete same mapping resumes without layer mutations");
  scene.opacity(.5f);check(a.alpha==.5f&&b.alpha==.5f,"pause dissolve changes both roots together");
  for(SurfaceControl guard:SurfaceControl.all)if(guard.name.startsWith("DuoB8OpaqueGuard"))check(guard.parent==a||guard.parent==b,"opaque guards inherit root dissolve; no black layer left behind");
  scene.opacity(0);check(a.alpha==0&&b.alpha==0,"fully dissolved roots expose native content");
  scene.close();check(!scene.closed()&&!scene.mapped(),"cleanup waits for completion");
  check(a.stack==-1&&b.stack==-1&&!a.visible&&!b.visible,"close detaches both layer stacks before app can submit another buffer");
  for(SurfaceControl guard:SurfaceControl.all)if(guard.name.startsWith("DuoB8OpaqueGuard"))check(!guard.visible&&guard.stack==-1&&guard.parent==null,"guard hidden and detached from every stack before becoming parentless");
  count=SurfaceControl.transactions;scene.close();scene.opacity(1);check(count==SurfaceControl.transactions,"cleanup is idempotent and late opacity cannot reattach coverage");
  SurfaceControl.finish();check(scene.closed()&&a.released&&b.released,"completed cleanup releases owned handles");
  check(android.os.Process.kills==0,"successful cleanup does not kill helper");
  for(String frozenSource:new String[]{"inner","cover"}){
   power.rows[0]=new LiveB8Power.Info("inner",10);power.rows[1]=new LiveB8Power.Info("cover",20);
   int begin=SurfaceControl.all.size();
   LiveB8Scene v2=LiveB8Scene.prepare(new File("."),power,frozenSource);SurfaceControl.finish();
   SurfaceControl innerRoot=SurfaceControl.all.get(begin),coverRoot=SurfaceControl.all.get(begin+1);
   SurfaceControl innerGuard=SurfaceControl.all.get(begin+2),coverGuard=SurfaceControl.all.get(begin+3);
   check(innerGuard.visible==frozenSource.equals("inner")&&coverGuard.visible==frozenSource.equals("cover"),"only outgoing physical guard is opaque in V2");
   new SurfaceControl.Transaction().setVisibility(innerRoot,true).setVisibility(coverRoot,true).apply();
   power.rows[0]=new LiveB8Power.Info("cover",10);power.rows[1]=new LiveB8Power.Info("inner",20);v2.refresh(power);SurfaceControl.finish();
   check(innerGuard.visible==frozenSource.equals("inner")&&coverGuard.visible==frozenSource.equals("cover"),"remap cannot black out incoming transparent reveal");
   v2.close();SurfaceControl.finish();check(v2.closed()&&innerGuard.released&&coverGuard.released,"V2 releases both visible and hidden guards");
  }
  System.out.println("LiveB8SceneTest: "+checks+" mapping, presentation and cleanup checks passed (fake compositor)");
 }
}
