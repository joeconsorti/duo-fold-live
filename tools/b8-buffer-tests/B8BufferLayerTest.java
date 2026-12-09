package org.duofold.live;
import android.content.Context;import android.view.SurfaceControl;import android.graphics.HardwareBufferRenderer;import android.hardware.*;import android.os.Handler;import kotlin.Unit;import java.util.concurrent.TimeUnit;
public class B8BufferLayerTest{
 static int checks,presented;static void check(boolean b,String m){checks++;if(!b)throw new AssertionError(m);}
 static boolean draw(B8BufferLayer p){return p.draw(c->Unit.INSTANCE,()->{presented++;return Unit.INSTANCE;},e->{throw new AssertionError(e);},()->null,()->true,()->Unit.INSTANCE,()->Unit.INSTANCE);}
 /** The opaque guard belongs to the shell. A buffer may release it only in the
  * very transaction that publishes eligible inner content with its GPU fence. */
 static void openingReveal() {
  for (String scenario : new String[]{"placeholder", "reversed", "new-layout-epoch", "new-check", "no-ready-ack", "failed-gpu", "closed", "native"}) {
   SurfaceControl root = new SurfaceControl();
   SurfaceControl guard = new SurfaceControl();
   guard.visible = true;
   B8BufferLayer layer = new B8BufferLayer(new Context(), root, 800, 600, 1600, 1200, false);
   layer.setOpeningGuard(guard);
   int[] revision = {1};
   long[] checkId = {8L}, readyId = {8L}, epoch = {11L};
   int[] failures = {0}, completions = {0};
   check(layer.draw(c->Unit.INSTANCE, ()->{completions[0]++;return Unit.INSTANCE;},
       e->{failures[0]++;return Unit.INSTANCE;}, ()->null, ()->B8SnapshotPolicy.sameOpeningEvidence(8L,checkId[0],readyId[0],1,revision[0],11L,epoch[0]),
       ()->Unit.INSTANCE, ()->Unit.INSTANCE, !scenario.equals("placeholder")), "accepted " + scenario + " GPU work");
   check(guard.visible && layer.getLayer().buffer == null, "queued frame cannot uncover destination: " + scenario);
   if (scenario.equals("reversed")) revision[0]++;
   if (scenario.equals("new-layout-epoch")) epoch[0]++; // Same panel, size and rotation; a new native window.
   if (scenario.equals("new-check")) checkId[0]++;
   if (scenario.equals("no-ready-ack")) readyId[0] = 0;
   if (scenario.equals("closed")) layer.close();
   HardwareBufferRenderer.resultStatus = scenario.equals("failed-gpu") ? -1 : 0;
   try { HardwareBufferRenderer.finish(); } finally { HardwareBufferRenderer.resultStatus = 0; }
   if (scenario.equals("native")) {
    check(!guard.visible && layer.getLayer().visible && layer.getLayer().buffer != null, "native frame replaces the guard");
    check(guard.visibilityTransaction == layer.getLayer().bufferTransaction &&
        guard.visibilityTransaction == root.visibilityTransaction, "one transaction publishes pixels and removes black");
   } else {
    check(guard.visible && guard.visibilityTransaction == null, "no reveal from " + scenario);
    if (scenario.equals("placeholder")) check(layer.getLayer().buffer != null, "pending placeholder still leaves black above");
   }
   check(completions[0] == 0, "no presentation inferred from GPU submission");
   SurfaceControl.present();
   check(failures[0] == (scenario.equals("failed-gpu") ? 1 : 0), "failure callback " + scenario);
   check(completions[0] == (scenario.equals("native") || scenario.equals("placeholder") ? 1 : 0), "presentation callback " + scenario);
   layer.close();
  }
 }
 public static void main(String[] args)throws Exception{
  // Hold synchronous UI work behind a traversal barrier. Ready GPU work should
  // pass it, and permit the next vsync draw without a latch/readiness shortcut.
  Handler.barrier=true;int[] ordinary={0};new Context().getMainExecutor().execute(()->ordinary[0]++);
  B8BufferLayer paced=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200);
  int[] latches={0},completions={0},submissions={0};
  check(paced.draw(c->Unit.INSTANCE,()->{completions[0]++;return Unit.INSTANCE;},e->{throw new AssertionError(e);},()->null,()->true,()->{latches[0]++;return Unit.INSTANCE;},()->{submissions[0]++;return Unit.INSTANCE;}),"first paced draw");
  HardwareBufferRenderer.finish();
  check(submissions[0]==1&&latches[0]==0&&completions[0]==0&&ordinary[0]==0,"GPU submission passes barrier without claiming latch or presentation");
  SurfaceControl.latch();
  check(latches[0]==1&&completions[0]==0,"latch precedes presentation and supplies no presentation evidence");
  HardwareBuffer first=paced.getLayer().buffer;
  check(draw(paced),"next GPU frame can begin before previous completion");HardwareBufferRenderer.finish();
  check(paced.getLayer().buffer!=first&&!first.closed,"overlap uses a separate buffer and retains unreleased predecessor");
  paced.close();SurfaceControl.present();
  check(completions[0]==0&&latches[0]==1,"close suppresses delayed latch and completion");
  Handler.removeBarrier();check(ordinary[0]==1,"ordinary UI work resumes after barrier");
  B8BufferLayer queued=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200);
  int[] queuedSubmitted={0};Handler.holdAsync=true;
  check(queued.draw(c->Unit.INSTANCE,()->{throw new AssertionError("closed frame presented");},e->{throw new AssertionError(e);},()->null,()->true,()->Unit.INSTANCE,()->{queuedSubmitted[0]++;return Unit.INSTANCE;}),"queue GPU callback before cleanup");
  HardwareBufferRenderer.finish();queued.close();Handler.holdAsync=false;Handler.drainAsync();SurfaceControl.present();
  check(queuedSubmitted[0]==0&&!queued.getLayer().visible,"late asynchronous GPU delivery cannot submit after cleanup");
  SurfaceControl.releases.clear();HardwareBuffer.all.clear();presented=0;
  SurfaceControl root=new SurfaceControl();B8BufferLayer p=new B8BufferLayer(new Context(),root,100,200,1000,2000);
  check(HardwareBuffer.all.size()==1,"only one buffer allocated before first presentation");
  check(draw(p),"initial GPU frame accepted");check(!root.visible&&presented==0,"unrendered buffer never exposes root or acknowledges coverage");
  HardwareBufferRenderer.finish();check(root.visible&&p.getLayer().buffer!=null&&presented==0,"root visibility and pixels applied together, readiness waits presentation");
  check(p.getLayer().opaque&&android.graphics.Canvas.lastColor==android.graphics.Color.BLACK,"normal Duo retains opaque composition");
  SurfaceControl.present();check(presented==1,"completed presentation acknowledges coverage");
  check(draw(p),"second buffer");HardwareBufferRenderer.finish();SurfaceControl.present();
  check(p.getLayer().rateWrites==1&&p.getLayer().scaleWrites==1,"steady frames reuse layer state");
  check(HardwareBuffer.all.size()==2,"allocate second buffer only while first is compositor-owned");
  check(draw(p),"third buffer");HardwareBufferRenderer.finish();SurfaceControl.present();
  check(HardwareBuffer.all.size()==3,"grow to bounded third slot when both predecessors are owned");
  check(!draw(p),"no reuse before compositor release");
  SyncFence fence=new SyncFence(false);SurfaceControl.releases.remove(0).accept(fence);
  check(fence.waiting.await(1,TimeUnit.SECONDS),"release waits off-main on real fence signal");
  check(!draw(p),"release callback alone does not authorize overwrite");
  // A second signaled fence must free its slot while the first remains blocked.
  SyncFence fast=new SyncFence(true);SurfaceControl.releases.remove(0).accept(fast);
  long fastEnd=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);while(!fast.closed&&System.nanoTime()<fastEnd)Thread.yield();
  check(fast.closed&&!fence.closed,"slow first fence does not block another buffer release");
  fence.signal.countDown();long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);while(!fence.closed&&System.nanoTime()<end)Thread.yield();
  boolean accepted=false;while(!(accepted=draw(p))&&System.nanoTime()<end)Thread.yield();check(accepted,"signaled release permits reuse");
  p.close();check(!p.getLayer().visible&&p.getLayer().buffer==null&&p.getLayer().released&&root.released,"close hides, detaches buffer and releases handles");
  int prior=presented;HardwareBufferRenderer.finish();SurfaceControl.present();check(presented==prior,"late GPU/presentation callback cannot revive closed scene");
  check(HardwareBuffer.all.stream().allMatch(b->b.closed),"all local buffers close including in-flight GPU frame");
  check(!draw(p),"closed renderer rejects new submissions");p.close();
  B8BufferLayer early=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,1000,2000);
  early.close();check(HardwareBuffer.all.size()==4&&HardwareBuffer.all.stream().allMatch(b->b.closed),"capture cancelled before first draw releases sole prepared buffer");
  SurfaceControl.releases.clear();
  B8BufferLayer retired=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,1000,2000);
  for(int n=0;n<3;n++){check(draw(retired),"allocate live slot");HardwareBufferRenderer.finish();SurfaceControl.present();}
  int allocated=HardwareBuffer.all.size();SyncFence never=new SyncFence(false);SurfaceControl.releases.remove(0).accept(never);
  long timeoutEnd=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(!never.closed&&System.nanoTime()<timeoutEnd)Thread.yield();
  check(never.closed,"unsignaled fence has bounded retirement");
  boolean replaced=false;while(!(replaced=draw(retired))&&System.nanoTime()<timeoutEnd)Thread.yield();
  check(replaced&&HardwareBuffer.all.size()==allocated+1,"retired slot is replaced, not reused or permanently counted against capacity");
  retired.close();HardwareBufferRenderer.finish();SurfaceControl.present();
  check(HardwareBuffer.all.stream().allMatch(b->b.closed),"replacement and in-flight close release local ownership");
  SurfaceControl changedRoot=new SurfaceControl();
  B8BufferLayer changed=new B8BufferLayer(new Context(),changedRoot,100,200,1000,2000);
  boolean[] valid={true};
  check(changed.draw(c->Unit.INSTANCE,()->{throw new AssertionError("obsolete presentation");},e->{throw new AssertionError(e);},()->null,()->valid[0],()->Unit.INSTANCE,()->{throw new AssertionError("obsolete submission");}),"queue while panel matches");
  valid[0]=false;HardwareBufferRenderer.finish();SurfaceControl.present();
  check(!changedRoot.visible&&changed.getLayer().buffer==null,"in-flight geometry change cannot expose an obsolete buffer");
  check(draw(changed),"fresh frame can use replacement slot");HardwareBufferRenderer.finish();SurfaceControl.present();
  check(changedRoot.visible&&changed.getLayer().buffer!=null,"valid geometry resumes presentation");changed.close();
  SurfaceControl.releases.clear();SurfaceControl resizeRoot=new SurfaceControl();
  B8BufferLayer resizing=new B8BufferLayer(new Context(),resizeRoot,462,612,1848,2448);
  check(draw(resizing),"initial portrait frame");HardwareBufferRenderer.finish();SurfaceControl.present();
  SurfaceControl child=resizing.getLayer();
  check(child.scaleWrites==1&&child.rateWrites==1&&child.scaleX==4&&child.lastRate==60,
    "first buffer configures geometry and refresh vote atomically");
  HardwareBuffer portrait=child.buffer;
  resizing.resize(612,462,2448,1848);
  check(resizeRoot.visible&&resizing.getLayer().buffer==portrait&&!portrait.closed,"resize retains displayed buffer and its ownership");
  check(draw(resizing),"new landscape geometry can render while old buffer is held");
  check(resizing.getLayer().buffer==portrait,"old pixels retained during asynchronous GPU draw");
  HardwareBufferRenderer.finish();SurfaceControl.present();
  HardwareBuffer landscape=resizing.getLayer().buffer;
  check(landscape!=portrait&&landscape.width==612&&landscape.height==462,"new matching raster replaces old pixels on same visible layer");
  check(child.scaleWrites==2&&child.rateWrites==1,"resize sends geometry without repeating refresh vote");
  resizing.setPreferredFrameRate(120);
  resizing.resize(462,612,1848,2448);check(draw(resizing),"second rotation uses last slot");HardwareBufferRenderer.finish();SurfaceControl.present();
  check(child.rateWrites==2&&child.lastRate==120,"a new mode updates the refresh vote");
  resizing.resize(612,462,2448,1848);check(!draw(resizing),"rotation churn cannot exceed three unreleased buffers");
  SyncFence rotationFence=new SyncFence(true);SurfaceControl.releases.remove(0).accept(rotationFence);
  long rotationEnd=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
  while(!rotationFence.closed&&System.nanoTime()<rotationEnd)Thread.yield();
  boolean resized=false;while(!(resized=draw(resizing))&&System.nanoTime()<rotationEnd)Thread.yield();
  check(resized&&portrait.closed,"only released wrong-size slot is retired and replaced");
  resizing.close();HardwareBufferRenderer.finish();SurfaceControl.present();
  check(HardwareBuffer.all.stream().allMatch(b->b.closed),"resize cleanup includes old-size and in-flight slots");
  releaseWakeups();
  B8BufferLayer live=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200,false);
  check(draw(live),"incoming live effect accepts transparent output");
  check(android.graphics.Canvas.lastColor==android.graphics.Color.TRANSPARENT&&android.graphics.Canvas.lastMode==android.graphics.PorterDuff.Mode.SRC,"new incoming buffer starts fully transparent, with no stale contents");
  HardwareBufferRenderer.finish();SurfaceControl.present();check(!live.getLayer().opaque,"compositor blends incoming glass over native app");
  live.close();check(!live.getLayer().visible&&live.getLayer().buffer==null,"incoming effect cleanup exposes native app");
  coverHeadroom();
  recordingWindow();
  presentRecording();
  DiagnosticWindow.setDeadline(Long.MAX_VALUE);
  releaseMeasurements();
  DiagnosticWindow.setDeadline(0);
  delayedReleaseReplay(3);delayedReleaseReplay(4);
  openingReveal();
  System.out.println("B8BufferLayerTest: "+checks+" compiled production buffer lifecycle checks passed (fake GPU/compositor)");System.exit(0);
 }

 static void presentRecording(){
  SurfaceControl.releases.clear();
  check(SurfaceControl.TransactionStats.lastFence==null,"normal rendering never acquires a present fence");
  PanelPresentSamples samples=new PanelPresentSamples(0);
  B8BufferLayer layer=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200,true,3,false,samples,"glass-local:123");
  check(draw(layer),"opt-in physical glass sample");
  HardwareBufferRenderer.finish();SurfaceControl.present();
  check(SurfaceControl.TransactionStats.lastFence.closed && samples.report().contains("sampled=1"),"sampled fence is closed after read");
  layer.stopPacing();SurfaceControl.TransactionStats.lastFence=null;
  check(draw(layer),"render after measurement");
  HardwareBufferRenderer.finish();SurfaceControl.present();
  check(SurfaceControl.TransactionStats.lastFence==null && samples.report().contains("submitted=1"),"stop detaches the recording from the producer");
  layer.close();SurfaceControl.releases.clear();
 }

 static void recordingWindow(){
  SurfaceControl.releases.clear();
  B8BufferLayer layer=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200,true,3);
  for(long deadline:new long[]{0L,Long.MAX_VALUE,1L}){
   DiagnosticWindow.setDeadline(deadline);
   check(draw(layer),"frame submitted whether capture is armed or expired");
   HardwareBufferRenderer.finish();SurfaceControl.present();
   int expected=deadline==0?0:1;
   check(layer.gpuTimingReport().contains("ready="+expected+" pending=0 unknown=0"),"only the armed frame reads the diagnostic GPU fence timestamp");
  }
  layer.close();SurfaceControl.releases.clear();
 }

 static void releaseMeasurements()throws Exception{
  SurfaceControl.releases.clear();HardwareBuffer.all.clear();Handler.holdAsync=true;
  B8BufferLayer p=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200,true,4);
  for(int n=0;n<4;n++){check(draw(p),"diagnostic setup draw");HardwareBufferRenderer.finish();Handler.drainAsync();SurfaceControl.present();Handler.drainAsync();}
  check(!draw(p),"diagnostic measures a real exhausted pool");
  SyncFence fence=new SyncFence(false);SurfaceControl.releases.remove(0).accept(fence);
  check(fence.waiting.await(1,TimeUnit.SECONDS),"diagnostic worker observes pending fence");
  check(!draw(p),"diagnostics never authorize reuse before signal");
  fence.signal.countDown();awaitReleaseDelivery();
  String release=p.releaseTimingReport();
  check(release.contains("signalKnown=1 unknown=0"),"production samples actual release signal before closing its handle");
  check(!release.contains("workerQueue=unmeasured")&&!release.contains("workerWait=unmeasured"),"production separates worker queue and wait");
  check(!release.contains("bufferHeld=unmeasured")&&!release.contains("signalToMain=unmeasured"),"production records safe buffer ownership handback");
  check(release.contains("releaseToDraw=unmeasured"),"no invented resume timestamp before another draw");
  check(draw(p),"reuse after signal and delivery");
  check(!p.releaseTimingReport().contains("releaseToDraw=unmeasured"),"actual resumed draw records wake-to-attempt interval");
  HardwareBufferRenderer.finish();Handler.drainAsync();SurfaceControl.present();Handler.drainAsync();
  check(p.gpuTimingReport().contains("ready=5 pending=0 unknown=0"),"production samples render fence without retaining extra handles");
  p.close();Handler.drainAsync();Handler.holdAsync=false;SurfaceControl.releases.clear();
  check(HardwareBuffer.all.stream().allMatch(b->b.closed),"diagnostic path preserves endpoint cleanup");
 }

 static void coverHeadroom()throws Exception{
  SurfaceControl.releases.clear();HardwareBuffer.all.clear();
  B8BufferLayer p=new B8BufferLayer(new Context(),new SurfaceControl(),312,493,1248,1972,true,4);
  check(HardwareBuffer.all.size()==1,"extra cover capacity is lazy, not a four-buffer startup allocation");
  for(int n=0;n<3;n++){check(draw(p),"cover initial slots");HardwareBufferRenderer.finish();SurfaceControl.present();}
  HardwareBuffer first=HardwareBuffer.all.get(0);
  SyncFence blocked=new SyncFence(false);SurfaceControl.releases.remove(0).accept(blocked);
  check(blocked.waiting.await(1,TimeUnit.SECONDS),"compositor's first buffer remains protected");
  check(draw(p),"fourth cover slot bridges a release delay without overwriting the first three");
  HardwareBufferRenderer.finish();SurfaceControl.present();
  check(first.renders==1&&HardwareBuffer.all.size()==4,"headroom uses a different buffer");
  check(!draw(p),"four-slot cover pool is a hard bound");
  p.resize(493,312,1972,1248);check(!draw(p),"rotation cannot evade the session's four-buffer bound");
  Handler.holdAsync=true;blocked.signal.countDown();awaitReleaseDelivery();
  check(draw(p),"released old-size slot can be replaced for rotation");
  check(first.closed&&HardwareBuffer.all.stream().filter(b->!b.closed).count()==4,"only released buffer is retired, exactly four remain owned locally");
  p.close();HardwareBufferRenderer.finish();Handler.drainAsync();SurfaceControl.present();Handler.drainAsync();Handler.holdAsync=false;
  check(HardwareBuffer.all.stream().allMatch(b->b.closed),"extra slot is freed at endpoint with every other local buffer");
 }
 static void awaitReleaseDelivery()throws Exception{
  long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
  while(!Handler.hasAsync()&&System.nanoTime()<until)Thread.yield();
  check(Handler.hasAsync(),"release delivered within test bound");Handler.drainAsync();
 }
 // A synthetic 120 Hz producer: completion after two ticks, safe reuse after
 // four ticks (e.g. display residency plus delayed release fence). This tests
 // the constraint in compiled production code, not predicted handset FPS.
 static void delayedReleaseReplay(int capacity)throws Exception{
  SurfaceControl.releases.clear();SurfaceControl.present();HardwareBuffer.all.clear();
  Handler.holdAsync=true;
  B8BufferLayer p=new B8BufferLayer(new Context(),new SurfaceControl(),312,493,1248,1972,true,capacity);
  B8FramePipeline pipeline=new B8FramePipeline();p.setOnBufferAvailable(()->{pipeline.bufferAvailable();return Unit.INSTANCE;});
  java.util.Map<Integer,java.util.List<Runnable>> due=new java.util.TreeMap<>();
  java.util.Map<Integer,java.util.function.Consumer<SyncFence>> released=new java.util.TreeMap<>();
  int submitted=0,blocked=0,lastSubmittedTick=-1;
  for(int tick=0;tick<120;tick++){
   java.util.List<Runnable> completed=due.remove(tick);
   if(completed!=null){for(Runnable r:completed)r.run();Handler.drainAsync();}
   java.util.function.Consumer<SyncFence> release=released.remove(tick);
   if(release!=null){release.accept(new SyncFence(true));awaitReleaseDelivery();}
   if(!pipeline.canBegin()){blocked++;continue;}
   long ticket=pipeline.begin(tick*8L);
   boolean accepted=p.draw(c->Unit.INSTANCE,()->{pipeline.complete(ticket);return Unit.INSTANCE;},e->{throw new AssertionError(e);},()->null,()->true,()->{pipeline.latched(ticket);return Unit.INSTANCE;},()->{pipeline.submitted(ticket);return Unit.INSTANCE;});
   if(!accepted){pipeline.discard(ticket);pipeline.awaitBuffer();blocked++;continue;}
   submitted++;HardwareBufferRenderer.finish();Handler.drainAsync();SurfaceControl.latch();Handler.drainAsync();
   due.put(tick+2,new java.util.ArrayList<>(SurfaceControl.presentations));SurfaceControl.presentations.clear();
   // The replaced buffer was submitted at the last successful draw, which can
   // precede this tick by more than one when the smaller pool starves.
   if(!SurfaceControl.releases.isEmpty()){
    int previousTick=lastSubmittedTick;
    int releaseTick=Math.max(tick+1,previousTick+4);
    check(!released.containsKey(releaseTick),"one release per replay tick");
    released.put(releaseTick,SurfaceControl.releases.remove(0));
   }
   lastSubmittedTick=tick;
   check(HardwareBuffer.all.size()<=capacity,"bounded buffers throughout replay");
   check(pipeline.report().contains("limit=2"),"storage headroom never raises outstanding presentation limit");
  }
  if(capacity==3)check(blocked>0&&submitted<120,"three-slot baseline stalls under delayed releases");
  else check(blocked==0&&submitted==120,"four cover slots sustain every synthetic vsync under the same release timings");
  System.out.println("Synthetic 120-tick release replay: slots="+capacity+" draws="+submitted+" missedTicks="+blocked+" (not handset FPS)");
  p.close();Handler.drainAsync();Handler.holdAsync=false;SurfaceControl.releases.clear();
 }
 static void releaseWakeups()throws Exception{
  SurfaceControl.releases.clear();
  B8BufferLayer cover=new B8BufferLayer(new Context(),new SurfaceControl(),100,200,100,200);
  B8BufferLayer inner=new B8BufferLayer(new Context(),new SurfaceControl(),200,150,200,150);
  int[] coverWakes={0},innerWakes={0};
  cover.setOnBufferAvailable(()->{coverWakes[0]++;return Unit.INSTANCE;});
  inner.setOnBufferAvailable(()->{innerWakes[0]++;return Unit.INSTANCE;});
  for(int n=0;n<3;n++){check(draw(cover),"cover allocate");HardwareBufferRenderer.finish();SurfaceControl.present();}
  for(int n=0;n<3;n++){check(draw(inner),"inner allocate");HardwareBufferRenderer.finish();SurfaceControl.present();}
  check(!draw(cover)&&!draw(inner),"both panels wait at three owned slots");
  Handler.holdAsync=true;
  SyncFence slow1=new SyncFence(false),slow2=new SyncFence(false),fast=new SyncFence(true);
  SurfaceControl.releases.remove(0).accept(slow1);SurfaceControl.releases.remove(0).accept(slow2);
  check(slow1.waiting.await(1,TimeUnit.SECONDS)&&slow2.waiting.await(1,TimeUnit.SECONDS),"independent blocking fence waits started");
  check(slow1.largestWait>0&&slow1.awaitThread.startsWith("Duo-buffer-release"),"signal wait blocks release worker, never main, without zero-time polling");
  SurfaceControl.releases.remove(0).accept(fast);
  long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
  while(!Handler.hasAsync()&&System.nanoTime()<deadline)Thread.yield();
  check(Handler.hasAsync()&&fast.closed&&!slow1.closed&&!slow2.closed,"other panel release posts while both cover fences remain unsignaled");
  check(fast.awaitThread==null,"already-signaled fence goes straight to its panel without a worker wait");
  check(innerWakes[0]==0&&!draw(inner),"no buffer reuse or wake before main-thread release delivery");
  Handler.drainAsync();
  check(innerWakes[0]==1&&coverWakes[0]==0,"release wakes only its blocked panel");
  check(draw(inner),"released buffer available on next frame");HardwareBufferRenderer.finish();Handler.drainAsync();SurfaceControl.present();Handler.drainAsync();
  SyncFence alsoReady=new SyncFence(true);SurfaceControl.releases.remove(0).accept(alsoReady);
  deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
  while(!Handler.hasAsync()&&System.nanoTime()<deadline)Thread.yield();Handler.drainAsync();
  check(innerWakes[0]==1,"free buffer does not issue an unsolicited draw wake when producer is unblocked");
  cover.close();inner.close();
  deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);
  while((!slow1.closed||!slow2.closed)&&System.nanoTime()<deadline)Thread.yield();
  check(slow1.closed&&slow2.closed,"cleanup cancels unsignaled waits without the two-second live timeout");
  Handler.drainAsync();Handler.holdAsync=false;
  check(coverWakes[0]==0&&innerWakes[0]==1,"closed scene never receives availability wake");
 }

}
