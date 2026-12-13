package org.duofold.live

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.*
import android.view.*

/** One bounded scene owns the presentation across a physical primary exchange.
 * V2 freezes the outgoing panel and animates a transparent live incoming effect.
 * The outgoing image is captured before promotion, never from the vacated Home.
 * Frame-commit acknowledgements are software evidence, not visible-pixel proof. */
internal object B8Presentation {
 private val main=Handler.createAsync(Looper.getMainLooper())
 private var bars:B8SystemBars?=null
 private var barsReport="Incoming system bars: not sampled"
 private var session=0L
 private var sessionResolution=RenderQuality.DEFAULT_RESOLUTION
 private var latestSession=0L
 private var blocked=0L
 private var lastUpdate=0L
 private val sceneOrientation=B8SceneOrientation()
 private fun permitsRotation(rotation:Int)=!liveOutgoing||sceneOrientation.accepts(rotation)
 private var started=0L
 private var inputReceivedAt=0L
 private var primedSession=0L
 private var sourceReadyAt=0L
 private fun inputDelay(now:Long)=if(inputReceivedAt>0&&now>=inputReceivedAt)now-inputReceivedAt else -1L
 private var earlyClosingSource=false
 private var departureRestAngle=180f
 private var source=""
 private var task=-1
 private var homeScene=false
 private var workspaceScene=false
 private var workspaceTasks=intArrayOf()
 private fun nativeManaged()=homeScene||workspaceScene
 private var pauseReturnAt=0L
 private var pauseFadeAt=0L
 private var pauseCompleteAt=0L
 private var pauseCompletePhysical=""
 private fun pausePose(visual:Float,inner:Boolean)=HingePausePolicy.pose(visual,inner,sessionOpenAngle,HingePausePolicy.fraction(pauseReturnAt,SystemClock.elapsedRealtime(),HingePausePolicy.EASE_MS))
 private fun pauseAnimating()=pauseReturnAt>0
 private fun pauseOpacity()=1f-HingePausePolicy.fraction(pauseFadeAt,SystemClock.elapsedRealtime(),HingePausePolicy.FADE_MS)
 private var pending=false
 private var retryAt=0L
 private var captureDisplay=-1
 private var capturePhysical=""
 private var capturedPhysical=""
 private var capturedRevision=-1
 private val incomingGate=B8IncomingCapturePolicy()
 private var incomingGateKey=""
 private var incomingDecision="not sampled"
 private val captureHistory=B8CaptureHistory()
 private inline fun captureEvent(token:Long,event:()->String){if(DiagnosticWindow.active())captureHistory.add(token,SystemClock.elapsedRealtime(),event())}
 private var probedCheck=0L
 private var retainedCheck=0L
 private var primaryCheck=0L
 private var readyCheck=0L
 private var readyAt=0L
 private var readyStartedAt=0L
 private var readyPhysical=""
 // Historical evidence only; never reused to authorize a newer readiness check.
 private var lastSuccessfulReady="none"
 private var readinessPending=false
 private var readinessRetryAt=0L
 private var readinessNote=""
 private val panelShapes=HashMap<String,Pair<Int,Int>>()
 private var revision=0
 private var liveRevision=-1
 private var liveMinStamp=0L
 private var livePhysical=""
 private var livePending=false
 private var pauseCapture=false
 private var probeAllowed=false
 private var probeEpoch=0L
 private var animationEnabled=false
 private var sessionOpenAngle=172f
 private val animationStarts=HashMap<String,B8AnimationStartPolicy>()
 private var snapshots=false
 private var liveIncoming=false // Session-pinned by the shell controller, independent of later settings edits.
 private var liveOutgoing=false
 private var incomingStream:B8LiveIncoming?=null
 private var incomingStreamReport="V2 incoming stream idle"
 private val recentLiveLegs=linkedMapOf<String,String>()
 private var firstRemapStage=0L
 private var firstReady=0L
 private var backdropAtStart="host unavailable"
 private val backdropChanges=ArrayDeque<String>()
 private var backdropOmitted=0
 @JvmStatic fun backdropRequest(visible:Boolean){
  if(session==0L || !liveOutgoing)return
  if(backdropChanges.size==6){backdropChanges.removeFirst();backdropOmitted++}
  backdropChanges.addLast("${if(visible)"show" else "hide"} ${offset(SystemClock.elapsedRealtime())}")
 }
 internal fun focusedStatus():String = buildString {
  if(session!=0L && liveOutgoing)appendLine("Transition $session in progress")
  recentLiveLegs.values.forEach { appendLine(it) }
  if(isEmpty())append("No Live V2 transitions recorded in this process.")
 }.trimEnd()
 private fun liveLegSummary(state:String):Pair<String,String> {
  val panels=windows.filterIsInstance<DirectPanel>()
  val direction=panels.firstOrNull { it.isOutgoing }?.let { if(it.isCover) "Unfold" else "Fold" } ?: "Unknown direction"
  val summary=buildString {
   append("$direction · leg $session · ${sessionResolution}% effect resolution · $state")
   append("\nPrimary switch stage ${offset(firstRemapStage)} · destination window ready ${offset(firstReady)}")
   append("\nCustom photo requests · start $backdropAtStart")
   if(backdropOmitted>0)append(", $backdropOmitted earlier changes")
   for(change in backdropChanges)append(", $change")
   for(panel in panels.sortedByDescending { it.isOutgoing })append("\n${panel.compact()}")
   if(panels.size<2)append("\nMissing panel timing")
   append("\n${incomingStream?.contentRate() ?: "App image rate unmeasured"}")
  }
  return direction to summary
 }
 private fun offset(stamp:Long)=if(stamp>=session && stamp>0)"+${stamp-session} ms" else "unmeasured"
 internal fun stopPacing(){
  incomingStream?.measureContent=false
  windows.filterIsInstance<DirectPanel>().forEach{it.stopPacing()}
 }
 internal fun activeLiveSummary():Pair<Long,String>? = if(session>0 && liveOutgoing)
  session to liveLegSummary("in progress at end of recording").second else null
 private var liveRetryAt=0L
 private var original:GlassFrame?=null
 private val heldPanels=HashMap<String,GlassFrame>()
 private val foldPreviews=HashMap<String,FoldPreview>()
 private interface Panel {
  val panelId:Int;val committedPhysical:String;val committedAt:Long;val committedFrame:GlassFrame?
  fun show();fun close();fun invalidate(affectedPhysical:String?=null);fun updateState();fun validCommit(now:Long):Boolean
  fun committedSlot(now:Long):Int=if(validCommit(now))panelId else -1
  fun committedAnimation():Boolean;fun nativeImageCommitted():Boolean;fun probe();fun diagnostic():String
  fun performance():String=""
  fun releasePerformance():String=""
 }
 private val windows=ArrayList<Panel>()
 private var nativeReadinessOnly=false
 private var direct=false;private var directMapped=false;private var directStage="";private var layersPending=false
 private val layerWorker=java.util.concurrent.Executors.newSingleThreadExecutor()
 @Volatile private var acknowledgement:B8SceneReply=B8SceneReply.Empty
 private var committedStatus=""
 private var status="Coordinated B8 presentation idle"
 private var retained=""
 private var diagnosticAt=0L
 fun prepareGlass(host:StandaloneService){
  val p=host.getSharedPreferences("standalone",0)
  if(session==0L&&Build.VERSION.SDK_INT>=35&&p.getBoolean("enabled",false)&&FoldingModeSettings.coordinated(RuntimeSettings.get(host))&&
   (FoldingModeSettings.coordinatedLive(RuntimeSettings.get(host))||p.getBoolean(HandoffVisualPolicy.KEY,false)))B8GlassPrograms.prepare()
 }
 fun ownsRendering()=session!=0L // Suppress stale legacy content from source preparation onward.
 @JvmStatic fun acknowledgement():Bundle=Bundle().also{acknowledgement.writeTo(it);it.putBoolean("rotationDiagnostic",FoldImageDiagnostic.observing())}
 @JvmStatic fun report()=status+"\nSession effect resolution: $sessionResolution% per dimension\nSession standard Windowed Glass: $animationEnabled; normal shader and saved controls; backend=${if(direct&&liveOutgoing) "independent moving layers with a black guard on opens" else if(direct) "independent moving layers" else "legacy logical windows"}; ${if(liveOutgoing) "Live Screen V2 with a native incoming app and panel-specific live glass" else if(liveIncoming) "Screenshot Duo V2: frozen outgoing + transparent incoming live glass" else "moving captures enabled on direct path"}\n"+B8OutgoingPrefetch.report()+"\nIncoming capture: "+incomingDecision+"\n"+(bars?.report()?:barsReport)+"\n"+(incomingStream?.report()?:incomingStreamReport)+"\n"+HomeFrames.status+"\n"+WorkspaceFrames.status+"\n"+retained+"\n"+CompositionDiagnostic.report()+"\n"+WallpaperVisibilityProbe.report()+"\n"+FoldThermalTrace.report()+"\n"+captureHistory.report()
 private val guard=object:Runnable{override fun run(){
  if(session==0L)return
  val host=StandaloneService.instance
  val now=SystemClock.elapsedRealtime()
  if(host==null||!allowed(host)||now-lastUpdate>B8AngleContinuity.leaseMs(direct&&original!=null)||now-started>=30000){blocked=session;clear("lease/lock/timeout");return}
  main.postDelayed(this,100)
 }}
 private fun allowed(context:Context):Boolean {
  val prefs=context.getSharedPreferences("standalone",0)
  return prefs.getBoolean("enabled",false)&&FoldingModeSettings.coordinated(RuntimeSettings.get(context))&&LiveAngles.effectAllowed&&(LiveAngles.fresh()||B8AngleContinuity.retain(session!=0L&&direct,original!=null,LiveAngles.ageMs()))&&context.getSystemService(PowerManager::class.java).isInteractive&&!context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
 }
 @JvmStatic fun clear(reason:String){
  val was=session
  if(was!=0L&&liveOutgoing)org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.appHandoff(0,0,false)
  if(was!=0L && liveOutgoing){
   val (direction,summary)=liveLegSummary(reason)
   recentLiveLegs.remove(direction)
   recentLiveLegs[direction]=summary
   FlashCapture.legFinished(was,summary)
  }
  incomingStream?.let{if(!liveOutgoing && DiagnosticWindow.active())incomingStreamReport=it.report();it.close()};incomingStream=null
  bars?.let{if(DiagnosticWindow.active())barsReport=it.report();it.close()};bars=null
  if(was!=0L){
   RecoveryLog.add("B8 COVERAGE_REMOVAL session=$was reason=$reason stage=$directStage primaryCheck=$primaryCheck readyCheck=$readyCheck readyAgeMs=${if(readyAt>0)SystemClock.elapsedRealtime()-readyAt else -1} lastSuccessfulReady=[$lastSuccessfulReady] capturePending=${pending||livePending} nativeReadinessPending=$readinessPending angleAgeMs=${LiveAngles.ageMs()} mainUpdateGapMs=${SystemClock.elapsedRealtime()-lastUpdate}; removing owned layers; historical readiness is not a release gate or optical claim")
   FoldImageDiagnostic.end(was,reason)
   if(!direct)CompositionDiagnostic.legFinished(was)
  }
  // Keep earlier fast/slow fold decisions alongside their duration, beyond the
  // short lifecycle log. Unknown transient logical mappings are not panels.
  if(!liveOutgoing && DiagnosticWindow.active())FoldThermalTrace.end(StandaloneService.instance,reason,animationStarts.entries.filter{PanelIdentityPolicy.known(it.key)}.sortedBy{it.key}.joinToString("; "){"${it.key}=${it.value.status()}"})
  if(was!=0L&&!liveOutgoing&&DiagnosticWindow.active()){
   retained=windows.joinToString("\n"){it.diagnostic()}
   // One compact row per physical panel survives the history's per-entry bound.
   // Previously the outgoing renderer's long END row truncated the incoming one.
   windows.forEach{panel->
    listOf(panel.performance(),panel.releasePerformance()).filter{it.isNotEmpty()}.forEach{captureEvent(was){it}}
   }
   RecoveryLog.add("B8 final readiness session=$was: $retained");captureEvent(was){"END reason=$reason; $incomingDecision; $incomingStreamReport; ${barsReport.lineSequence().firstOrNull()}; $retained"}
  }
  if(DiagnosticWindow.active()&&was!=0L&&!liveIncoming&&!workspaceScene&&HandoffVisualPolicy.ANIMATION_ENABLED){val finalTask=task;val physical=PanelIdentity.identity(StandaloneService.instance?.getSystemService(DisplayManager::class.java)?.getDisplay(0));main.postDelayed({if(session==0L)WallpaperVisibilityProbe.sample(was,"AFTER_CLEANUP",finalTask,physical,0)},200)}
  pauseReturnAt=0;pauseFadeAt=0;pauseCompleteAt=0;pauseCompletePhysical="";layersPending=false;probeAllowed=false;probeEpoch++;session=0;primaryCheck=0;retainedCheck=0;probedCheck=0;readyCheck=0;readyAt=0;readyPhysical="";readyStartedAt=0;readinessPending=false;readinessRetryAt=0;capturedRevision=-1;capturedPhysical="";incomingGateKey="";liveRetryAt=0;pending=false;livePending=false;livePhysical="";liveRevision=-1;acknowledgement=B8SceneReply.Empty;sceneOrientation.observe(0,-1);main.removeCallbacks(guard)
  windows.forEach{it.close()};windows.clear();foldPreviews.values.forEach{it.close()};foldPreviews.clear();animationStarts.clear();if(was!=0L&&snapshots)StandaloneService.instance?.onFrame(false,0f);original=null;heldPanels.clear();GlassFrames.b8CapturePause(false)
  status="Coordinated B8 presentation released: $reason"
  lastSuccessfulReady="none"
  if(reason!="new session")B8OutgoingPrefetch.clear(reason)
  if(was!=0L){
   RecoveryLog.add("B8 PRESENTATION_RELEASE session=$was reason=$reason")
   if(animationEnabled&&direct&&reason!="service destroyed")StandaloneService.instance?.let{prepareGlass(it)}
  }
 }
 private var configuredRevision=-1L
 @JvmStatic fun update(context:Context,info:Bundle?){
  val next=info?.getLong("session")?:0L
  val settings=RuntimeSettings.get(context)
  if(next==0L&&session==0L&&configuredRevision==settings.revision()){GlassFrames.b8CapturePause(info?.getBoolean("pauseCapture")==true);return}
  GlassFrames.configure(context)
  B8PanelGeometry.initialize(context)
  snapshots=FoldingModeSettings.coordinatedSnapshots(settings)
  configuredRevision=settings.revision()
  val host=StandaloneService.instance
  if(next==0L||host==null||!allowed(context)) {if(session!=0L)clear("controller/setting ended");GlassFrames.b8CapturePause(info?.getBoolean("pauseCapture")==true);return}
  if(next==blocked)return
  // A short angle-delivery gap must not tear down the physical layers while
  // the shell still owns the handoff. Report only the expiring hold,
  // and do no new work. Hard lock/power/settings gates above still end it.
  if(!LiveAngles.fresh()){
   if(next!=session){if(session!=0L)clear("stale input changed session");return}
   lastUpdate=SystemClock.elapsedRealtime();bars?.setWorkAllowed(false);publishHeldFrame()
   status="B8 retaining last frame during angle gap; ageMs=${LiveAngles.ageMs()}; no motion or readiness acknowledgement"
   return
  }
  nativeReadinessOnly=info?.getBoolean("nativeReadinessOnly")==true
  direct=info?.getBoolean("direct")==true;directMapped=info?.getBoolean("sceneMapped")==true;directStage=info?.getString("directStage","")?:""
  if(next!=session){
   clear("new session");liveIncoming=direct&&info!!.getBoolean("liveIncoming",false);liveOutgoing=liveIncoming&&info!!.getBoolean("liveOutgoing",false);sessionResolution=RenderQuality.sceneResolution(AdaptiveResolution.beginAnimation(context.getSharedPreferences("standalone",0)),liveOutgoing);animationEnabled=liveOutgoing||context.getSharedPreferences("standalone",0).getBoolean(HandoffVisualPolicy.KEY,false);incomingDecision=if(liveIncoming) "V2 live incoming texture; transparent native reveal; no retained destination snapshot" else "not sampled";session=next;latestSession=next;homeScene=info!!.getBoolean("home",false);workspaceScene=info.getBoolean("workspace",false);workspaceTasks=info.getIntArray("workspaceTasks")?:intArrayOf()
   earlyClosingSource=liveOutgoing&&info!!.getBoolean("earlyClosingSource")
   departureRestAngle=info!!.getFloat("departureRestAngle",180f).takeIf{it.isFinite()&&it in 165f..180f}?:180f
   FoldImageDiagnostic.stop("new coordinated session")
   CompositionDiagnostic.pauseForAnimation(animationEnabled&&!direct)
   if((liveOutgoing||!liveIncoming)&&(!animationEnabled||direct)){val armed=CompositionDiagnostic.begin(next,direct,liveOutgoing);if(armed&&direct)FoldImageDiagnostic.begin(context,next)}
   firstRemapStage=0L;firstReady=0L
   if(liveOutgoing){
    backdropAtStart=org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.backdropState()
    if(backdropAtStart=="host unavailable")backdropAtStart+=" ("+org.duofold.live.wallpaperlayer.WallpaperRestore.status+")"
    backdropChanges.clear();backdropOmitted=0
   }
   if(!liveOutgoing && DiagnosticWindow.active())FoldThermalTrace.begin(context,next,sessionResolution)
   started=SystemClock.elapsedRealtime();inputReceivedAt=info.getLong("inputReceivedAt");sourceReadyAt=0;source=info.getString("source","");task=info.getInt("task",-1);retryAt=0
   if(liveIncoming)incomingStream=B8LiveIncoming(host,next,source,sessionResolution,liveOutgoing){affectedPhysical->windows.forEach{it.invalidate(affectedPhysical)}}.also{it.measureContent=liveOutgoing&&FlashCapture.pacingLeg(next)}
   val barMode=if(direct&&!liveIncoming)SystemBarExperimentPolicy.mode(context.getSharedPreferences("standalone",0).getInt(SystemBarExperimentPolicy.KEY,0)) else 0
   if(barMode!=0)bars=B8SystemBars(next,source,barMode){windows.forEach{it.invalidate()}}
   else barsReport="System bars experiment: OFF"
   sessionOpenAngle=context.getSharedPreferences("standalone",0).getFloat("open_threshold",172f)
   committedStatus=if(liveOutgoing) "Live Screen V2 coordinated native handoff committed; session=$session" else if(liveIncoming) "Screenshot Duo V2: outgoing screenshot + incoming live glass committed; session=$session" else "B8 ${if(snapshots) "retained screenshots" else "live app + glass"} committed on both panels; outgoing held to endpoint; session=$session"
   main.postDelayed(guard,100)
   if(snapshots){host.onFrame(false,0f);RecoveryLog.add("B8 LEGACY_HOST_SUPPRESSED session=$next; preparation through cleanup")}
  }
  sceneOrientation.observe(next,info?.getInt("heldRotation",-1)?:-1)
  if(liveOutgoing && directStage=="AFTER_PRIMARY" && firstRemapStage==0L){
   firstRemapStage=SystemClock.elapsedRealtime()
   FoldImageDiagnostic.remap(session,firstRemapStage)
  }
  // Home can be recreated by Android at remap. Only the shell's verified
  // focused Home identity may replace its task; app routes keep their exact task.
  val nextTasks=info?.getIntArray("workspaceTasks")?:intArrayOf()
  if(nativeManaged()&&(task!=info?.getInt("task",-1)||!workspaceTasks.contentEquals(nextTasks))){
   incomingStream?.invalidateNativeLayout()
   task=info?.getInt("task",-1)?:-1;workspaceTasks=nextTasks;readyAt=0;readyCheck=0;retainedCheck=0;readinessRetryAt=0
  }
  if(pauseReturnAt!=(info?.getLong("pauseReturnAt")?:0L)){pauseCompleteAt=0;pauseCompletePhysical=""}
  pauseReturnAt=info?.getLong("pauseReturnAt")?:0L;pauseFadeAt=info?.getLong("pauseFadeAt")?:0L
  if(!liveOutgoing && DiagnosticWindow.active())FoldThermalTrace.sample(context)
  lastUpdate=SystemClock.elapsedRealtime()
  // Observe travel even before capture/window creation, so a quick reversal cannot
  // make a missed startup window appear eligible again.
  val dm=host.getSystemService(DisplayManager::class.java)
  for(id in 0..1){val physical=PanelIdentity.identity(dm.getDisplay(id));if(PanelIdentityPolicy.known(physical))animationStart(physical).forFrame(LiveAngles.currentAngle())}
  val allowProbe=info?.getBoolean("compositionProbeAllowed")==true
  if(allowProbe!=probeAllowed){probeAllowed=allowProbe;probeEpoch++}
  val nextRevision=info?.getInt("revision")?:0
  if(revision!=nextRevision && !(liveOutgoing && pauseReturnAt>0))incomingStream?.invalidateNativeLayout()
  revision=nextRevision
  captureDisplay=info?.getInt("captureDisplay",-1)?:-1;capturePhysical=info?.getString("capturePhysical","")?:""
  pauseCapture=info?.getBoolean("pauseCapture")==true
  GlassFrames.b8CapturePause(pauseCapture)
  incomingStream?.update(animationEnabled&&directMapped&&windows.size==2&&!nativeReadinessOnly&&pauseReturnAt==0L&&LiveAngles.currentAngle()>2f&&LiveAngles.currentAngle()<sessionOpenAngle,
   revision,refreshSource=original!=null&&!nativeManaged()&&!pauseCapture&&info?.getBoolean("primaryRequested")!=true)
  if(!nativeReadinessOnly&&pauseReturnAt==0L&&original==null&&!pending&&lastUpdate>=retryAt&&task>=0){
   pending=true;val token=session;val requestedTasks=workspaceTasks.clone()
   captureOutgoingScene(context,info!!){frame,note,retryDelay->
    if(token!=session||pauseReturnAt>0){discardUnpublished(frame);return@captureOutgoingScene}
    if(nativeReadinessOnly){pending=false;discardUnpublished(frame);return@captureOutgoingScene}
    pending=false
    if(!requestedTasks.contentEquals(workspaceTasks)){discardUnpublished(frame);return@captureOutgoingScene}
    if(frame==null||frame.physicalId!=source||!permitsRotation(frame.rotation)){if(homeScene)discardUnpublished(frame);status="B8 presentation waiting for exact outgoing app: $note";retryAt=SystemClock.elapsedRealtime()+(retryDelay?:100);return@captureOutgoingScene}
    bars?.accept(frame)
    original=frame;sourceReadyAt=SystemClock.elapsedRealtime();heldPanels[source]=frame;livePhysical=source;liveRevision=revision;liveMinStamp=frame.stamp
    panelShapes[source]=minOf(frame.width,frame.height) to maxOf(frame.width,frame.height)
    attachPanels(host,token,frame)
    if(!primeFirstFrames())windows.forEach{it.invalidate()} // Wake already-prepared renderers on this callback, not the next angle poll.
    captureEvent(token){"SOURCE physical=$source task=$task stamp=${frame.stamp}; $note"}
    RecoveryLog.add("B8 SOURCE_CAPTURE_READY session=$token elapsed=${sourceReadyAt-started}ms inputToCaptureMs=${inputDelay(sourceReadyAt)}; selected-app capture, not optical proof")
   }
  }
  // Physical roots, GPU buffers and the shader need no screenshot. Prepare them
  // concurrently with the guarded capture; roots stay hidden until the first draw.
  if(direct&&directMapped||original!=null)attachPanels(host,session,original)
  primeFirstFrames()
  val selected=dm.getDisplay(captureDisplay);val identity=PanelIdentity.identity(selected)
  val destination=(captureDisplay==1||direct&&captureDisplay==0)&&identity==capturePhysical
  // A prewarmed app image can be valid on D1 and then rotate or resize on D0.
  // Revoke its capture acknowledgement before deciding whether to retry.
  val primaryCapture = direct && destination && captureDisplay == 0
  if (primaryCapture && capturedRevision == revision && capturedPhysical == identity &&
      !matchesDisplay(heldPanels[identity], selected)) {
   capturedRevision = -1
   capturedPhysical = ""
  }
  val needsCapture=if(destination)capturedRevision!=revision||capturedPhysical!=identity else captureDisplay==0&&!snapshots&&!pauseCapture&&(liveRevision!=revision||livePhysical!=identity)
  val nextCheck=info?.getLong("primaryCheck")?:0L
  if(nextCheck!=primaryCheck){
   if(nextCheck>0&&windows.any{it is DirectPanel&&it.waitingForOpening})incomingStream?.invalidateNativeLayout()
   retainedCheck=0;readinessRetryAt=0;readyCheck=0;readyAt=0;readyStartedAt=0;readyPhysical=""
  }
  primaryCheck=nextCheck
  val readyTarget=info?.getString("primaryCheckPhysical","")?:""
  val gateKey="$session:$revision:$captureDisplay:$capturePhysical"
  // A transient unverified mapping must not reset the same route's retry budget.
  if(captureDisplay>=0&&gateKey!=incomingGateKey){incomingGateKey=gateKey;incomingGate.reset(lastUpdate);liveRetryAt=0}
  if(!liveIncoming&&!nativeReadinessOnly&&pauseReturnAt==0L&&original!=null&&needsCapture&&!livePending&&lastUpdate>=liveRetryAt&&PanelIdentityPolicy.known(identity)){
   livePending=true;val token=session;val rev=revision;val displayId=captureDisplay;val requestKey=gateKey;val selectedTask=task;val requestedRotation=selected?.rotation;val captureRequestedAt=SystemClock.elapsedRealtime()
   val captureCheck = if (direct && snapshots && !workspaceScene && destination && displayId == 0 && readyTarget == identity) primaryCheck else 0L
   captureScene(task,identity,displayId){frame,note,retryDelay->
    if(token!=session||pauseReturnAt>0){discardUnpublished(frame);return@captureScene}
    livePending=false
    if(nativeReadinessOnly||requestKey!=incomingGateKey||rev!=revision||selectedTask!=task||destination&&(captureDisplay!=displayId||capturePhysical!=identity)){discardUnpublished(frame);return@captureScene}
    val receivedDisplay = dm.getDisplay(displayId)
    if(frame!=null && frame.physicalId==identity && PanelIdentity.identity(receivedDisplay)==identity &&
      frame.rotation==requestedRotation && receivedDisplay?.rotation==requestedRotation &&
      (!primaryCapture || matchesDisplay(frame, receivedDisplay))){
     if(destination&&frame.homeContent==null){
      val now=SystemClock.elapsedRealtime()
      val decision=incomingGate.evaluate(frame.darkSamples,now)
      incomingDecision="$decision attempts=${incomingGate.attempts()} darkSamples=${frame.darkSamples}/1024 routeElapsedMs=${incomingGate.elapsed(now)} captureMs=${now-captureRequestedAt} sessionElapsedMs=${now-started}"
      RecoveryLog.add("B8 INCOMING_CAPTURE_DECISION session=$token revision=$rev physical=$identity stamp=${frame.stamp} $incomingDecision; capture evidence only")
      captureEvent(token){"DESTINATION physical=$identity task=$task revision=$rev stamp=${frame.stamp} $incomingDecision; $note"}
      if(decision==B8IncomingCapturePolicy.RETRY){
       discardUnpublished(frame);liveRetryAt=now+incomingGate.retryDelayMs();publish();return@captureScene
      }
     }
     if(homeScene&&frame.homeContent!=null){incomingDecision=frame.exclusions;captureEvent(token){"DESTINATION physical=$identity task=$task revision=$rev stamp=${frame.stamp}; $note"}}
     bars?.accept(frame)
     heldPanels[identity]=frame;livePhysical=identity;liveRevision=rev;liveMinStamp=frame.stamp
     if(destination){capturedRevision=rev;capturedPhysical=identity;if(!workspaceScene&&HandoffVisualPolicy.ANIMATION_ENABLED)WallpaperVisibilityProbe.sample(token,"INCOMING_CAPTURE",task,identity,displayId,true)}
     windows.forEach{it.invalidate()}
     if (captureCheck > 0 && !readinessPending)
      acceptCaptureObservation(dm, frame, captureCheck, captureRequestedAt)
     RecoveryLog.add("B8 INCOMING_APP_DRAWN session=$token revision=$rev physical=$identity display=$displayId; before shield, not optical proof")
    }else{discardUnpublished(frame);val now=SystemClock.elapsedRealtime();liveRetryAt=retryDelay?.let{now+it}?:incomingGate.nextEmptyRetryAt(homeScene,note,captureRequestedAt,now);val delay=(liveRetryAt-now).coerceAtLeast(0L);captureEvent(token){"RETAIN_SOURCE physical=$identity task=$task revision=$rev retryMs=$delay; $note"};RecoveryLog.add("B8 retaining app image; incoming pending: $note; retryMs=$delay")}
   }
  }
  val d=dm.getDisplay(0)
  if(primaryCheck>0&&!readinessPending&&lastUpdate>=readinessRetryAt&&d?.state==Display.STATE_ON&&permitsRotation(d.rotation)&&PanelIdentity.identity(d)==readyTarget&&(liveIncoming||nativeReadinessOnly||pauseReturnAt>0||(!nativeManaged()&&!destination)||capturedRevision==revision&&capturedPhysical==readyTarget)){
   val size=B8PanelGeometry.size(d);val token=session;val check=primaryCheck;val selectedTask=task;val selectedTasks=workspaceTasks.clone();val revAtRequest=revision;val rotation=d.rotation;val requestedAt=SystemClock.elapsedRealtime();readinessPending=true
   GlassFrames.incomingReadyTimed(task,readyTarget,size.x,size.y,if(workspaceScene)selectedTasks else null){ok,note,observedAt->
    if(token!=session)return@incomingReadyTimed
    readinessPending=false
    // An old in-flight result must not delay or acknowledge a replacement check.
    if(check!=primaryCheck||selectedTask!=task||!selectedTasks.contentEquals(workspaceTasks)){readinessRetryAt=0;return@incomingReadyTimed}
    val current=dm.getDisplay(0);val shape=current?.let{B8PanelGeometry.size(it)}?:Point()
    val retained=heldPanels[readyTarget]
    val matchingSnapshot=retained!=null&&B8SnapshotPolicy.matches(
     readyTarget,size.x,size.y,rotation,retained.physicalId,retained.width,retained.height,retained.rotation)
    val valid=ok&&check==primaryCheck&&current?.state==Display.STATE_ON&&current.rotation==rotation&&permitsRotation(rotation)&&shape==size&&PanelIdentity.identity(current)==readyTarget&&(liveIncoming||nativeReadinessOnly||pauseReturnAt>0||!snapshots||matchingSnapshot)
    if(liveOutgoing&&revAtRequest!=revision){readinessRetryAt=0;return@incomingReadyTimed}
    val windowFresh=valid&&B8SnapshotPolicy.currentObservation(check,primaryCheck,requestedAt,observedAt,SystemClock.elapsedRealtime())
    if(windowFresh || !liveOutgoing || pauseReturnAt==0L)incomingStream?.nativeWindow(readyTarget,size.x,size.y,rotation,windowFresh)
    if(liveOutgoing&&windowFresh&&readyTarget!=source&&firstReady==0L)firstReady=observedAt
    if(valid)bars?.nativeReady(readyTarget)
    // The alpha.32 image bundle showed wallpaper baked into PRIMARY_SNAPSHOT_REFRESH
    // captures during remap, despite explicit exclusions. Keep the pre-shield native
    // panel image. HAS_DRAWN is still checked after remap; it is not image cleanliness.
    // Missing/wrong geometry never falls back to a transition-time display capture.
    if(valid&&!liveIncoming&&!nativeReadinessOnly&&pauseReturnAt==0L&&snapshots&&retainedCheck!=check){
     retainedCheck=check
     RecoveryLog.add(if(workspaceScene) "B8 WORKSPACE_PRIMARY_SNAPSHOT session=$token check=$check physical=$readyTarget tasks=${workspaceTasks.contentToString()} stamp=${retained?.stamp}; guarded native workspace capture after remap; software evidence only" else if(homeScene) "B8 HOME_PRIMARY_SNAPSHOT session=$token check=$check physical=$readyTarget task=$task stamp=${retained?.stamp}; guarded native Home capture after remap; software evidence only" else "B8 PRIMARY_SNAPSHOT_RETAINED session=$token check=$check physical=$readyTarget stamp=${retained?.stamp}; matching pre-shield image; no remap recapture; software evidence only")
    }
    readinessRetryAt=SystemClock.elapsedRealtime()+50
    readyCheck=check;readyAt=if(valid)observedAt else 0;readyStartedAt=if(valid)requestedAt else 0;readyPhysical=if(valid)readyTarget else ""
    if(valid)lastSuccessfulReady="check=$check physical=$readyTarget at=$observedAt revision=$revision"
    val observation="check=$check physical=$readyTarget ready=$valid window=$note "+if(liveIncoming) "snapshot=not-required; V2 native incoming" else "snapshotMatches=$matchingSnapshot"
    if(observation!=readinessNote){readinessNote=observation;RecoveryLog.add("B8 PRIMARY_APP_WINDOW session=$token $observation")}
    if(DiagnosticWindow.active()&&valid&&!liveIncoming&&!workspaceScene&&probedCheck!=check&&HandoffVisualPolicy.ANIMATION_ENABLED){
     probedCheck=check;val selectedTask=task;val stage="AFTER_READY_$check"
     RecoveryLog.add("B8 PIXEL_PROBE_SCHEDULED session=$token stage=$stage delayMs=200")
     main.postDelayed({
      // primaryCheck intentionally becomes zero after reveal. It is not a probe lease.
      // Permit cleanup of this episode, but never capture a subsequent episode as this one.
      if(!B8ProbePolicy.accepts(token,latestSession))WallpaperVisibilityProbe.skipped(token,stage,"superseded session=$session")
      else WallpaperVisibilityProbe.sample(token,stage+"_VISIBLE",selectedTask,readyTarget,0){
       if(!B8ProbePolicy.accepts(token,latestSession))WallpaperVisibilityProbe.skipped(token,stage+"_UNDERLAY","superseded session=$session")
       else WallpaperVisibilityProbe.sample(token,stage+"_UNDERLAY",selectedTask,readyTarget,0,true)
      }
     },200)
    }

    publish()
   }
  }
  bars?.setWorkAllowed(!liveIncoming&&direct&&directMapped&&directStage.isEmpty()&&primaryCheck==0L&&!readinessPending&&!pending&&!livePending&&pauseReturnAt==0L&&LiveAngles.currentAngle()>2f&&LiveAngles.currentAngle()<sessionOpenAngle)
  bars?.tick()
  windows.toList().forEach{it.updateState();it.probe()}
  publish()
 }
 private fun matchesDisplay(frame: GlassFrame?, display: Display?): Boolean {
  if (frame == null || display == null || display.state != Display.STATE_ON) return false
  val size = B8PanelGeometry.size(display)
  return B8SnapshotPolicy.matches(PanelIdentity.identity(display), size.x, size.y, display.rotation,
    frame.physicalId, frame.width, frame.height, frame.rotation)
 }

