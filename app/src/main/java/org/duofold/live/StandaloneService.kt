package org.duofold.live

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.*
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.*
import android.view.*
import android.view.accessibility.AccessibilityEvent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import android.view.accessibility.AccessibilityWindowInfo
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.*
import androidx.savedstate.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Persistent display overlays and lifecycle recovery for Duo fold rendering. */
class StandaloneService : AccessibilityService(), DisplayManager.DisplayListener, StandaloneFoldHost {
    companion object {
        private val binding = MutableStateFlow(false)
        internal val connected = binding.asStateFlow()
        var instance: StandaloneService? = null
            private set(value) {
                field = value
                binding.value = value != null
            }
    }
    private val runtimeBinding=FoldBackgroundService.Binding()
    fun syncFoldRuntime(){runtimeBinding.sync(this,RuntimeControls.wanted(this))}
    private val handler=Handler(Looper.getMainLooper())
    private var displayObserver:HandlerThread?=null
    private val displayEventAt=java.util.concurrent.atomic.AtomicLong(0L)
    private val startupDelivery = Handler.createAsync(Looper.getMainLooper())
    private val pendingDisplayLeg = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile private var adoptedDisplayLeg = 0L
    @Volatile private var redrawnOutgoingLeg = 0L
    private val displayUpdate=Runnable {
        val observed=displayEventAt.getAndSet(0L)
        if(instance===this && ::displays.isInitialized){
            val started=SystemClock.elapsedRealtime()
            val before=primaryKey
            HandoffStartupTrace.event("MAIN_DISPLAY_UPDATE","callback=$observed; queue=${started-observed}ms; hostAlpha=${view?.alpha}")
            updateDisplay();resumeIfUsable()
            if(before!=primaryKey)RecoveryLog.add("Overlay remap callback=$observed; main queue=${started-observed} ms; update=${SystemClock.elapsedRealtime()-started} ms; $before -> $primaryKey")
            refreshSecondary()
        }
    }
    private val pendingHandoffMapping = java.util.concurrent.atomic.AtomicReference<Bundle?>()

    private fun currentMappingLeg(): Long =
        if (LiveV2Outgoing.followsNative && LiveV2Outgoing.moving) LiveV2Outgoing.legStart else LiveAngles.previewMappingLeg()

    // The role exchange often occurs seconds after the first hinge sample. A
    // display event can move the prepared buffers even before either panel is ON.
    private fun readHandoffMapping(leg: Long) {
        val sample = runCatching { LiveAngles.panelSample(leg, true) }.getOrNull() ?: return
        if (!PanelIdentity.currentMappingSample(sample, leg, SystemClock.elapsedRealtime())) return
        if (pendingHandoffMapping.getAndSet(sample) != null) return
        startupDelivery.postAtFrontOfQueue {
            val latest = pendingHandoffMapping.getAndSet(null) ?: return@postAtFrontOfQueue
            if (instance !== this || !motionUsable() ||
                !PanelIdentity.currentMappingSample(latest, currentMappingLeg(), SystemClock.elapsedRealtime())) return@postAtFrontOfQueue
            PanelIdentity.accept(latest)
            applyLiveV2PanelMapping(latest, "display callback during handoff")
        }
    }

    private fun queueDisplayUpdate(changedId:Int?=null){
        if (changedId != null && changedId in 0..1) {
            FoldReportHistory.shared.display(settings().getString(FoldingModeSettings.KEY,FoldingModeSettings.SCREENSHOT),
                changedId,displays.getDisplay(changedId))
        }
        displays.getDisplay(0)?.let{HandoffStartupTrace.observe(it)}
        if(displayEventAt.compareAndSet(0L,SystemClock.elapsedRealtime()))handler.post(displayUpdate)
        val leg = currentMappingLeg()
        if (leg > 0L) readHandoffMapping(leg) else readEarlyPanels()
    }