 // The caller has checked the session, task, revision, destination and rotation.
 // Publication still requires this exact frame to commit on the current primary.
 private fun acceptCaptureObservation(dm: DisplayManager, frame: GlassFrame, check: Long, startedAt: Long) {
  val observedAt = frame.windowObservedAt
  val now = SystemClock.elapsedRealtime()
  if (!B8SnapshotPolicy.currentObservation(check, primaryCheck, startedAt, observedAt, now)) return
  if (!matchesDisplay(frame, dm.getDisplay(0))) return
  retainedCheck = check
  readyCheck = check
  readyAt = observedAt
  readyStartedAt = startedAt
  readyPhysical = frame.physicalId
  readinessRetryAt = observedAt + if(homeScene) 50L else 100L
  lastSuccessfulReady = "check=$check physical=$readyPhysical at=$observedAt revision=$revision"
  val event=if(homeScene)"HOME_PRIMARY_SNAPSHOT" else "APP_PRIMARY_SNAPSHOT"
  RecoveryLog.add("B8 $event session=$session check=$check physical=$readyPhysical task=$task stamp=${frame.stamp} observation=capture-post-guard at=$observedAt; independent confirmation pending")
  publish()
 }

 private fun captureOutgoingScene(context:Context,info:Bundle,done:(GlassFrame?,String,Long?)->Unit){
  val token=session;val selectedTask=task;val physical=source
  val normal={
   if(session==token&&pauseReturnAt==0L&&!nativeReadinessOnly&&allowed(context))captureScene(selectedTask,physical,0,done)
   else done(null,"source session ended",null)
  }
  val claimed=direct&&snapshots&&animationEnabled&&B8OutgoingPrefetch.claim(info,sessionResolution){frame,note->
   if(frame!=null)done(frame,note,null) else normal()
  }
  if(!claimed)normal()
 }