    // On the display callback thread, obtain the same two shell display rows
    // without waiting for a screenshot, mipmaps or the next hinge reply.
    private fun readEarlyPanels() {
        val leg = LiveV2Outgoing.captureAt
        val now = SystemClock.elapsedRealtime()
        if (!LiveV2Outgoing.earlyHandoff || leg == 0L || now < leg || now - leg >= LiveV2SourcePolicy.STARTUP_LAYER_MS) return
        val destinationPending = leg != adoptedDisplayLeg && displays.getDisplay(0)?.state == Display.STATE_ON
        val prepared = LiveV2Outgoing.exchangeReadyAt == leg && leg != redrawnOutgoingLeg
        val secondary = if (leg != redrawnOutgoingLeg && LiveV2Outgoing.animatedSourceReadyAt == leg) displays.getDisplay(1) else null
        if ((!prepared && !destinationPending && secondary?.state != Display.STATE_ON) || !pendingDisplayLeg.compareAndSet(0, leg)) return
        val sample = runCatching { LiveAngles.startupPanels(leg) }.getOrNull()
        val observed = SystemClock.elapsedRealtime()
        val origin = LiveV2Outgoing.originSlot
        if (sample == null || !PanelIdentity.currentStartupSample(sample, leg, observed) ||
            !(prepared || destinationPending && PanelIdentity.startupDestination(sample, leg, origin, observed) ||
                PanelIdentity.startupOutgoing(sample, leg, origin, observed, secondary))) {
            pendingDisplayLeg.compareAndSet(leg, 0)
            return
        }
        startupDelivery.postAtFrontOfQueue {
            pendingDisplayLeg.compareAndSet(leg, 0)
            val delivered = SystemClock.elapsedRealtime()
            if (LiveV2Outgoing.captureAt != leg || LiveV2Outgoing.legStart != leg || !LiveV2Outgoing.moving ||
                !PanelIdentity.currentStartupSample(sample, leg, delivered) || !acceptsLiveV2Capture(LiveV2Outgoing.session)) return@postAtFrontOfQueue
            if (prepared) {
                PanelIdentity.accept(sample)
                refreshDepartingHost()
            }
            redrawOutgoingIfReady(sample)
            if (adoptedDisplayLeg != leg && PanelIdentity.startupDestination(sample, leg, LiveV2Outgoing.originSlot, delivered) &&
                acceptStartupMapping(sample, "display callback confirmed destination")) {
                adoptedDisplayLeg = leg
            }
        }
    }
    private fun redrawOutgoingIfReady(panels: Bundle) {
        val leg = LiveV2Outgoing.captureAt
        val window = outgoingWindow ?: return
        if (redrawnOutgoingLeg == leg || leg != LiveV2Outgoing.legStart || !LiveV2Outgoing.earlyHandoff ||
            !LiveV2Outgoing.moving || LiveV2Outgoing.animatedSourceReadyAt != leg ||
            !PanelIdentity.startupOutgoing(panels, leg, window.originSlot, SystemClock.elapsedRealtime(), displays.getDisplay(1)) ||
            !acceptsLiveV2Capture(window.session)) return
        PanelIdentity.accept(panels)
        if (window.redrawMapped()) {
            redrawnOutgoingLeg = leg
            FoldDiagnostics.event("RENDERER", "V2 OUTGOING_REDRAW_REQUEST leg=$leg physical=${LiveV2Outgoing.physical} mappedAt=${panels.getLong("stamp")}")
        }
    }
    private var deferredPrimaryUpdate=false
    private var lastLivePanelStamp=-1L
    fun onLiveV2StartupMapping(panels:Bundle) = acceptStartupMapping(panels,"startup observer confirmed primary")
    private fun acceptStartupMapping(panels:Bundle, reason:String):Boolean {
        val id=PanelIdentity.readyNativePrimary(panels,SystemClock.elapsedRealtime())
        if(instance!==this || !motionUsable() || id.isEmpty())return false
        PanelIdentity.accept(panels)
        applyLiveV2PanelMapping(panels,reason)
        return !deferredPrimaryUpdate && primaryKey.startsWith("$id:")
    }
    fun onLiveV2PanelMapping(panels:Bundle?)=applyLiveV2PanelMapping(panels,"hinge reader confirmed primary")
    internal fun onCapturePanelMapping(panels:Bundle?)=applyLiveV2PanelMapping(panels,"capture confirmed primary")
    private fun applyLiveV2PanelMapping(panels:Bundle?,reason:String){
        val stamp=panels?.getLong("stamp") ?: return
        refreshDepartingHost()
        redrawOutgoingIfReady(panels)
        if(stamp<=lastLivePanelStamp || view==null)return
        lastLivePanelStamp=stamp
        if(!LiveV2Outgoing.primaryHostAllowed(displays.getDisplay(0)))view?.alpha=0f
        val id=PanelIdentity.readyNativePrimary(panels,SystemClock.elapsedRealtime())
        if(id.isEmpty())return
        if(!deferredPrimaryUpdate && primaryKey.startsWith("$id:")){
            if(active && view?.alpha==0f && LiveV2Outgoing.earlyHandoff &&
                LiveV2Outgoing.primaryHostAllowed(displays.getDisplay(0)))onFrame(active,strength)
            return
        }
        val display=displays.getDisplay(0) ?: return
        if(displayIdentity(display)!=id || !motionUsable())return
        updateDisplay(reason)
        outgoingWindow?.refresh()
    }
    private var view: ComposeView?=null
    private var screenshotWindow:ScreenshotStartupWindow?=null
    private var screenshotKey=""
    @Volatile private var screenshotPrepared=false
    private var screenshotRetry=0L
    private var composedScreenshotStamp=0L
    private var commitPendingStamp=0L
    @Volatile private var committedScreenshotStamp=0L
    fun screenshotWindowReady():Boolean=screenshotPrepared
    fun screenshotFrameReady():Boolean=ScreenshotStartupPolicy.presented(HandoffFrames.frame?.stamp ?: 0L,committedScreenshotStamp)

    private fun closeScreenshotWindow(){screenshotPrepared=false;screenshotWindow?.close();screenshotWindow=null;screenshotKey=""}
    private var outgoingWindow:LiveV2OutgoingWindow?=null
    private var departingHost: LiveV2DepartingHost? = null
    private var incomingPreview: LiveV2DepartingHost? = null
    private var failedPreviewTicket = 0L

    private fun closeIncomingPreview() {
        incomingPreview?.close()
        incomingPreview = null
    }

    internal fun acceptsLiveV2PreviewReturn(stroke: Long, leg: Long, inner: Boolean): Boolean {
        if (LiveAngles.liveV2SessionStart() != 0L || LiveAngles.nativeHostReturn() != stroke ||
            !motionUsable() || !settings().getBoolean("enabled", false) ||
            !settings().getBoolean(FoldingModeSettings.FOLLOW_NATIVE_KEY, true) ||
            !FoldingModeSettings.standaloneLiveV2(settings())) return false
        return LiveAngles.ownsEndpointPreview(leg, inner)
    }

    internal fun previewReturnDeadline() = LiveAngles.nativeHostReturnDeadline()

    fun hasCommittedIncomingPreview(leg: Long) = incomingPreview?.coversAppHandoff(leg) == true

    private fun refreshIncomingPreview(source: GlassFrame?) {
        val existing = incomingPreview
        if (existing?.returning() == true) {
            existing.refresh()
            return
        }
        val ticket = LiveV2Outgoing.captureAt
        if (!LiveV2Outgoing.followsNative || source == null || !acceptsLiveV2Capture(LiveV2Outgoing.session) ||
            LiveV2Outgoing.releasePreviewLeg == LiveV2Outgoing.legStart) {
            closeIncomingPreview()
            return
        }
        if (existing?.ticket != ticket) closeIncomingPreview()
        if (failedPreviewTicket == ticket) return
        val panel = PanelIdentity.transitionPanel(source.physicalId, ticket, true)
        if (panel != null && panel.getInt("display") == 1 && incomingPreview?.matchesGeometry(panel) == false)
            closeIncomingPreview()
        try {
            if (incomingPreview == null) {
                if (panel == null || panel.getInt("display") != 1) return
                val next = LiveV2DepartingHost(this, ticket, source, panel)
                incomingPreview = next
                next.start()
            } else incomingPreview?.refresh()
        } catch (failure: RuntimeException) {
            failedPreviewTicket = ticket
            closeIncomingPreview()
            RecoveryLog.add("V2 incoming preview unavailable: ${failure.javaClass.simpleName}")
        }
    }
    private var failedDepartingTicket = 0L
    internal fun departingWindowReady(ticket: Long) = outgoingWindow?.hasCommittedNativeFrame(ticket) == true

    private fun releaseDepartingHost() {
        departingHost?.close()
        departingHost = null
    }