 private fun captureScene(task:Int,physical:String,display:Int,done:(GlassFrame?,String,Long?)->Unit){
  val host=StandaloneService.instance
  if(workspaceScene){
   if(display!=0){done(null,"Multitask layout stays on native primary",100);return}
   if(host!=null&&org.duofold.live.wallpaperlayer.WallpaperRestore.enabled(host)){
    WorkspaceFrames.incoming(workspaceTasks,physical,animationEnabled){frame,note,retry->done(frame,note,retry)}
   }else GlassFrames.incoming(task,physical,display,animationEnabled,includeWallpaper=true,workspaceTasks=workspaceTasks.clone()){frame,note->done(frame,note,null)}
  }else if(homeScene&&host!=null&&org.duofold.live.wallpaperlayer.WallpaperRestore.enabled(host)){
   if(display!=0){done(null,"Home remains under Android control on D0",100);return}
   HomeFrames.incoming(task,physical,animationEnabled,original?.homeContent){frame,note,retry->done(frame,note,retry)}
  }else {
   val percent=if(!homeScene&&direct&&snapshots&&animationEnabled&&host!=null)
    GlassEffectSettings.bufferDimension(host.getSharedPreferences("standalone",0),100,sessionResolution) else 0
   GlassFrames.incoming(task,physical,display,animationEnabled,includeWallpaper=homeScene,homeReference=if(homeScene)original?.homeContent else null,
    expectOpaque=original?.opaqueAppReference==true||heldPanels[physical]?.opaqueAppReference==true,appRasterPercent=percent){frame,note->done(frame,note,null)}
  }
 }
 private fun previewAnimating(physical:String)=foldPreviews[physical]?.animating()==true
 private fun drawScene(canvas:Canvas,frame:GlassFrame,physical:String,w:Int,h:Int,rotation:Int,raw:Float,normal:(Canvas,GlassFrame,FoldFrameStyle)->Unit){
  val saved=canvas.save()
  val effectFrame=bars?.effectFrame(frame,physical,w,h,rotation)?:frame
  try{drawSceneContent(canvas,effectFrame,physical,w,h,rotation,raw,normal)}finally{canvas.restoreToCount(saved)}
  bars?.draw(canvas,physical,w,h,rotation)
 }
 private fun drawSceneContent(canvas:Canvas,frame:GlassFrame,physical:String,w:Int,h:Int,rotation:Int,raw:Float,normal:(Canvas,GlassFrame,FoldFrameStyle)->Unit){
  val sourceFrame=original
  if(sourceFrame==null){normal(canvas,frame,FoldFrameStyle.STANDARD);return}
  val app=(animationEnabled||snapshots)&&B8PlaceholderPolicy.appPreview(nativeManaged(),source,sourceFrame.physicalId,physical)
  if(!app&&!FoldPreviewPolicy.eligible(homeScene,sourceFrame.width,sourceFrame.height,w,h)){normal(canvas,frame,FoldFrameStyle.STANDARD);return}
  var preview=foldPreviews[physical]
  if(preview==null||preview.width!=w||preview.height!=h||preview.rotation!=rotation){
   preview?.close();preview=FoldPreview(sourceFrame,w,h,rotation,app);foldPreviews[physical]=preview
  }
  val native=B8SnapshotPolicy.matches(physical,w,h,rotation,frame.physicalId,frame.width,frame.height,frame.rotation)
  preview.draw(canvas,frame,native,raw,sessionOpenAngle,normal)
 }
 // Only frames that have never been submitted to a renderer may be recycled here.
 private fun discardUnpublished(frame:GlassFrame?){frame?:return;(frame.levels+frame.bitmap+listOfNotNull(frame.homeLayer)).distinct().forEach{if(!it.isRecycled)it.recycle()}}
 private fun releaseUnclaimedRoots(reply:Bundle?){
  for(n in 0..1)reply?.getBundle("p$n")?.let { row ->
   row.getParcelable("root",SurfaceControl::class.java)?.release()
   row.getParcelable("openingGuard",SurfaceControl::class.java)?.release()
  }
 }
 private fun primeFirstFrames():Boolean{
  if(session==0L||primedSession==session||!liveOutgoing||!directMapped||original==null||windows.size!=2||
     pauseReturnAt>0||nativeReadinessOnly)return false
  // Both capture-exclusion roots must be installed before either frame runs.
  // Only the first submit can bypass waiting for the next app vsync.
  val first=windows[0] as? DirectPanel?:return false
  val second=windows[1] as? DirectPanel?:return false
  primedSession=session
  if(first.isOutgoing){first.primeFirstFrame();second.primeFirstFrame()}
  else{second.primeFirstFrame();first.primeFirstFrame()}
  return true
 }
 private fun attachPanels(host:StandaloneService,token:Long,frame:GlassFrame?){
  if(direct){
   if(windows.isNotEmpty()||layersPending)return
   layersPending=true;val preparationStarted=SystemClock.elapsedRealtime()
   layerWorker.execute{
    var bundle:Bundle?=null;var failure:String?=null
    val p=Parcel.obtain();val r=Parcel.obtain()
    try{p.writeInterfaceToken(AngleReader.DESCRIPTOR);p.writeLong(token);LiveAngles.previewCommand(10,p,r);r.readException();bundle=r.readBundle(SurfaceControl::class.java.classLoader)}catch(e:Exception){failure=e.javaClass.simpleName}finally{p.recycle();r.recycle()}
    val reply=bundle;val problem=failure;val rootsReady=SystemClock.elapsedRealtime()
    main.post{
     val attachStart=SystemClock.elapsedRealtime()
     if(token!=session){releaseUnclaimedRoots(reply);return@post}
     layersPending=false
     if(problem!=null){blocked=token;clear("independent scene unavailable: $problem");return@post}
     if(reply==null)return@post
     try{for(n in 0..1){val row=reply.getBundle("p$n")?:error("missing physical root")
      val panel=DirectPanel(host,token,row);row.remove("root");row.remove("openingGuard");windows.add(panel);panel.show()}
      primeFirstFrames()
      RecoveryLog.add("B8 RENDERERS_PREPARED session=$token elapsedMs=${SystemClock.elapsedRealtime()-started} inputToRenderersMs=${inputDelay(SystemClock.elapsedRealtime())} preparationMs=${SystemClock.elapsedRealtime()-preparationStarted} rootFetchMs=${rootsReady-preparationStarted} mainQueueMs=${attachStart-rootsReady} attachMs=${SystemClock.elapsedRealtime()-attachStart} capturePending=${original==null} renderers=${windows.size} liveIncoming=$liveIncoming; hidden until fresh content submission")}
     catch(e:Exception){releaseUnclaimedRoots(reply);blocked=token;clear("independent scene attachment: ${e.javaClass.simpleName}")}
    }
   }
   return
  }
  frame?:return
  try{val dm=host.getSystemService(DisplayManager::class.java)
   // Learn both shapes before the first window chooses its shared raster extent.
   for(id in 0..1){val d=dm.getDisplay(id)?:continue;val identity=PanelIdentity.identity(d)
    if(d.state!=Display.STATE_ON||!PanelIdentityPolicy.known(identity)||windows.any{it.panelId==id})continue
    check(BuiltInPanel.accepts(d));val size=B8PanelGeometry.size(d);panelShapes[identity]=minOf(size.x,size.y) to maxOf(size.x,size.y)
   }
   for(id in 0..1){if(windows.any{it.panelId==id})continue;val d=dm.getDisplay(id)?:continue;val identity=PanelIdentity.identity(d)
    if(d.state!=Display.STATE_ON||!PanelIdentityPolicy.known(identity))continue
    check(BuiltInPanel.accepts(d));val size=B8PanelGeometry.size(d);panelShapes[identity]=minOf(size.x,size.y) to maxOf(size.x,size.y)
    val w=PanelWindow(host,d,token,frame);windows.add(w);w.show()
   }
  }catch(e:Exception){blocked=token;clear("attachment failed: ${e.message}")}
 }
 private fun shapeMatches(identity:String,w:Int,h:Int):Boolean {val shape=panelShapes[identity]?:return false;return B8RenderPolicy.matchesPanelShape(shape.first,shape.second,w,h)}
 private fun animationStart(identity:String)=animationStarts.getOrPut(identity){B8AnimationStartPolicy(animationEnabled)}
 private fun publishHeldFrame(){
  val now=SystemClock.elapsedRealtime()
  val age=LiveAngles.ageMs()
  val held=B8AngleContinuity.retain(session!=0L&&direct&&directMapped,original!=null,age) &&
   windows.size==2 && windows.all{it.committedFrame!=null}
  if(held&&acknowledgement !is B8SceneReply.Held)
   captureEvent(session){"ANGLE_GAP_HOLD ageMs=$age; committed frames retained"}
  // The deadline follows the last hinge sample. Replaying this message cannot extend it.
  acknowledgement=if(held)B8SceneReply.Held(session,now-age+B8AngleContinuity.leaseMs(true)) else B8SceneReply.Empty
 }
 private fun publish(){
  if(!LiveAngles.fresh()){publishHeldFrame();return}
  if(acknowledgement is B8SceneReply.Held)captureEvent(session){"ANGLE_GAP_END; fresh angle received"}
  val now=SystemClock.elapsedRealtime()
  if(DiagnosticWindow.active()&&!liveOutgoing&&session!=0L&&now>=diagnosticAt){diagnosticAt=now+1000;retained=windows.joinToString("\n"){it.diagnostic()};RecoveryLog.add("B8 readiness session=$session: $retained")}
  var primary:Panel?=null
  var outgoing:Panel?=null
  var validCount=0
  var captured=false
  for(index in windows.indices){
   val panel=windows[index]
   if(panel.committedPhysical==source)outgoing=panel
   val slot=panel.committedSlot(now)
   if(slot<0)continue
   validCount++
   if(slot==0&&primary==null)primary=panel
   if(panel.committedPhysical==capturedPhysical&&panel.committedFrame?.physicalId==capturedPhysical&&panel.committedFrame===heldPanels[capturedPhysical])captured=true
  }
  val requiredCommitted=windows.size==2&&validCount==2
  val ready=liveIncoming||nativeReadinessOnly||pauseReturnAt>0||!snapshots||(retainedCheck==readyCheck&&primary?.committedFrame===heldPanels[readyPhysical])
  acknowledgement=B8SceneReply.Ready(
   session,revision,now,pauseReturnAt,pauseCompleteAt,pauseCompletePhysical,
   readyCheck,if(ready)readyAt else 0L,readyStartedAt,readyPhysical,
   if(captured)capturedPhysical else "",if(captured)capturedRevision else -1,
   GlassFrames.b8CaptureQuiescent()&&!livePending&&!pending,requiredCommitted,
   primary?.committedPhysical?:"",primary?.committedAt?:0,primary?.committedAnimation()==true,primary?.nativeImageCommitted()==true)
  if(liveOutgoing&&!nativeManaged()){
   val sourceCovered=outgoing!=null&&outgoing.committedFrame?.physicalId==source&&outgoing.committedAt>=session
   org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.appHandoff(session,lastUpdate+B8AngleContinuity.leaseMs(true),sourceCovered)
  }
  if(requiredCommitted)status=committedStatus
 }
 private class PanelWindow(host:StandaloneService,display:Display,private val token:Long,private val outgoing:GlassFrame):Panel {
  override val panelId=display.displayId
  private val ctx=host.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,null)
  private val wm=ctx.getSystemService(WindowManager::class.java)
  private val dm=host.getSystemService(DisplayManager::class.java)
  private val prefs=host.getSharedPreferences("standalone",0)
  private var painter:FrostSurface?=null
  private fun effects():FrostSurface=painter?:FrostSurface(ctx,standardAnimation=true,workspaceScene=workspaceScene).also{painter=it;it.layout(0,0,layoutWidth,layoutHeight)}
  private var attached=false
  private var revealed=false
  private var committedAnimated=false
  override var committedPhysical="";private set
  override var committedAt=0L;private set
  override var committedFrame:GlassFrame?=null;private set
  private var committedWidth=0;private var committedHeight=0;private var committedRotation=-1
  private val submissions=B8FrameSubmission();private var registeredAt=0L
  private var coalescedDraws=0;private var commitTimeouts=0
  private var committedRole=""
  private var committedAngle=Float.NaN
  private var draws=0;private var commits=0;private var excluded=false;private var childExcluded=false
  private var maxDrawMs=0L;private var maxCommitMs=0L;private var maxMovingGapMs=0L;private var wasMoving=false
  private var rejection="not drawn";private var visual=Float.NaN;private var drawnAt=0L
  private var held=outgoing;private var requestedAngle=Float.NaN
  private val bufferCapacity=B8BufferCapacity()
  private var bufferChanges=0
  private var mappingChangedAt=0L
  private var lastDrawPhysical=""
  private var bufferWidth=0;private var bufferHeight=0;private var layoutWidth=0;private var layoutHeight=0;private var queued=false
  private val redraw=Runnable{queued=false;drawBuffer()}
  private val motion=ScreenshotMotionPolicy()
  private val tilt=FloatArray(2)
  private val motionListener:()->Unit={
   if(attached&&animationEnabled){
    val d=dm.getDisplay(panelId);val size=d?.let{B8PanelGeometry.size(it)}?:Point()
    MotionGlass.offset(d?.rotation?:0,tilt,minOf(size.x,size.y).toFloat()/maxOf(1,maxOf(size.x,size.y))>.7f)
    if(motion.update(tilt[0],tilt[1]))schedule()
   }
  }
  private val view=object:SurfaceView(ctx){
   init{setZOrderOnTop(true);holder.setFormat(PixelFormat.OPAQUE);importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS}
   override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);invalidateCommit();resize(w,h);schedule()}
  }
  init{view.holder.addCallback(object:SurfaceHolder.Callback{
   override fun surfaceCreated(h:SurfaceHolder){invalidateCommit();GlassFrames.surface(this@PanelWindow,view.surfaceControl);childExcluded=view.surfaceControl.isValid;runCatching{h.surface.setFrameRate(displayRefreshRate(),Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)};resize(view.width,view.height);schedule()}
   override fun surfaceChanged(h:SurfaceHolder,format:Int,w:Int,height:Int){invalidateCommit();GlassFrames.surface(this@PanelWindow,view.surfaceControl);childExcluded=view.surfaceControl.isValid;schedule()}
   override fun surfaceDestroyed(h:SurfaceHolder){view.removeCallbacks(redraw);queued=false;childExcluded=false;submissions.surfaceDestroyed();invalidateCommit();GlassFrames.surface(this@PanelWindow,null)}
  })}
  private fun schedule(delay:Long=0){
   if(!attached||queued)return
   queued=true
   if(delay==0L)view.postOnAnimation(redraw) else view.postOnAnimationDelayed(redraw,delay)
  }
  override fun invalidate(affectedPhysical:String?){schedule()}
  private var observedPhysical=""
  private var observedWidth=0;private var observedHeight=0;private var observedRotation=-1;private var observedState=-1
  override fun updateState(){
   val d=dm.getDisplay(panelId)
   val size=d?.let{B8PanelGeometry.size(it)}?:Point()
   val physical=PanelIdentity.identity(d);val rotation=d?.rotation?:-1;val state=d?.state?:-1
   // Detect remaps even if dimensions are unchanged or an OFF/ON cycle reuses the surface.
   if(physical!=observedPhysical||size.x!=observedWidth||size.y!=observedHeight||rotation!=observedRotation||state!=observedState){
    mappingChangedAt=SystemClock.elapsedRealtime()
    RecoveryLog.add("B8 PANEL_MAPPING session=$token D$panelId from=$observedPhysical to=$physical size=${size.x}x${size.y} state=$state; awaiting matching frame")
    observedPhysical=physical;observedWidth=size.x;observedHeight=size.y;observedRotation=rotation;observedState=state;invalidateCommit()
    resize(view.width,view.height)
   }
   val now=SystemClock.elapsedRealtime()
   if(revealed){val lp=view.layoutParams as WindowManager.LayoutParams;val alpha=pauseOpacity();if(lp.alpha!=alpha){lp.alpha=alpha;wm.updateViewLayout(view,lp)}}
   expireSubmission(now)
   val angle=LiveAngles.currentAngle();val changed=angle!=requestedAngle;requestedAngle=angle
   val animate=animationStart(physical).forFrame(angle)
   // Controller updates remain the liveness heartbeat. Static pixels need no periodic submission.
   // During a primary readiness check, keep the existing controller's fresh-commit gate intact.
   if(state==Display.STATE_ON&&(B8RenderPolicy.shouldSubmit(animate,changed,
      validCommit(now),submissions.pending(),now-committedAt,panelId==0&&primaryCheck>0)||(previewAnimating(physical)||pauseAnimating())&&!submissions.pending()))schedule()
  }
  private fun invalidateCommit(){committedAt=0;committedFrame=null;submissions.invalidate()}
  private fun expireSubmission(now:Long){if(submissions.expire(now)){commitTimeouts++;invalidateCommit();rejection="buffer commit callback timeout"}}
  private fun resize(w:Int,h:Int){
   if(w<=0||h<=0)return
   if(w!=layoutWidth||h!=layoutHeight){layoutWidth=w;layoutHeight=h;painter?.layout(0,0,w,h)}
   bufferCapacity.include(GlassEffectSettings.bufferDimension(prefs,w,sessionResolution),GlassEffectSettings.bufferDimension(prefs,h,sessionResolution))
   // Warm both extents before promotion. Canvas and SurfaceView apply inverse
   // axis scales, so this capacity does not change logical geometry or aspect.
   // Unknown/transient mappings cannot contribute a new size.
   for(id in 0..1){val panel=dm.getDisplay(id)?:continue;val physical=PanelIdentity.identity(panel)
    if(!PanelIdentityPolicy.known(physical))continue
    val size=B8PanelGeometry.size(panel)
    if(!shapeMatches(physical,size.x,size.y))continue
    bufferCapacity.include(GlassEffectSettings.bufferDimension(prefs,size.x,sessionResolution),GlassEffectSettings.bufferDimension(prefs,size.y,sessionResolution))
   }
   val bw=bufferCapacity.width();val bh=bufferCapacity.height()
   if(bw!=bufferWidth||bh!=bufferHeight){bufferWidth=bw;bufferHeight=bh;bufferChanges++;invalidateCommit();view.holder.setFixedSize(bw,bh)
    RecoveryLog.add("B8 BUFFER_CAPACITY session=$token D$panelId raster=${bw}x$bh changes=$bufferChanges; retained through panel exchanges")}
  }
  private fun drawBuffer(){
   if(session!=token||!attached||!view.holder.surface.isValid||view.width<=0||view.height<=0)return
   val now=SystemClock.elapsedRealtime();expireSubmission(now)
   // Never acquire another canvas while its predecessor is awaiting a callback.
   // Invalidations during a remap retain this gate; the callback drains it even
   // when that old frame can no longer acknowledge the new mapping.
   if(submissions.pending()){coalescedDraws++;return}
   val d=dm.getDisplay(panelId);val identity=PanelIdentity.identity(d)
   if(d?.state!=Display.STATE_ON){invalidateCommit();rejection="display not ON";return}
   val size=B8PanelGeometry.size(d);val w=view.width;val h=view.height
   // A remap may pair the new identity with the old layout. Never relearn panel shape here.
   val coherent=shapeMatches(identity,w,h)&&w==size.x&&h==size.y
   // Do not replace the retained buffer with black while logical displays remap.
   // Unknown identity/old layout also invalidates readiness; retention is not a new commit.
   if(!B8RenderPolicy.canAcquire(coherent,excluded,childExcluded)){
    invalidateCommit();rejection="retaining buffer during panel/layout/exclusion remap";schedule(16);return
   }
   val motionRevision=motion.revision()
   var rendered=false
   var animate=false
   var submittedTicket=0L
   try{val canvas=view.holder.lockHardwareCanvas()
    try{draws++
     val exactBuffer=canvas.width==bufferWidth&&canvas.height==bufferHeight
     // A buffer resize can finish between preflight and lock. Fill that acquired
     // canvas with app content, but never acknowledge its mismatched geometry.
     if(!exactBuffer){invalidateCommit();rejection="resize buffer filled; awaiting exact geometry"}
     run{
      held=heldPanels[identity]?:outgoing
      val live=GlassFrames.frame
      if(pauseReturnAt==0L&&!snapshots&&panelId==0&&!pauseCapture&&liveRevision==revision&&livePhysical==identity&&live!=null&&live.stamp>=liveMinStamp&&live.physicalId==identity&&live.displayId==0&&live.rotation==d.rotation&&live.width==size.x&&live.height==size.y&&now-live.stamp in 0..250){held=live;heldPanels[identity]=live}
      val raw=LiveAngles.currentAngle();val inner=minOf(w,h).toFloat()/maxOf(w,h)>.7f
      animate=animationStart(identity).forFrame(raw)
      // A new panel starts at the current hinge pose, never at an old endpoint.
      // There is no speed or elapsed-time veto on starting the animation.
      if(!revealed||!animate)visual=raw
      visual=FrameSmoothing.start(visual,raw,inner,prefs.getBoolean("window_reveal_v2",true),prefs.getBoolean("startup_easing",true))
      val movingGap=B8RenderPolicy.movingGap(now,drawnAt,wasMoving)
      if(movingGap>maxMovingGapMs&&movingGap>=100)RecoveryLog.add("B8 MOVING_GAP session=$token D$panelId from=$lastDrawPhysical to=$identity gapMs=$movingGap priorReason=$rejection; software draw gap")
      maxMovingGapMs=maxOf(maxMovingGapMs,movingGap);lastDrawPhysical=identity
      visual=FrameSmoothing.step(visual,raw,if(drawnAt==0L)8.33f else (now-drawnAt).toFloat().coerceIn(1f,50f),prefs.getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS));drawnAt=now
      wasMoving=animate&&B8RenderPolicy.needsAnimation(visual,raw)
      canvas.scale(canvas.width.toFloat()/w,canvas.height.toFloat()/h)
      drawScene(canvas,held,identity,w,h,d.rotation,raw){target,image,style->
       if(!animate)drawScreenshotBackdrop(target,image,w,h,image.physicalId!=identity)
       else {
        val pose=pausePose(visual,inner)
        val effect=effects()
        effect.configureStandardSnapshot(image,if(pauseReturnAt>0)pose else raw,pose,inner,d.rotation)
        check(effect.drawComposite(target,image,style)){"Embedded glass draw failed"}
       }
      }
      // The source image is a temporary cross-panel presentation, never a native capture acknowledgement.
      if(exactBuffer){val frame=held;val rotation=d.rotation;val bw=bufferWidth;val bh=bufferHeight;val renderedAngle=visual;val animatedFrame=animate;val ticket=submissions.begin(now);submittedTicket=ticket;registeredAt=now
       SurfaceControl.Transaction().use{tx->tx.addTransactionCommittedListener(ctx.mainExecutor){
        val completed=submissions.complete(ticket)
        if(completed==B8FrameSubmission.Completion.OBSOLETE||session!=token||!attached)return@addTransactionCommittedListener
        if(completed==B8FrameSubmission.Completion.INVALIDATED){schedule();return@addTransactionCommittedListener}
        run{val current=dm.getDisplay(panelId);val shape=current?.let{B8PanelGeometry.size(it)}?:Point()
         if(current?.state==Display.STATE_ON&&PanelIdentity.identity(current)==identity&&current.rotation==rotation&&shape.x==w&&shape.y==h&&view.width==w&&view.height==h&&bufferWidth==bw&&bufferHeight==bh&&excluded&&childExcluded){
          val acceptedAt=SystemClock.elapsedRealtime()
          if(!animationStart(identity).committed(LiveAngles.currentAngle(),animatedFrame)){
           invalidateCommit();rejection="animation input changed before commit; redrawing current pose";schedule()
          }else{
           committedPhysical=identity;committedWidth=w;committedHeight=h;committedRotation=rotation;committedFrame=frame;committedAngle=renderedAngle;committedAnimated=animatedFrame;committedAt=acceptedAt
           maxCommitMs=maxOf(maxCommitMs,committedAt-registeredAt);commits++;rejection=""
           if(mappingChangedAt>0){RecoveryLog.add("B8 PANEL_MAPPING_COMMIT session=$token D$panelId physical=$identity mappingWaitMs=${acceptedAt-mappingChangedAt} bufferChanges=$bufferChanges; software evidence");mappingChangedAt=0}
           if(!revealed){
            val lp=view.layoutParams as WindowManager.LayoutParams;lp.alpha=1f
            try{wm.updateViewLayout(view,lp);revealed=true}catch(e:Exception){blocked=token;clear("panel reveal failed: ${e.javaClass.simpleName}");return@addTransactionCommittedListener}
            RecoveryLog.add("B8 PANEL_START session=$token physical=$identity mode=${animationStart(identity).status()} elapsedMs=${committedAt-started}; software commit")
           }
           val role=if(frame.physicalId==identity)"native-panel" else "source-placeholder"
           if(role!=committedRole){committedRole=role;RecoveryLog.add("B8 PANEL_IMAGE_COMMITTED session=$token physical=$identity role=$role image=${frame.physicalId} stamp=${frame.stamp}; software evidence")}
           if(commits==1)RecoveryLog.add("B8 FIRST_PANEL_COMMIT session=$token physical=$identity elapsed=${committedAt-started}ms inputToFirstFrameMs=${inputDelay(committedAt)} buffer=${bw}x$bh; input receipt to software commit, not sensor/optical latency")
           publish()
           // Consume the newest pose/image, including changes received while
           // this submission was pending. Do not replay queued hinge samples.
           if(!validCommit(acceptedAt)||(animatedFrame&&(!snapshots||B8RenderPolicy.needsAnimation(visual,LiveAngles.currentAngle())||motion.changedSince(motionRevision)))||previewAnimating(identity)||pauseAnimating())schedule()
          }
         }else{committedAt=0;rejection="mapping changed before buffer commit";schedule()}
        }
       };view.applyTransactionToFrame(tx)}
      };rendered=exactBuffer
     }
    }finally{view.holder.unlockCanvasAndPost(canvas);maxDrawMs=maxOf(maxDrawMs,SystemClock.elapsedRealtime()-now)}
   }catch(e:Exception){submissions.complete(submittedTicket);invalidateCommit();rejection="buffer draw failed: ${e.javaClass.simpleName}"}
   if(!rendered)schedule(16)
  }
  override fun probe(){
   val frame=committedFrame?:return
   if(panelId==0&&captureDisplay!=0)return
   if(!CompositionDiagnostic.active(token)||!snapshots||animationEnabled||!probeAllowed||!validCommit(SystemClock.elapsedRealtime())||frame.physicalId!=committedPhysical)return
   val physical=committedPhysical;val epoch=probeEpoch;val rev=revision;val rotation=committedRotation
   CompositionDiagnostic.sample(ctx,token,task,physical,panelId,frame,view,bufferWidth,bufferHeight,if(panelId==1)"DESTINATION_BEFORE_SHIELD" else "PRIMARY_NO_SHIELD"){
    session==token&&probeAllowed&&probeEpoch==epoch&&revision==rev&&attached&&committedFrame===frame&&heldPanels[physical]===frame&&committedRotation==rotation&&validCommit(SystemClock.elapsedRealtime())&&allowed(ctx)
   }
  }
  override fun diagnostic():String{val d=dm.getDisplay(panelId);val size=d?.let{B8PanelGeometry.size(it)}?:Point();return "D$panelId raster=${bufferWidth}x$bufferHeight bufferChanges=$bufferChanges state=${d?.state} physical=${PanelIdentity.identity(d)} view=${view.width}x${view.height} display=${size.x}x${size.y} attached=$attached revealed=$revealed animation=${animationStart(PanelIdentity.identity(d)).status()} excluded=${excluded&&childExcluded} draws=$draws commits=$commits maxDrawMs=$maxDrawMs maxCommitMs=$maxCommitMs maxMovingGapMs=$maxMovingGapMs coalescedDraws=$coalescedDraws commitTimeouts=$commitTimeouts rawAngle=${LiveAngles.currentAngle()} visualAngle=$visual committedAngle=$committedAngle image=${held.physicalId}:${held.width}x${held.height} imageRole=${if(held.physicalId==PanelIdentity.identity(d)) "native-panel" else "source-placeholder"} snapshotRevision=$capturedRevision pending=${submissions.pending()} pendingAgeMs=${submissions.age(SystemClock.elapsedRealtime())} commitAge=${if(committedAt==0L)-1 else SystemClock.elapsedRealtime()-committedAt} reason=$rejection"}
  override fun committedAnimation()=committedAnimated
  override fun nativeImageCommitted():Boolean{val frame=committedFrame?:return false;return B8SnapshotPolicy.matches(committedPhysical,committedWidth,committedHeight,committedRotation,frame.physicalId,frame.width,frame.height,frame.rotation)}
  override fun validCommit(now:Long):Boolean{val d=dm.getDisplay(panelId)?:return false;val size=B8PanelGeometry.size(d);return d.state==Display.STATE_ON&&attached&&excluded&&childExcluded&&view.holder.surface.isValid&&B8RenderPolicy.committedPoseCurrent(committedAnimated,committedAngle,LiveAngles.currentAngle(),committedAt,now)&&committedFrame===(heldPanels[committedPhysical]?:outgoing)&&shapeMatches(committedPhysical,size.x,size.y)&&PanelIdentity.identity(d)==committedPhysical&&committedWidth==size.x&&committedHeight==size.y&&view.width==size.x&&view.height==size.y&&committedRotation==d.rotation}
  private fun displayRefreshRate()=preferredRefreshRate(dm.getDisplay(panelId))
  override fun show(){dm.getDisplay(panelId)?.let{val size=B8PanelGeometry.size(it);resize(size.x,size.y)};val lp=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.OPAQUE)
   lp.alpha=0f;lp.dimAmount=0f;lp.windowAnimations=0;lp.gravity=Gravity.TOP or Gravity.LEFT;lp.setFitInsetsTypes(0);lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;lp.title="Duo B8 coordinated app scene";lp.preferredRefreshRate=displayRefreshRate()
   wm.addView(view,lp);attached=true;MotionGlass.add(motionListener);motionListener();view.post{if(session!=token||!attached)return@post;try{val root=View::class.java.getDeclaredMethod("getViewRootImpl").invoke(view);val sc=root.javaClass.getMethod("getSurfaceControl").invoke(root) as SurfaceControl;check(sc.isValid);GlassFrames.surface(view,sc);excluded=true;schedule()}catch(e:Exception){blocked=token;clear("capture exclusion unavailable")}}
  }
  override fun close(){attached=false;MotionGlass.remove(motionListener);view.removeCallbacks(redraw);queued=false;invalidateCommit();GlassFrames.surface(view,null);GlassFrames.surface(this,null);runCatching{wm.removeViewImmediate(view)};painter?.releaseEmbedded();painter=null}
 }
 // Match Live: highest supported rate at this physical resolution, up to 120Hz.
 // This is a seamless-only vote, not a claim that the panel presents at that rate.
 private fun preferredRefreshRate(display:Display?):Float {
  if(liveOutgoing)return 120f
  val mode=display?.mode?:return 60f
  return (display.supportedModes.filter{it.physicalWidth==mode.physicalWidth&&it.physicalHeight==mode.physicalHeight}
   .maxOfOrNull{it.refreshRate}?:60f).coerceAtMost(120f)
 }
 private class DirectPanel(private val host:StandaloneService,private val token:Long,row:Bundle):Panel {
  private val physical=row.getString("physical")!!
  private val normalDuo=snapshots&&!liveIncoming
  private val mode=if(liveOutgoing)"live-screen-v2" else if(liveIncoming)"v2" else if(normalDuo)"duo" else "live-b8"
  private val incomingLive=liveIncoming&&physical!=source
  private val geometry=B8RasterGeometry(row.getInt("width"),row.getInt("height"),row.getInt("rotation"))
  private val width:Int get()=geometry.width
  private val height:Int get()=geometry.height
  private val rotation:Int get()=geometry.rotation
  private val root=row.getParcelable("root",SurfaceControl::class.java)!!
  private val dm=host.getSystemService(DisplayManager::class.java)
  private val prefs=host.getSharedPreferences("standalone",0)
  private val cover=minOf(width,height).toFloat()/maxOf(width,height)<=.7f
  private val openingGuard=row.getParcelable("openingGuard",SurfaceControl::class.java)
  init { check((openingGuard!=null)==(liveOutgoing&&incomingLive&&!cover)){"Live V2 opening guard mismatch"} }
  private var openingRevealed=false
  val waitingForOpening get()=openingGuard!=null&&!openingRevealed
  private var presentSamples=if(liveOutgoing && FlashCapture.pacingLeg(token)){
   // Hinge receipt is elapsedRealtime milliseconds. Fence timestamps use CLOCK_MONOTONIC.
   val receiptNs=if(inputReceivedAt>0) System.nanoTime()-(SystemClock.elapsedRealtimeNanos()-inputReceivedAt*1_000_000L) else 0L
   PanelPresentSamples(receiptNs)
  }else null
  private val producer=B8BufferLayer(host,root,GlassEffectSettings.bufferDimension(prefs,width,sessionResolution),GlassEffectSettings.bufferDimension(prefs,height,sessionResolution),width,height,opaque=!incomingLive,
   maxBuffers=if(liveOutgoing||normalDuo&&cover)4 else 3,detailedTimings=!liveOutgoing&&DiagnosticWindow.active(),
   presentSamples=presentSamples,layerName="DuoB8MovingAppPixels-$physical").also {
    it.openingGuard=openingGuard
    // Vote before the first buffer, including prewarm without a display mode.
    if(liveOutgoing)it.preferredFrameRate=120f
   }
  private fun currentFrame():GlassFrame? {
   // Before the inner is ready the source object is a readiness marker.
   // The guarded opening paints black; the returning cover can retain departure pixels.
   if(incomingLive)return incomingStream?.incomingTexture(physical,width,height,rotation,SystemClock.elapsedRealtime(),pauseReturnAt>0)?:original
   if(liveOutgoing&&physical==source){
    incomingStream?.outgoingFrame?.takeIf{ownGeometry(it)&&it.stamp>=(original?.stamp?:Long.MAX_VALUE)}?.let{return it}
   }
   return heldPanels[physical]?:original
  }
  private var provisionalCommitted=false
  private fun awaitingNativeImage(frame:GlassFrame)=openingGuard==null&&incomingLive&&liveOutgoing&&frame===original&&
   (incomingStream?.nativeWindowReady(physical,width,height,rotation)!=true||pauseReturnAt>0&&provisionalCommitted)
  private fun ownGeometry(frame:GlassFrame)=B8SnapshotPolicy.matches(physical,width,height,rotation,frame.physicalId,frame.width,frame.height,frame.rotation)
  private fun liveFrameCurrent(frame:GlassFrame,now:Long)=ownGeometry(frame)&&(pauseReturnAt>0||LiveIncomingStreamPolicy.fresh(frame.stamp,now))
  private fun frameCurrent(frame:GlassFrame,now:Long):Boolean {
   if(incomingLive)return frame===original&&currentFrame()===original||liveFrameCurrent(frame,now)&&
    (!liveOutgoing||incomingStream?.incomingTexture(physical,width,height,rotation,now,pauseReturnAt>0)!=null)
   // A newer source sample may arrive while the preceding native buffer is in flight.
   if(liveOutgoing&&physical==source)return ownGeometry(frame)&&original?.let{frame.stamp>=it.stamp}==true
   return frame===currentFrame()
  }
  private var painter:FrostSurface?=null
  private fun effects():FrostSurface {
   painter?.let{return it}
   val prepared=B8GlassPrograms.take()
   val start=SystemClock.elapsedRealtime()
   val effect=FrostSurface(host,standardAnimation=true,homeScene=homeScene,workspaceScene=workspaceScene,preparedProgram=prepared)
   effect.layout(0,0,width,height);painter=effect
   RecoveryLog.add("B8 GLASS_SETUP session=$token physical=$physical prewarmed=${prepared!=null} painterMs=${SystemClock.elapsedRealtime()-start}")
   return effect
  }
  private var closed=false;private var queued=false;private val pipeline=B8FramePipeline();private val frameRate=DuoFrameRate();private val pauseAnimation=B8PauseAnimation()
  private var submittedVsyncNanos=0L
  private var geometryEpoch=0L;private var drawnAt=0L;private var submittedFrames=0;private var maxLatchMs=0L
  private var visual=Float.NaN;private var angle=Float.NaN;private var animated=false
  private var committedAngle=Float.NaN
  private var frames=0;private var gap=0L;private var delay=0L;private var starvedAt=0L
  private var nextStarvationLogAt=0L;private var loggedStarvation=false
  private var starvationEpisodes=0;private var totalStarvedMs=0L;private var maxStarvedMs=0L
  private var nativeFrames=0;private var firstNativeAt=0L;private var maxAngleLag=0f
  private var modeHzMin=Float.POSITIVE_INFINITY;private var modeHzMax=0f
  private var appHzMin=Float.POSITIVE_INFINITY;private var appHzMax=0f
  private fun observeRefresh(display:Display?){
   val modeHz=display?.mode?.refreshRate?:return
   val appHz=display.refreshRate
   if(modeHz.isFinite()&&modeHz>0){modeHzMin=minOf(modeHzMin,modeHz);modeHzMax=maxOf(modeHzMax,modeHz)}
   if(appHz.isFinite()&&appHz>0){appHzMin=minOf(appHzMin,appHz);appHzMax=maxOf(appHzMax,appHz)}
  }
  private fun refreshRange(low:Float,high:Float)=if(low.isFinite())"$low..$high" else "unmeasured"
  private var error="awaiting first presented frame"
  override val panelId:Int get()=(0..1).firstOrNull{PanelIdentity.identity(dm.getDisplay(it))==physical}?:-1
  override var committedAt=0L;private set
  override var committedPhysical="";private set
  override var committedFrame:GlassFrame?=null;private set
  private var refreshMode=-1
  private var refreshDisplay=-1
  private val choreographer=Choreographer.getInstance()
  private val draw=Choreographer.FrameCallback{frameTimeNanos->queued=false;render(frameTimeNanos)}
  private val motion=ScreenshotMotionPolicy()
  private val tilt=FloatArray(2)
  private val motionListener:()->Unit={
   if(!closed&&animationEnabled){
    MotionGlass.offset(rotation,tilt,minOf(width,height).toFloat()/maxOf(width,height)>.7f)
    if(motion.update(tilt[0],tilt[1]))schedule()
   }
  }
  override fun show(){
   producer.onBufferAvailable={if(!closed&&session==token){pipeline.bufferAvailable();schedule()}}
   if(incomingLive)incomingStream?.bindDestination(physical,geometry)
   openingGuard?.let{GlassFrames.surface(it,it)}
   bars?.registerPanel(physical,width,height,rotation,maxOf(producer.width,producer.height));GlassFrames.surface(this,root);if(animationEnabled)effects();MotionGlass.add(motionListener);motionListener();schedule()
  }
  private fun schedule(){
   if(closed||queued||!pipeline.canBegin())return
   // A committed black hold is static. The native-window callback wakes this
   // renderer when captures can begin; a pause still needs its unwind ack.
   if(waitingForOpening&&committedAt>0&&committedFrame===original&&pauseReturnAt==0L&&
      incomingStream?.nativeWindowReady(physical,width,height,rotation)!=true)return
   queued=true;choreographer.postFrameCallback(draw)
  }
  fun primeFirstFrame(){
   if(closed||token!=session||submittedFrames!=0||!pipeline.canBegin())return
   if(queued){choreographer.removeFrameCallback(draw);queued=false}
   render(0L) // No display vsync has been consumed. Following draws use their actual vsync timestamp.
   if(submittedFrames==0)schedule()
  }
  override fun invalidate(affectedPhysical:String?){if(affectedPhysical==null||affectedPhysical==physical)schedule()}
  override fun updateState(){
   if(closed||nativeReadinessOnly&&pauseReturnAt==0L)return
   if(pipeline.pending()&&dm.getDisplay(panelId)?.state==Display.STATE_ON&&pipeline.oldestAge(SystemClock.elapsedRealtime())>750){blocked=token;clear("independent scene presentation timeout");return}
   val raw=LiveAngles.currentAngle();val now=SystemClock.elapsedRealtime()
   if(raw!=angle||!validCommit(now)||primaryCheck>0&&now-committedAt>=150&&panelId==0||previewAnimating(physical)||pauseAnimating())schedule()
  }
  private fun geometryMatches()=matchingSlot()>=0

  // A logical slot can flip during a leg. Validate it where it is consumed and
  // carry that observation into the acknowledgement, without a second lookup.
  private fun matchingSlot():Int{
   if(!PanelIdentityPolicy.known(physical)||width<=0||height<=0||rotation !in 0..3||!permitsRotation(rotation))return -1
   val measured=Point()
   for(slot in 0..1){
    val d=dm.getDisplay(slot)?:continue
    if(d.state!=Display.STATE_ON||d.rotation!=rotation)continue
    d.getRealSize(measured)
    if(measured.x==width&&measured.y==height&&PanelIdentity.identity(d,measured)==physical)return slot
   }
   return -1
  }
  fun stopPacing(){producer.stopPacing();presentSamples=null}
  val isCover get()=cover
  val isOutgoing get()=physical==source
  private var maxRemapGap=0L
  private var maxRemapStart=0L
  private var maxRemapReason=""
  private var frameWaitReason=""
  private var remapWait=false
  fun compact():String {
   val remap=if(maxRemapGap>0)"${maxRemapGap} ms from ${offset(maxRemapStart)} ($maxRemapReason)" else "unmeasured"
   val waiting=if(frameWaitAt>0 && remapWait)" (waiting at end)" else ""
   return "${if(cover) "Cover" else "Inner"} ${if(isOutgoing) "outgoing" else "incoming"} · ${frameRate.compact()} · remap commit gap $remap$waiting · first native texture ${offset(firstNativeAt)} · $starvationEpisodes buffer waits" +
    (presentSamples?.let{"\n  $physical reported mode Hz ${refreshRange(modeHzMin,modeHzMax)} · ${it.report()}"} ?: "")
  }
  private var frameWaitAt=0L
  private fun geometryWait(reason:String){
   if(!nativeManaged()&&frames>0&&frameWaitAt==0L){
    frameWaitAt=SystemClock.elapsedRealtime()
    frameWaitReason=reason
    remapWait=directStage=="AFTER_PRIMARY"
    if(!liveOutgoing)captureEvent(token){"FLASH_FRAME_WAIT physical=$physical stage=$directStage lastCommitAt=$committedAt angle=${LiveAngles.currentAngle()} reason=$reason"}
   }
   if(frameWaitAt>0 && directStage=="AFTER_PRIMARY")remapWait=true
   if(!liveOutgoing && error!=reason)RecoveryLog.add("B8 RASTER_WAIT session=$token physical=$physical root=${width}x${height} r=$rotation reason=$reason")
   error=reason
  }
  private fun render(frameTimeNanos:Long){
   if(closed||session!=token||!pipeline.canBegin()||nativeReadinessOnly&&pauseReturnAt==0L||!LiveAngles.fresh())return
   if(!directMapped){geometryWait("waiting for committed physical mapping");return}
   val slot=panelId
   val display=dm.getDisplay(slot)
   if(!permitsRotation(display?.rotation?:-1)){geometryWait("waiting for starting orientation");return}
   val size=display?.let{B8PanelGeometry.size(it)}?:Point()
   val panelIdentity=PanelIdentity.identity(display,size)
   val panelOn=display?.state==Display.STATE_ON
   if(geometry.observe(directMapped&&panelOn&&panelIdentity==physical,
       size.x,size.y,display?.rotation?:-1,SystemClock.elapsedRealtime())){
    // Reuse the same root/layer. The old buffer remains installed until the new
    // geometry's pixels and scale arrive in one transaction; no empty-layer gap.
    producer.resize(GlassEffectSettings.bufferDimension(prefs,width,sessionResolution),GlassEffectSettings.bufferDimension(prefs,height,sessionResolution),width,height)
    geometryEpoch++;committedAt=0;committedFrame=null;visual=Float.NaN;submittedVsyncNanos=0L
    painter?.layout(0,0,width,height)
    bars?.registerPanel(physical,width,height,rotation,maxOf(producer.width,producer.height))
    RecoveryLog.add("B8 RASTER_RECONFIGURED session=$token physical=$physical size=${width}x${height} r=$rotation; old pixels retained until new frame")
   }
   if(!panelOn || !B8SnapshotPolicy.matches(physical,width,height,rotation,panelIdentity,size.x,size.y,display!!.rotation)){
    geometryWait("waiting for matching powered panel geometry");return
   }
   if(display!=null&&(display.mode.modeId!=refreshMode||display.displayId!=refreshDisplay)){
    producer.preferredFrameRate=preferredRefreshRate(display)
    refreshMode=display.mode.modeId;refreshDisplay=display.displayId
   }
   if(presentSamples!=null||DiagnosticWindow.active())observeRefresh(display)
   val now=SystemClock.elapsedRealtime();val raw=LiveAngles.currentAngle()
   if(!raw.isFinite())return
   if(liveOutgoing && slot==0 && pauseReturnAt==0L && !nativeReadinessOnly && raw>2f && raw<sessionOpenAngle)
    incomingStream?.renderOpportunity(physical,width,height,rotation)
   val frame=currentFrame()?:return
   if(!permitsRotation(frame.rotation))return
   // Only the deliberate projection from the other physical screen may have a different shape.
   if(frame.physicalId==physical&&!B8SnapshotPolicy.matches(physical,width,height,rotation,
      frame.physicalId,frame.width,frame.height,frame.rotation)){
    geometryWait("same-panel image has different geometry");return
   }
   // original identifies the pending leg; its cover pixels must never be
   // sampled on the opening inner panel, including while reversing or pausing.
   val openingBlack=openingGuard!=null && !openingRevealed && frame===original
   if(openingBlack && committedAt>0 && committedFrame===original && !pipeline.pending() && !pauseAnimating())return
   val animate=!openingBlack && (animationStart(physical).forFrame(raw) || (liveOutgoing && pauseReturnAt>0 && animationEnabled))
   val previousVisual=visual
   if(!visual.isFinite()||!animate)visual=raw
   val inner=minOf(width,height).toFloat()/maxOf(width,height)>.7f
   visual=FrameSmoothing.start(visual,raw,inner,prefs.getBoolean("window_reveal_v2",true),prefs.getBoolean("startup_easing",true))
   visual=FrameSmoothing.handoffStep(visual,raw,FrameSmoothing.frameIntervalMs(submittedVsyncNanos,frameTimeNanos,producer.preferredFrameRate),prefs.getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS),sessionOpenAngle)
   gap=maxOf(gap,B8RenderPolicy.movingGap(now,drawnAt,animated&&B8RenderPolicy.needsAnimation(visual,raw)))
   val barRevision=bars?.revision()?:0
   val renderedAngle=visual;val pauseToken=pauseReturnAt
   val fromFlatInner=earlyClosingSource&&inner&&isOutgoing
   val restAngle=if(fromFlatInner)departureRestAngle else sessionOpenAngle
   val returnFrame=if(pauseToken>0)pauseAnimation.frame(pauseToken,now,if(committedAngle.isFinite())committedAngle else renderedAngle,inner,restAngle) else null
   val pose=returnFrame?.pose?:renderedAngle
   val epoch=geometryEpoch;val serial=pipeline.begin(now);val motionRevision=motion.revision()
   fun needsNextFrame()=barRevision!=(bars?.revision()?:0)||frame!==currentFrame()||
    animate&&(B8RenderPolicy.needsAnimation(pose,LiveAngles.currentAngle())||motion.changedSince(motionRevision))||previewAnimating(physical)||pauseAnimating()
   val coverWithSource=awaitingNativeImage(frame)
   val revealOpening=openingGuard!=null && !openingRevealed && !openingBlack && animate &&
    frame!==original && liveFrameCurrent(frame,now) && incomingStream?.nativeWindowReady(physical,width,height,rotation)==true
   val drawRevision=revision
   val drawCheck=primaryCheck
   val layoutEpoch=incomingStream?.layoutEpoch ?: -1L
   val accepted=producer.draw({canvas->
    canvas.scale(producer.width.toFloat()/width,producer.height.toFloat()/height)
    if(incomingLive){
     if(openingBlack)canvas.drawColor(android.graphics.Color.BLACK)
     else if(coverWithSource){
      // A provisional departure image spans the readiness gap. Its identity
      // stays the source's: it cannot acknowledge native destination content.
      val effect=if(animate)effects() else null
      if(effect==null)drawScreenshotBackdrop(canvas,frame,width,height,true)
      else{
       effect.configureStandardSnapshot(frame,if(pauseToken>0)pose else raw,pose,inner,rotation)
       check(effect.drawTransferPreview(canvas,frame)){"Retained handoff frame unavailable"}
      }
     }
     else if(animate)check(incomingStream?.paintIncoming(physical,width,height,rotation,now,pauseReturnAt>0){texture->
      effects().drawLiveOverlay(canvas,texture,if(pauseReturnAt>0)pose else raw,pose,inner,rotation)
     }==true){"Live incoming glass draw failed"}
    }else{
    drawScene(canvas,frame,physical,width,height,rotation,raw){target,image,style->
     if(!animate)drawScreenshotBackdrop(target,image,width,height,image.physicalId!=physical)
     else{
      val effect=effects()
      effect.configureStandardSnapshot(image,if(pauseReturnAt>0)pose else raw,pose,inner,rotation,fromFlatInner,restAngle)
      val incomingCover=snapshots&&!inner&&!homeScene&&!workspaceScene&&physical==capturedPhysical&&
        revision==capturedRevision&&B8SnapshotPolicy.matches(physical,width,height,rotation,image.physicalId,image.width,image.height,image.rotation)
      check(effect.drawComposite(target,image,style,fillCoverHinge=incomingCover)){"Embedded glass draw failed"}
     }
    }
    }
   },{
    if(!closed&&session==token){
     frameRate.completed(SystemClock.elapsedRealtime())
     val newest=pipeline.complete(serial)
     // Completion can arrive after a later latch or completion. Never attach
     // the newer draw's angle to this frame, or regress its readiness evidence.
     if(!newest||!directMapped||epoch!=geometryEpoch||!geometryMatches()||!frameCurrent(frame,SystemClock.elapsedRealtime())){schedule();return@draw}
     val at=SystemClock.elapsedRealtime();delay=maxOf(delay,at-now)
     if(frameWaitAt!=0L){
      if(remapWait && committedAt>0 && at-committedAt>maxRemapGap){
       maxRemapStart=committedAt
       maxRemapGap=at-committedAt
       maxRemapReason=frameWaitReason
      }
      if(!liveOutgoing)captureEvent(token){"FLASH_FRAME_RESUMED physical=$physical stage=$directStage waitMs=${at-frameWaitAt} commitGapMs=${if(committedAt>0)at-committedAt else -1}; buffer callback only"}
      frameWaitAt=0L
     }
     // The first submitted image has already been presented. Preserve the startup
     // decision from submission; never replace an already-visible animation mid-leg.
     animationStart(physical).committed(raw,animate)
     bars?.committed(physical,barRevision,at)
     provisionalCommitted=coverWithSource
     committedAt=at;committedPhysical=physical;committedFrame=frame;committedAngle=renderedAngle;animated=animate;frames++;error=""
     maxAngleLag=maxOf(maxAngleLag,kotlin.math.abs(raw-committedAngle))
     if(nativeImageCommitted()){
      nativeFrames++
      if(firstNativeAt==0L){firstNativeAt=at;RecoveryLog.add("B8 NATIVE_FIRST_PRESENT session=$token physical=$physical elapsedMs=${at-started} rawAngle=$raw committedAngle=$committedAngle; matching native texture submission/commit, not optical proof")}
     }
     if(frames==1){
      RecoveryLog.add("B8 DIRECT_FIRST_PRESENT session=$token physical=$physical elapsedMs=${at-started} inputToFirstFrameMs=${inputDelay(at)} captureToFirstFrameMs=${if(sourceReadyAt>0)at-sourceReadyAt else -1}; input receipt to buffer completion, not sensor/optical latency; buffer + root visibility in one transaction")
     }
     if(returnFrame!=null&&pauseAnimation.presented(returnFrame,at)&&pauseToken==pauseReturnAt&&panelId==0){
      if(pauseCompleteAt==0L)RecoveryLog.add("B8 PAUSE_UNWIND_COMMITTED session=$token physical=$physical request=$pauseToken; completed-frame paced unwind, not optical proof")
      pauseCompleteAt=at;pauseCompletePhysical=physical
     }
     publish()
     if(needsNextFrame())schedule()
    }
   },{why->if(!closed&&session==token){error=why;blocked=token;clear(why)}}, {if(directMapped)bars?.nativeCrop(physical,width,height,rotation) else null},{
    val openingCurrent=(!openingBlack||!openingRevealed) && (!revealOpening||
     (panelId==0 && readyPhysical==physical && readyAt>0 &&
      B8SnapshotPolicy.sameOpeningEvidence(drawCheck,primaryCheck,readyCheck,drawRevision,revision,layoutEpoch,incomingStream?.layoutEpoch ?: -1L) &&
      incomingStream?.nativeWindowReady(physical,width,height,rotation)==true))
    val current=openingCurrent&&!closed&&session==token&&coverWithSource==awaitingNativeImage(frame)&&directMapped&&pipeline.contains(serial)&&epoch==geometryEpoch&&geometryMatches()&&frameCurrent(frame,SystemClock.elapsedRealtime())&&allowed(host)
    if(!current&&!closed&&session==token){pipeline.discard(serial);geometryWait("scene eligibility, geometry or image changed before submission");schedule()}
    current
   },{
    if(!closed&&session==token){
     pipeline.latched(serial);maxLatchMs=maxOf(maxLatchMs,SystemClock.elapsedRealtime()-now)
     if(needsNextFrame())schedule()
    }
   },{
    if(!closed&&session==token){
     pipeline.submitted(serial)
     if(revealOpening)openingRevealed=true
     if(needsNextFrame())schedule() // Vsync and the two-frame bound still pace work.
    }
   },revealOpening)
   if(accepted){
    submittedVsyncNanos=frameTimeNanos
    drawnAt=now;angle=raw;submittedFrames++;frameRate.submitted(now)
    if(starvedAt>0){
     val waited=now-starvedAt;totalStarvedMs+=waited;maxStarvedMs=maxOf(maxStarvedMs,waited)
     if(!liveOutgoing && (loggedStarvation||waited>=50))RecoveryLog.add("B8 BUFFER_RECOVERED session=$token physical=$physical waitMs=$waited episodes=$starvationEpisodes totalWaitMs=$totalStarvedMs maxWaitMs=$maxStarvedMs; ${producer.report()}")
     starvedAt=0;loggedStarvation=false
    }
    animationStart(physical).committed(raw,animate)
   }else if(!closed){
    visual=previousVisual // A missed slot consumes no animation time or submitted-frame timestamp.
    if(starvedAt==0L){
     starvedAt=now;starvationEpisodes++;loggedStarvation=now>=nextStarvationLogAt
     if(!liveOutgoing && loggedStarvation){nextStarvationLogAt=now+500;RecoveryLog.add("B8 BUFFER_STARVED session=$token physical=$physical episodes=$starvationEpisodes; last committed pixels retained; ${producer.report()}")}
    }
    pipeline.discard(serial);pipeline.awaitBuffer();error="waiting for released GPU buffer"
   }
  }
  override fun validCommit(now:Long)=committedSlot(now)>=0
  override fun committedSlot(now:Long):Int {
   val committed=committedFrame?:return -1
   if(closed||!directMapped||committedAt<=0||!frameCurrent(committed,now)||
      !B8RenderPolicy.committedPoseCurrent(animated,committedAngle,LiveAngles.currentAngle(),committedAt,now))return -1
   return matchingSlot()
  }
  override fun committedAnimation()=animated
  override fun nativeImageCommitted():Boolean {val f=committedFrame?:return false;return B8SnapshotPolicy.matches(physical,width,height,rotation,f.physicalId,f.width,f.height,f.rotation)&&(!incomingLive||liveFrameCurrent(f,SystemClock.elapsedRealtime()))}
  override fun probe(){
   if(!FoldImageDiagnostic.active(token))return
   val observed=if(incomingLive)committedFrame?.takeIf(::ownGeometry) else committedFrame?:heldPanels[physical]?:original
   FoldImageDiagnostic.observe(token,physical,width,height,directStage.ifEmpty{if(primaryCheck>0)"NATIVE_READINESS" else "MOVING_OR_ENDPOINT"},observed,
     if(liveOutgoing) "sourcePanel=$source nativeImage=${nativeImageCommitted()} committedAt=$committedAt" else "revision=$revision check=$primaryCheck sourcePanel=$source committedAt=$committedAt committedAngle=$committedAngle nativeImage=${nativeImageCommitted()} validCommit=${validCommit(SystemClock.elapsedRealtime())} pending=${pipeline.pending()}; ${bars?.evidence(physical)}; ${foldPreviews[physical]?.report()?:"Frosted preview inactive"}",if(isOutgoing)"outgoing" else "incoming")
  }
  override fun diagnostic()="physical=$physical logical=D$panelId backend=independent-moving-buffer panel=${if(minOf(width,height).toFloat()/maxOf(width,height)>.7f) "Inner" else "Cover"} session=$token ${frameRate.report()}; framesPresented=$frames nativeTextureFrames=$nativeFrames firstNativeElapsedMs=${if(firstNativeAt>0)firstNativeAt-started else -1} maxSubmittedAngleLag=$maxAngleLag raster=${producer.width}x${producer.height} animation=${animationStart(physical).status()} maxPresentMs=$delay maxLatchMs=$maxLatchMs submittedFrames=$submittedFrames maxMovingGapMs=$gap pending=${pipeline.pending()} rawAngle=${LiveAngles.currentAngle()} committedAngle=$committedAngle nativeImage=${nativeImageCommitted()} openingGuard=${if(openingGuard==null)"none" else if(openingRevealed)"released" else "black"} error=$error; ${producer.report()}; ${pipeline.report()}; bufferWaitEpisodes=$starvationEpisodes totalBufferWaitMs=$totalStarvedMs maxBufferWaitMs=$maxStarvedMs; software presentation evidence"+(foldPreviews[physical]?.let{"; "+it.report()}?:"")
  override fun performance()="PACING panel=${if(cover) "Cover" else "Inner"} mode=$mode physical=$physical ${frameRate.report()}; sampledModeHz=${refreshRange(modeHzMin,modeHzMax)} appReportedHz=${refreshRange(appHzMin,appHzMax)} refreshVoteHz=${producer.preferredFrameRate}; ${producer.capacityReport()} waitMs=$totalStarvedMs maxWaitMs=$maxStarvedMs; ${producer.timingReport()}"
  override fun releasePerformance()="BUFFER_RELEASE panel=${if(cover) "Cover" else "Inner"} mode=$mode physical=$physical ${producer.releaseTimingReport()}; ${producer.gpuTimingReport()}; releaseToDraw includes vsync/eligibility; software evidence"
  override fun close(){if(closed)return;closed=true;MotionGlass.remove(motionListener);choreographer.removeFrameCallback(draw);queued=false;geometryEpoch++;GlassFrames.surface(this,null);openingGuard?.let{GlassFrames.surface(it,null)};producer.close();painter?.releaseEmbedded();painter=null}
 }

}