    private fun refreshDepartingHost() {
        val ticket = LiveV2Outgoing.captureAt
        val source = LiveV2Outgoing.departingFrame()
        refreshIncomingPreview(LiveV2Outgoing.transferFrame())
        if (source == null || !acceptsLiveV2Capture(LiveV2Outgoing.session)) {
            releaseDepartingHost()
            return
        }
        if (departingHost?.ticket != ticket) releaseDepartingHost()
        if (failedDepartingTicket == ticket) return
        try {
            val current = departingHost
            if (current != null) current.refresh()
            else {
                val next = LiveV2DepartingHost(this, ticket, source)
                departingHost = next
                next.start()
            }
        } catch (failure: RuntimeException) {
            failedDepartingTicket = ticket
            releaseDepartingHost()
            RecoveryLog.add("V2 departing surface unavailable: ${failure.javaClass.simpleName}; secure window active")
        }
    }
    private var secondary:SecondaryShade?=null
    private var nativeOverlay:NativeInnerOverlay?=null
    @Volatile private var secondaryReadySnapshot=false
    private var secondaryRetry=0L
    private var secondaryError=""
    private var primaryKey=""
    private var retainedPrimaryHost=false
    private var secondaryKey=""
    private var owner: OverlayOwner?=null
    private var windowContext: Context?=null
    private lateinit var wm: WindowManager
    private lateinit var displays: DisplayManager
    private var config by mutableStateOf(Configuration())
    private var transientOffStarted=0L
    private var sourceWasFresh=false
    private var active=false
    private var strength=0f
    private var screenWidth by mutableIntStateOf(0)
    private var screenHeight by mutableIntStateOf(0)
    private val history=ArrayDeque<String>()
    var status="Service starting"; private set
    private fun note(message:String){status=message;history.addLast("${SystemClock.uptimeMillis()} $message");while(history.size>50)history.removeFirst()}
    private val screenReceiver=object:BroadcastReceiver(){override fun onReceive(c:Context,i:Intent){
        i.action?.let { FoldReportHistory.shared.screenEvent(settings().getString(FoldingModeSettings.KEY,FoldingModeSettings.SCREENSHOT),it) }
        RecoveryLog.add("Overlay received ${i.action}");diagnosticState("broadcast ${i.action}",true)
        if(i.action==Intent.ACTION_SCREEN_OFF || i.action==Intent.ACTION_SCREEN_ON)LiveAngles.clearSettledPanels()
        if(i.action==Intent.ACTION_SCREEN_OFF){closeIncomingPreview();releaseDepartingHost();LiveV2Outgoing.clear();B8SystemBars.clearCache();GlassFrames.suspendCapture();handler.postDelayed({if(!usable())HandoffFrames.clear()},300);owner?.registry?.currentState=Lifecycle.State.CREATED;clearUnavailableEffect()}
        else if(i.action==Intent.ACTION_USER_PRESENT){
            // Recreate the composition after unlock: old window IDs and stopped frame clocks are invalid.
            handler.postDelayed({if(instance===this@StandaloneService && settings().getBoolean("enabled",false)){restart();RecoveryLog.add("Overlay rebuilt after unlock")}},150)
        } else {updateDisplay();resumeIfUsable()}
    }}
    internal fun acceptsLiveV2Capture(stroke:Long):Boolean =
        instance===this && stroke>0 && LiveAngles.liveV2SessionStart()==stroke && motionUsable() &&
            settings().getBoolean("enabled",false) &&
            FoldingModeSettings.standaloneLiveV2(settings())
    internal fun displayForLiveCapture(): Display? = if (::displays.isInitialized) displays.getDisplay(0) else null
    private fun motionUsable()=RuntimeConsent.ready(this) && getSystemService(PowerManager::class.java).isInteractive && !getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val motionListener=LiveAngles.Listener { value,_ -> MotionGlass.angle(value);if(settings().getBoolean("motion_glass",true) || settings().getBoolean("motion_glass_cover_enabled",false))MotionGlass.refresh(this,motionUsable()) }
    private fun usable()=RuntimeConsent.ready(this) && ::displays.isInitialized && displays.getDisplay(Display.DEFAULT_DISPLAY)?.state==Display.STATE_ON && !getSystemService(KeyguardManager::class.java).isKeyguardLocked()
    private fun coordinatedRoute()=FoldingModeSettings.coordinated(settings())
    private fun previewMode()=!FoldingModeSettings.selectedLiveV3(settings()) && !coordinatedRoute() && AnimationModePolicy.mirrors(settings().getString("animation_mode",AnimationModePolicy.DEFAULT)) && LiveAngles.effectAllowed && settings().getBoolean("cover_preview",true) && !settings().getBoolean("dual",false)
    private val runtimeSettings by lazy { RuntimeSettings.get(this) }
    private fun settings()=runtimeSettings
    override fun onServiceConnected(){
        instance=this;RecoveryLog.add("Accessibility service connected");handler.post(sourceGuard);displays=getSystemService(DisplayManager::class.java);LiveAngles.add(motionListener)
        // Observe delivery independently of main-thread rendering; coalesce bursts into one update.
        displayObserver=HandlerThread("duo-overlay-display").also{it.start()}
        displays.registerDisplayListener(this,Handler(displayObserver!!.looper))
        registerReceiver(screenReceiver,IntentFilter().apply {addAction(Intent.ACTION_SCREEN_OFF);addAction(Intent.ACTION_SCREEN_ON);addAction(Intent.ACTION_USER_PRESENT)},Context.RECEIVER_NOT_EXPORTED)
        restart()
    }
    fun restart(){
        deferredPrimaryUpdate=false
        retainedPrimaryHost=false
        removeHost()
        runCatching { syncFoldRuntime() }.onFailure { note("Could not connect to the fold runtime") }
        if(!RuntimeConsent.ready(this) || !settings().getBoolean("enabled",false)){note("Off — turn on Enable fold animation");return}
        B8Presentation.prepareGlass(this)
        val display=displays.getDisplay(Display.DEFAULT_DISPLAY)?:return
        primaryKey=primaryHostKey(display)
        val context=createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,null)
        windowContext=context;wm=context.getSystemService(WindowManager::class.java)
        config=Configuration(context.resources.configuration)
        val bounds=wm.currentWindowMetrics.bounds;screenWidth=bounds.width();screenHeight=bounds.height()
        val lifecycle=OverlayOwner();owner=lifecycle
        lifecycle.registry.currentState=Lifecycle.State.CREATED
        val compose=ComposeView(context);view=compose;compose.alpha=0f
        compose.viewTreeObserver.addOnPreDrawListener{
            if(settings().getBoolean("screenshot_camera_startup",false)||FoldingModeSettings.selectedLiveV3(settings()))runCatching{
                val root=View::class.java.getDeclaredMethod("getViewRootImpl").invoke(compose)
                val sc=root.javaClass.getMethod("getSurfaceControl").invoke(root) as android.view.SurfaceControl
                if(sc.isValid)GlassFrames.surface(compose,sc)
            }
            if(!LiveV2Outgoing.primaryHostAllowed(compose.display))compose.alpha=0f
            val frame=HandoffFrames.frame
            if(composedScreenshotStamp>0L && frame!=null && !ScreenshotStartupPolicy.ownsFrame(frame.physicalId,displayIdentity(displays.getDisplay(0)))){
                compose.alpha=0f
                handler.post{if(view===compose)updateDisplay()}
            }
            true
        }
        compose.viewTreeObserver.addOnPreDrawListener{

            val inner=minOf(screenWidth,screenHeight).toFloat()/maxOf(screenWidth,screenHeight)>.7f
            val stamp=composedScreenshotStamp
            if(stamp>0L && !FoldingModeSettings.selectedLiveV3(settings()) && stamp!=commitPendingStamp && stamp==HandoffFrames.forPanel(inner)?.stamp && compose.alpha>0f){
                commitPendingStamp=stamp
                compose.viewTreeObserver.registerFrameCommitCallback{
                    if(view===compose && stamp==composedScreenshotStamp && stamp==HandoffFrames.forPanel(inner)?.stamp){
                        committedScreenshotStamp=stamp
                        RecoveryLog.add("Screenshot route: source D${HandoffFrames.frame?.displayId} physical=${HandoffFrames.frame?.physicalId}; overlay D${compose.display?.displayId} physical=${displayIdentity(compose.display)}; bitmap=${HandoffFrames.frame?.bitmap?.width}x${HandoffFrames.frame?.bitmap?.height}; view=${compose.width}x${compose.height}")
                        RecoveryLog.add("Outgoing screenshot committed: source=${if(inner) "inner" else "cover"}; stamp=$stamp; age=${SystemClock.elapsedRealtime()-stamp} ms")
                        LiveAngles.handoffReady()
                    }
                }
            }
            // The glass SurfaceView supplies its own frame-bound completion.
            val glass=!AnimationModePolicy.blackFade(settings().getString("animation_mode",AnimationModePolicy.DEFAULT),settings().getBoolean("debug_mode",false))
            if(!FoldingModeSettings.selectedLiveV3(settings()) && compose.alpha>0f && (!inner || !glass))HandoffFadeFrames.drawn(inner)
            true
        }
        compose.post(object:Runnable{override fun run(){
            if(view!==compose||!compose.isAttachedToWindow)return
            if(!settings().getBoolean("screenshot_camera_startup",false)&&!FoldingModeSettings.selectedLiveV3(settings()))return
            val registered=runCatching{
                val root=View::class.java.getDeclaredMethod("getViewRootImpl").invoke(compose)
                val sc=root.javaClass.getMethod("getSurfaceControl").invoke(root) as android.view.SurfaceControl
                if(!sc.isValid)throw IllegalStateException("Overlay root not ready")
                GlassFrames.surface(compose,sc)
            }.isSuccess
            if(!registered)compose.postDelayed(this,100)
        }})
        compose.importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        compose.setViewTreeLifecycleOwner(lifecycle);compose.setViewTreeSavedStateRegistryOwner(lifecycle)
        val intensity=settings().getFloat("intensity",RenderQuality.DEFAULT_GLASS)
        compose.setContent {
            CompositionLocalProvider(LocalConfiguration provides config) {
                val screenshot=FoldingModeSettings.usesFrameWindows(settings())
                val panelInner=minOf(screenWidth,screenHeight).toFloat()/maxOf(screenWidth,screenHeight)>.7f
                val outgoing=if(screenshot)HandoffFrames.forPanel(panelInner)?.takeIf{
                    if(FoldingModeSettings.selectedLiveV3(settings()))it.fitsPeer(displays.getDisplay(0),screenWidth,screenHeight)
                    else ScreenshotStartupPolicy.ownsFrame(it.physicalId,displayIdentity(displays.getDisplay(0)))
                } else null
                val retained=if(screenshot && outgoing==null)IncomingAnimationFrame.retainedFor(displays.getDisplay(0),screenWidth,screenHeight) else null
                val frozen=outgoing ?: retained
                SideEffect{composedScreenshotStamp=outgoing?.stamp ?: 0L}
                Box(Modifier.fillMaxSize()){
                    DuoLiveShade(this@StandaloneService,intensity,innerPanel=panelInner,frozenFrame=frozen,opaqueContent=screenshot&&frozen!=null,liveFrame=if(screenshot&&frozen==null)IncomingAnimationFrame.frame?.takeIf{it.physicalId==displayIdentity(displays.getDisplay(0))} else null)
                }
            }
        }
        val lp=WindowManager.LayoutParams(-1,-1,WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,PixelFormat.TRANSLUCENT)
        lp.gravity=Gravity.TOP or Gravity.LEFT;lp.setFitInsetsTypes(0)
        lp.layoutInDisplayCutoutMode=WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.title="Duo Fold Live"
        try {wm.addView(compose,lp);if(previewMode())PreviewTransition.markAnimation(compose);resumeIfUsable();note("Ready — Duo live shading running")}
        catch(e:Exception){removeHost();note("Could not attach overlay: ${e.javaClass.simpleName}")}
    }
    private fun resumeIfUsable(){if(usable()){GlassFrames.resumeCapture();owner?.registry?.currentState=Lifecycle.State.RESUMED}}
    override fun onFrame(active:Boolean,strength:Float){
        val changed=this.active!=active;this.active=active;this.strength=strength
        val poseAvailable=LiveAngles.poseAvailable()
        val primary=displayForLiveCapture()
        val returning=LiveAngles.nativeHostReturn()
        if(!LiveV2Outgoing.primaryHostAllowed(primary) || returning>0 &&
            !PanelIdentity.nativePrimaryMatches(primary,PanelIdentity.nativeSlot(displayIdentity(primary)),screenWidth,screenHeight,returning)){
            view?.alpha=0f
            transientOffStarted=0L
            return
        }
        if(!usable() || !poseAvailable || !LiveAngles.effectAllowed){
            val now=SystemClock.elapsedRealtime()
            val transientOff=active && view?.alpha==1f && !settings().getBoolean("dual",false) &&
                poseAvailable && LiveAngles.effectAllowed &&
                getSystemService(PowerManager::class.java).isInteractive &&
                !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
                displays.getDisplay(0)?.state==Display.STATE_OFF
            if(transientOff){
                if(transientOffStarted==0L)transientOffStarted=now
                if(CoverBridgePolicy.active(now,transientOffStarted)){
                    HandoffStartupTrace.event("HOST_RETAIN_TRANSIENT_OFF","alpha retained; bounded 600ms; interactive and unlocked")
                    return
                }
            }
            hide();this.strength=0f;return
        }
        transientOffStarted=0L
        val inner=minOf(screenWidth,screenHeight).toFloat()/maxOf(screenWidth,screenHeight)>.7f
        val held=FoldingModeSettings.usesFrameWindows(settings()) && (HandoffFrames.forPanel(inner)!=null || IncomingAnimationFrame.retainedFor(displays.getDisplay(0),screenWidth,screenHeight)!=null)
        view?.alpha=if(held || active)1f else 0f
        if(!inner && view?.alpha==1f)CoverStartupTrace.reveal()
        HandoffStartupTrace.event("HOST_ALPHA_${view?.alpha}","active=$active; inner=$inner; geometry=${screenWidth}x${screenHeight}")
        if(changed && !active)SupportPrompts.recordUse(this)
        if(changed)note(if(active)"Duo transition active" else "Ready — Duo transition complete")
    }
    fun clearUnavailableEffect(){
        releaseDepartingHost()
        MotionGlass.stop()
        CoverBridge.clear();transientOffStarted=0L
        closeScreenshotWindow();dismissSecondary();hide();strength=0f
    }
    private var lastGuardSettings=-1L
    private val sourceGuard=object:Runnable {override fun run(){
        if(deferredPrimaryUpdate)updateDisplay("resolved remap retry")
        // SCREEN_ON may arrive before keyguard unlock; retry independently of broadcasts.
        if(settings().getBoolean("enabled",false))resumeIfUsable()
        MotionGlass.refresh(this@StandaloneService,motionUsable())
        diagnosticState("poll")
        val fresh=LiveAngles.poseAvailable()
        if(!fresh && (active || sourceWasFresh)){hide();note("Effect paused — waiting for fresh angles; see handoff trace for display hold")}
        sourceWasFresh=fresh
        // The coordinated renderer owns its windows. Avoid rediscovering the
        // displays and dismissing empty legacy hosts four times per second.
        val revision=settings().revision()
        val legacyFree=outgoingWindow==null && secondary==null && nativeOverlay==null &&
            screenshotWindow==null && departingHost==null && incomingPreview==null && !secondaryRefreshPending
        if(FoldingModeSettings.coordinatedLive(settings())){
            if(revision!=lastGuardSettings || !legacyFree)refreshSecondary()
            lastGuardSettings=revision
        }else{
            lastGuardSettings=-1L
            if(!FoldingModeSettings.standaloneLiveV2(settings()) ||
                !settings().getBoolean(FoldingModeSettings.EARLY_HANDOFF_KEY,true) ||
                LiveV2Outgoing.session!=0L || outgoingWindow!=null || secondary!=null || nativeOverlay!=null)refreshSecondary()
        }
        handler.postDelayed(this,250)
    }}
    private fun hide(){HandoffStartupTrace.event("HOST_HIDE","active=$active; fresh=${LiveAngles.fresh()}; allowed=${LiveAngles.effectAllowed}");view?.alpha=0f;active=false}
    override fun onAccessibilityEvent(event:AccessibilityEvent)=Unit
    private fun updateDisplay(reason:String="display callback"){
        if(view==null)return
        val display=displays.getDisplay(0)?:return
        // OFF snapshots may contain the previous panel's dimensions. Keep the prepared
        // live host until ON, then adapt it instead of compiling a new renderer.
        val liveV2=FoldingModeSettings.standaloneLiveV2(settings())
        if(!LiveV2Outgoing.primaryHostAllowed(display))view?.alpha=0f
        val validReturn=liveV2 && (LiveV2Outgoing.windowSession(1)!=0L || LiveV2Outgoing.earlyHandoff && LiveV2Outgoing.moving || LiveAngles.nativeHostReturn()>0) && motionUsable()
        val liveRetention=validReturn || LiveHostRetentionPolicy.eligible(
            settings().getBoolean("dual",false),settings().getBoolean("debug_mode",false),
            settings().getString("animation_mode",AnimationModePolicy.DEFAULT)==AnimationModePolicy.DEFAULT,
            LiveAngles.poseAvailable(),LiveAngles.effectAllowed,
            getSystemService(KeyguardManager::class.java).isKeyguardLocked)
        if(liveRetention && (display.state!=Display.STATE_ON || (validReturn && !PanelIdentity.committedOn(display)))){
            if(validReturn)deferredPrimaryUpdate=true
            return
        }
        // D0 can report an unknown ID, or the new ID with the old dimensions, during one physical swap.
        val id=displayIdentity(display)
        val role=if(liveV2)PanelIdentity.nativeSlot(id) else -1
        val mode=display.mode
        val modeInner=minOf(mode.physicalWidth,mode.physicalHeight).toFloat()/maxOf(mode.physicalWidth,mode.physicalHeight)>.7f
        if(((B8Presentation.ownsRendering()||liveV2||deferredPrimaryUpdate)&&!PanelIdentityPolicy.known(id)) ||
            (role>=0 && modeInner!=(role==1))){
            deferredPrimaryUpdate=true
            return
        }
        deferredPrimaryUpdate=false
        val nextKey=primaryHostKey(display,id)
        if(nextKey!=primaryKey){
            val size=android.graphics.Point();CoverBridge.size(display,size)
            val screenshotRetain=FoldingModeSettings.usesFrameWindows(settings())&&LiveAngles.dualActive&&LiveAngles.fresh()&&usable()&&LiveAngles.effectAllowed
            val retain=screenshotRetain || liveRetention
            if(!retain){RecoveryLog.add("Primary physical panel changed; rebuilding overlay");restart();return}
            // D0's window context follows D0. Keep its composition, exclusion surface and
            // capture client alive while swapping panel geometry; tearing them down here
            // used to add a second startup after the cover was already reported ON.
            if(minOf(size.x,size.y).toFloat()/maxOf(size.x,size.y)<=.7f)CoverStartupTrace.begin("retained host; ${primaryKey} -> ${physicalKey(display)}; physical=${displayIdentity(display)}; state=${display.state}; size=${size.x}x${size.y}; r=${display.rotation}")
            RecoveryLog.add(if(screenshotRetain)"Screenshot remap: retained primary overlay and composition" else "Live handoff: retained prepared primary host; shader/composition reused; destination=${size.x}x${size.y}; trigger=$reason")
            HandoffStartupTrace.event("HOST_REMAP","realSize=${size.x}x${size.y}; mode=${display.mode.physicalWidth}x${display.mode.physicalHeight}; alpha=${view?.alpha}")
            primaryKey=nextKey
            retainedPrimaryHost=true
            if(liveRetention && !FoldingModeSettings.standaloneLiveV2(settings()) && !FoldingModeSettings.selectedLiveV3(settings()))CoverBridge.prepare(display)
            screenWidth=size.x;screenHeight=size.y
            config=Configuration(windowContext!!.resources.configuration)
            if(screenshotRetain)GlassFrames.requestFreshCapture() else GlassFrames.windowRemapped(display)
            view?.requestLayout()
            if(liveV2 && LiveV2Outgoing.earlyHandoff && LiveV2Outgoing.moving)onFrame(active,strength)
            resumeIfUsable()
            return
        }
        val next=Configuration(windowContext!!.resources.configuration)
        val bounds=if(retainedPrimaryHost){val size=android.graphics.Point();CoverBridge.size(display,size);Rect(0,0,size.x,size.y)} else wm.currentWindowMetrics.bounds
        if(screenWidth!=bounds.width()||screenHeight!=bounds.height()){
            screenWidth=bounds.width();screenHeight=bounds.height();if(!retainedPrimaryHost)view?.alpha=0f
        }
        // Keep the composition alive: Duo retains its timeline and both snapshot-morph images.
        config=next
    }
    override fun onConfigurationChanged(newConfig:Configuration){super.onConfigurationChanged(newConfig);updateDisplay("configuration callback")}
    override fun onDisplayChanged(id:Int){queueDisplayUpdate(id)}
    override fun onDisplayAdded(id:Int){queueDisplayUpdate(id)}
    override fun onDisplayRemoved(id:Int){queueDisplayUpdate(id)}
    private fun removeHost(){
        composedScreenshotStamp=0L;commitPendingStamp=0L;committedScreenshotStamp=0L
        closeScreenshotWindow();dismissSecondary();hide();FoldBridgeActivity.cancel()
        owner?.registry?.currentState=Lifecycle.State.DESTROYED
        view?.let {GlassFrames.surface(it,null);it.disposeComposition();runCatching {wm.removeViewImmediate(it)}}
        view=null;owner=null;windowContext=null
    }
    fun secondaryReady():Boolean=secondaryReadySnapshot
    private fun dismissSecondary(){outgoingWindow?.close();outgoingWindow=null;nativeOverlay?.dismiss();nativeOverlay=null;secondaryReadySnapshot=false;val old=secondary;secondary=null;runCatching{old?.dismiss()}}
    private var secondaryRefreshPending=false
    private val secondaryRefreshFrame=android.view.Choreographer.FrameCallback {
        secondaryRefreshPending=false
        if(instance===this)refreshSecondary()
    }
    fun requestSecondaryRefresh(){
        if(!coordinatedRoute()&&!secondaryRefreshPending){secondaryRefreshPending=true;android.view.Choreographer.getInstance().postFrameCallback(secondaryRefreshFrame)}
    }
    fun refreshSecondary(){
        GlassFrames.configure(this)
        if(secondaryRefreshPending){secondaryRefreshPending=false;android.view.Choreographer.getInstance().removeFrameCallback(secondaryRefreshFrame)}
        if(!::displays.isInitialized)return
        val current=displays.getDisplay(0)
        val primaryInner=current?.mode?.let{minOf(it.physicalWidth,it.physicalHeight).toFloat()/maxOf(it.physicalWidth,it.physicalHeight)>.7f}?:false
        PreviewTransition.configure(this)
        PreviewTransition.update(!FoldingModeSettings.standaloneLiveV2(settings()) && !LiveAngles.nativeInner && previewMode() && settings().getBoolean("enabled",false) && !getSystemService(KeyguardManager::class.java).isKeyguardLocked(),primaryInner)
        val screenshotStartup=FoldingModeSettings.usesFrameWindows(settings())
        if(screenshotStartup && (!FoldingModeSettings.selectedLiveV3(settings()) || LiveAngles.dualActive) && settings().getBoolean("enabled",false) && usable() && LiveAngles.effectAllowed){
            dismissSecondary()
            val target=displays.getDisplays("com.samsung.android.hardware.display.category.BUILTIN").firstOrNull{it.displayId==1}
                ?: displays.getDisplay(1)?.takeIf{FoldingModeSettings.selectedLiveV3(settings()) && BuiltInPanel.accepts(it)}
            val key=if(target==null)"" else "logical-D${target.displayId}"
            if(target==null){closeScreenshotWindow();secondaryError="Screenshot destination unavailable";return}
            if(screenshotWindow!=null && screenshotKey!=key)closeScreenshotWindow()
            if(screenshotWindow==null && SystemClock.elapsedRealtime()>=screenshotRetry){
                var candidate:ScreenshotStartupWindow?=null
                try{
                    candidate=ScreenshotStartupWindow(this,target)
                    candidate.show();screenshotWindow=candidate;screenshotKey=key;secondaryError=""
                    RecoveryLog.add("Screenshot secondary window attached BEFORE concurrent request: $key")
                }catch(e:Exception){candidate?.close();closeScreenshotWindow();secondaryError="Screenshot preparation: $e";screenshotRetry=SystemClock.elapsedRealtime()+1500}
            }
            screenshotWindow?.refresh()
            screenshotPrepared=screenshotWindow?.attached==true
            val outgoing=HandoffFrames.frame
            val targetIsOutgoing=outgoing!=null&&ScreenshotStartupPolicy.ownsFrame(outgoing.physicalId,displayIdentity(target))
            secondaryReadySnapshot=screenshotPrepared&&target.state==Display.STATE_ON&&outgoing!=null&&(!targetIsOutgoing||screenshotWindow?.committedStamp==outgoing.stamp)
            return
        }
        closeScreenshotWindow()
        if(FoldingModeSettings.standaloneLiveV2(settings())){
            refreshDepartingHost()
            val target=displays.getDisplay(1)
            val session=LiveV2Outgoing.windowSession(target?.displayId ?: -1)
            if(session==0L || target==null || !settings().getBoolean("enabled",false) || !motionUsable()){
                dismissSecondary()
                return
            }
            val existing=outgoingWindow
            if(existing!=null && existing.session==session && existing.originSlot==LiveV2Outgoing.originSlot && existing.added){
                existing.refresh()
                secondaryReadySnapshot=departingHost?.visible==true || existing.hasFrame
                return
            }
            dismissSecondary()
            if(SystemClock.elapsedRealtime()<secondaryRetry || !BuiltInPanel.accepts(target))return
            var candidate:LiveV2OutgoingWindow?=null
            try{
                candidate=LiveV2OutgoingWindow(this,target,session)
                candidate.show();outgoingWindow=candidate;secondaryError=""
            }catch(e:RuntimeException){
                candidate?.close();secondaryError="Outgoing display: ${e.message}";secondaryRetry=SystemClock.elapsedRealtime()+100
            }
            return
        }
        closeIncomingPreview()
        releaseDepartingHost()
        if(outgoingWindow!=null)dismissSecondary()
        val blackHold=false
        val native=LiveAngles.continuityNative && !primaryInner && !blackHold
        if(coordinatedRoute()){dismissSecondary();return}
        val preview=AnimationModePolicy.mirrors(settings().getString("animation_mode",AnimationModePolicy.DEFAULT)) && !settings().getBoolean("dual",false) && settings().getBoolean("cover_preview",true) && LiveAngles.coverPreview
        if(!LiveAngles.effectAllowed||!settings().getBoolean("enabled",false)||(!blackHold && !native && !preview && (!settings().getBoolean("dual",false)||!LiveAngles.dualActive))||!usable()){dismissSecondary();return}
        val target=displays.displays.firstOrNull{it.displayId==1 && BuiltInPanel.accepts(it)}
        if(target==null){secondaryError="Concurrent mode has not exposed the second built-in panel";dismissSecondary();return}
        if(native){
            val key=physicalKey(target)+":native-overlay"
            if(secondaryKey==key && nativeOverlay?.attached==true){secondaryReadySnapshot=nativeOverlay!!.draws>0;return}
            if(SystemClock.elapsedRealtime()<secondaryRetry)return
            dismissSecondary()
            try{
                val overlay=NativeInnerOverlay(this,target,settings().getFloat("intensity",RenderQuality.DEFAULT_GLASS));nativeOverlay=overlay
                overlay.show();secondaryKey=key;secondaryError="";RecoveryLog.add("Native inner accessibility overlay attached on display 1")
            }catch(e:Exception){dismissSecondary();secondaryError="${e.javaClass.simpleName}: ${e.message}";secondaryRetry=SystemClock.elapsedRealtime()+1500;RecoveryLog.add("Native inner overlay error: $secondaryError")}
            return
        }
        if(nativeOverlay!=null)dismissSecondary()
        val key=physicalKey(target)+":"+preview+":"+native+":"+blackHold
        if(secondaryKey==key && secondary?.display?.displayId==target.displayId && secondary?.isShowing==true){secondary?.refresh();secondaryReadySnapshot=secondary?.ready==true;return}
        if(SystemClock.elapsedRealtime()<secondaryRetry)return
        dismissSecondary()
        try{
            val next=SecondaryShade(this,target,settings().getFloat("intensity",RenderQuality.DEFAULT_GLASS),preview,native,blackHold){RecoveryLog.add(it)}
            next.setOnDismissListener{RecoveryLog.add("Secondary Presentation dismissed");if(secondary===next){secondary=null;secondaryReadySnapshot=false}}
            secondary=next;secondaryKey=key;next.show();secondaryError="";RecoveryLog.add("Secondary Presentation shown, display ${target.displayId}")
        }catch(e:Exception){dismissSecondary();secondaryError="${e.javaClass.simpleName}: ${e.message}";secondaryRetry=SystemClock.elapsedRealtime()+1500;RecoveryLog.add("Secondary Presentation error: $secondaryError")}
    }
    private fun displayIdentity(d:Display?):String=PanelIdentity.identity(d)
    private val diagnosticHistory=ArrayDeque<String>()
    private var lastDiagnosticState=""
    private var diagnosticDual=false
    private var diagnosticTail=0L
    private fun diagnosticState(event:String,force:Boolean=false){
        if(!DiagnosticWindow.active())return
        if(!settings().getBoolean("dual",false)||!settings().getBoolean("screenshot_camera_startup",false))return
        val now=SystemClock.elapsedRealtime()
        if(LiveAngles.dualActive!=diagnosticDual){diagnosticDual=LiveAngles.dualActive;diagnosticTail=now+5000}
        if(!force&&!diagnosticDual&&now>diagnosticTail)return
        val pm=getSystemService(PowerManager::class.java);val kg=getSystemService(KeyguardManager::class.java)
        val state="interactive=${pm.isInteractive} keyguardLocked=${kg.isKeyguardLocked} deviceLocked=${kg.isDeviceLocked} dual=${LiveAngles.dualActive}; ${displayReport()}"
        if(force||state!=lastDiagnosticState){
            lastDiagnosticState=state;diagnosticHistory.addLast("$now $event $state")
            while(diagnosticHistory.size>40)diagnosticHistory.removeFirst()
        }
    }
    private fun primaryHostKey(d:Display,id:String=displayIdentity(d))=if(settings().getBoolean("dual",false))physicalKey(d) else "${id}:${physicalKey(d)}"
    private fun physicalKey(d:Display)="${d.displayId}:${d.mode.physicalWidth}x${d.mode.physicalHeight}"
    private fun displayReport()=if(!::displays.isInitialized)"unavailable" else (displays.displays.toList()+displays.getDisplays("com.samsung.android.hardware.display.category.BUILTIN").toList()).distinctBy{it.displayId}.joinToString("; "){d->
        "id=${d.displayId} state=${d.state} mode=${d.mode.physicalWidth}x${d.mode.physicalHeight} rotation=${d.rotation}"
    }
    fun screenshotReport()="Duo Fold Live ${BuildConfig.VERSION_NAME}\nPrimary handoff: endpoint only; mid-fold ON override inactive\nScreenshot mode: ${settings().getBoolean("dual",false)}; window-first: ${settings().getBoolean("screenshot_camera_startup",false)}\n${LiveAngles.handoffStatus}\n${HandoffFrames.status}\n${IncomingAnimationFrame.report()}\n${IncomingGhostDiagnostic.report()}\n${IncomingHold.report()}\n${LegacyEndpointCoverage.report()}\n${screenshotWindow?.windowReport ?: "Secondary window not attached"}\nOutgoing committed=${screenshotFrameReady()}; destination attached=$screenshotPrepared; secondary ready=${secondaryReady()}\nRenderer=${screenshotWindow?.rendererRoute ?: "none"}; draws=${screenshotWindow?.draws ?: 0}; error=$secondaryError\nDisplays: ${displayReport()}\nSoftware observations only; not optical proof.\n${LiveAngles.screenshotTrace}"
    override fun onInterrupt(){hide();note("Feedback interrupted — overlay remains attached")}
    override fun onDestroy(){closeIncomingPreview();releaseDepartingHost();LiveV2Outgoing.clear();B8SystemBars.clearCache();B8Presentation.clear("service destroyed");LiveAngles.remove(motionListener);MotionGlass.stop();android.view.Choreographer.getInstance().removeFrameCallback(secondaryRefreshFrame);secondaryRefreshPending=false;IncomingHold.clear("service destroyed");PreviewTransition.update(false,false);removeHost();if(::displays.isInitialized)displays.unregisterDisplayListener(this);displayObserver?.quitSafely();displayObserver=null;runCatching {unregisterReceiver(screenReceiver)};handler.removeCallbacksAndMessages(null);instance=null;runtimeBinding.sync(this,false)
        runCatching { FoldBackgroundService.refresh(this) }.onFailure { RecoveryLog.add("Independent background controls will resume on next open") }
        super.onDestroy()}
}
internal class OverlayOwner:LifecycleOwner,SavedStateRegistryOwner {
    val registry=LifecycleRegistry(this)
    private val controller=SavedStateRegistryController.create(this)
    override val lifecycle:Lifecycle get()=registry
    override val savedStateRegistry:SavedStateRegistry get()=controller.savedStateRegistry
    init {controller.performAttach();controller.performRestore(null)}
}
