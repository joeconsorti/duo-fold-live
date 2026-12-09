package org.duofold.live

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Rect
import android.graphics.PorterDuff
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/** Main-thread owner of each panel's outgoing image for one fold. */
internal object LiveV2Outgoing {
    var session = 0L
        private set
    @Volatile var completedCapture = 0L
        private set
    @Volatile var capturedAt = 0L
        private set
    @Volatile var moving = false
        private set
    var physical = ""
        private set
    @Volatile var originSlot = -1
        private set
    @Volatile var earlyHandoff = false
        private set
    @Volatile var followsNative = false
        private set
    @Volatile var peerFrameReadyAt = 0L
        private set
    @Volatile var peerFrameCommittedAt = 0L
        private set
    var releasePreviewLeg = 0L
        private set
    fun peerBuffer(ticket: Long, ready: Boolean, committed: Boolean) {
        if (ticket != captureAt || !followsNative || !moving) return
        val value = if (ready) ticket else 0L
        val confirmed = if (ready && committed) ticket else 0L
        if (value != peerFrameReadyAt || confirmed != peerFrameCommittedAt) {
            peerFrameReadyAt = value
            peerFrameCommittedAt = confirmed
            LiveAngles.handoffReady()
        }
    }
    var exchangeAt = 0L
        private set
    private var animateOutgoing = true
    @Volatile var legStart = 0L
        private set
    @Volatile var captureAt = 0L
        private set
    @Volatile private var acquiredAt = 0L
    @Volatile private var postedOnOrigin = 0L
    @Volatile private var committedOnOrigin = 0L
    @Volatile private var stagedOnDepartingSurface = 0L
    private var lastPrimaryAngle = Float.NaN
    private var lastPrimaryNanos = 0L
    val animatedSourceReadyAt: Long
        get() {
            val ticket = capturedAt
            return if (ticket == captureAt && ticket == committedOnOrigin) ticket else 0L
        }
    val exchangeReadyAt: Long
        get() = animatedSourceReadyAt.takeIf { it == stagedOnDepartingSurface } ?: 0L

    fun departingBufferReady(ticket: Long) {
        if (ticket == 0L || ticket != captureAt || !moving || !earlyHandoff || !animateOutgoing ||
            stagedOnDepartingSurface == ticket) return
        stagedOnDepartingSurface = ticket
        FoldDiagnostics.event("RENDERER", "V2 DEPARTING_SURFACE_STAGED leg=$ticket physical=$physical")
        LiveAngles.handoffReady()
    }

    fun departingBufferLost(ticket: Long) {
        if (ticket == stagedOnDepartingSurface) stagedOnDepartingSurface = 0L
    }
    val handoffCaptureDone: Long
        get() {
            val ticket = captureAt
            if (!earlyHandoff || ticket == 0L || acquiredAt != ticket && capturedAt != ticket) return completedCapture
            return if (postedOnOrigin == ticket) ticket else 0L
        }
    private var liveSource: GlassFrame? = null
    private var cover: GlassFrame? = null
    private var inner: GlassFrame? = null
    private var busy = false
    private var revokedSession = 0L
    private data class DestinationCommit(val leg: Long, val capture: Long)
    @Volatile private var destination: DestinationCommit? = null
    val committedLeg: Long get() = destination?.leg ?: 0
    fun writeDestinationCommit(parcel: android.os.Parcel) {
        val acknowledgement = destination
        parcel.writeLong(acknowledgement?.leg ?: 0)
        parcel.writeLong(acknowledgement?.capture ?: 0)
    }
    fun destinationCommit(leg: Long, frame: GlassFrame, display: Display?, isInner: Boolean) {
        val role = if (isInner) 1 else 0
        if (leg <= 0 || leg != legStart || !earlyHandoff || !moving ||
            originSlot != 1 - role || exchangeAt <= 0 || frame.stamp < exchangeAt || !frame.matchesLivePrimary(display, leg) ||
            PanelIdentity.nativeSlot(frame.physicalId) != role) return
        destination = DestinationCommit(leg, frame.stamp)
        LiveAngles.handoffReady()
    }

    var windowUntil = 0L
        private set
    var startupUntil = 0L
        private set
    private val displaySize = Point()
    @Volatile var unhostedCaptureAt = 0L
        private set
    @Volatile var presentation: LiveV2StartupLayer? = null
        private set
    var onStartupFrameChanged: (() -> Unit)? = null
    var startupFrame: GlassFrame? = null
        private set(value) {
            if (field === value) return
            releasePresentation(presentation)
            field = value
            unhostedCaptureAt = if (value != null && onStartupFrameChanged == null) session else 0L
            onStartupFrameChanged?.invoke()
        }

    fun ensurePresentation(context: Context): LiveV2StartupLayer? {
        // Early handoff stages the moving glass in LiveV2DepartingHost.
        // The immutable presenter belongs to the alternate timing mode.
        if (earlyHandoff) return null
        val source = startupFrame ?: return null
        if (presentation != null || SystemClock.elapsedRealtime() >= startupUntil) return presentation
        val owner = session
        val ticket = captureAt
        presentation = try {
            LiveV2StartupLayer(context, ticket, source, startupUntil, { sample ->
                startupFrame === source && windowSession(1) == owner && captureAt == ticket &&
                    StandaloneService.instance?.onLiveV2StartupMapping(sample) == true
            }, earlyHandoff)
        } catch (failure: Exception) {
            RecoveryLog.add("V2 STARTUP_FRAME_UNAVAILABLE session=$session ${failure.javaClass.simpleName}")
            null
        }
        return presentation
    }

    fun releasePresentation(layer: LiveV2StartupLayer?) {
        if (layer == null) return
        if (presentation === layer) presentation = null
        layer.close()
    }

    fun clear() {
        revokedSession = maxOf(revokedSession, session)
        session = 0
        legStart = 0L
        peerFrameReadyAt = 0L
        peerFrameCommittedAt = 0L
        releasePreviewLeg = 0L
        followsNative = false
        destination = null
        completedCapture = 0
        capturedAt = 0
        windowUntil = 0
        startupUntil = 0
        physical = ""
        moving = false
        // The display list can still reference a submitted image until its window detaches.
        captureAt = 0L
        acquiredAt = 0L
        postedOnOrigin = 0L
        committedOnOrigin = 0L
        stagedOnDepartingSurface = 0L
        lastPrimaryAngle = Float.NaN
        lastPrimaryNanos = 0L
        liveSource = null
        originSlot = -1
        exchangeAt = 0L
        cover = null
        inner = null
        startupFrame = null
    }

    fun update(context: Context, response: Bundle) {
        val token = response.getLong("outgoingSession")
        if (token != 0L && (token <= revokedSession || token < session)) return
        val requested = response.getLong("outgoingCaptureAt")
        if (session == token && requested > 0L && requested < captureAt) return
        val leg = response.getLong("liveV2LegStart", maxOf(token, requested))
        if (session == token && token > 0L && leg < legStart) return
        if (legStart != leg) {
            destination = null
            peerFrameReadyAt = 0L
            peerFrameCommittedAt = 0L
        }
        followsNative = response.getBoolean("liveV2FollowNative")
        releasePreviewLeg = response.getLong("liveV2NativeFrameReady")
        legStart = leg
        originSlot = response.getInt("liveV2OriginSlot", -1)
        earlyHandoff = response.getBoolean("liveV2EarlyHandoff")
        exchangeAt = response.getLong("liveV2ExchangeAt")
        animateOutgoing = response.getBoolean("liveV2AnimateOutgoing", true)
        val until = response.getLong("outgoingUntil")
        if (token == 0L || SystemClock.elapsedRealtime() >= until || !response.getBoolean("clientInteractive") ||
            response.getBoolean("clientKeyguardLocked") || !response.getBoolean("clientAnimation")) {
            if (session != 0L) clear()
            return
        }
        windowUntil = until
        startupUntil = minOf(until, response.getLong("startupUntil"))
        moving = response.getLong("liveV2Session") == token
        if (session != token || captureAt != requested || !moving ||
            !earlyHandoff && requested != token || SystemClock.elapsedRealtime() >= startupUntil) startupFrame = null
        else presentation?.updateDeadline(startupUntil)
        if (session == token && captureAt == requested) return
        if (session != token) { cover = null; inner = null }
        liveSource = null
        acquiredAt = 0L
        postedOnOrigin = 0L
        committedOnOrigin = 0L
        stagedOnDepartingSurface = 0L
        lastPrimaryAngle = Float.NaN
        lastPrimaryNanos = 0L
        session = token
        captureAt = if (busy) 0L else requested
        completedCapture = 0
        capturedAt = 0
        physical = response.getString("outgoingPhysical").orEmpty()
        // Recapture the departing primary on a return. An old image of that same
        // panel cannot stand in if the current capture is rejected.
        if (inner?.physicalId == physical) inner = null
        if (cover?.physicalId == physical) cover = null
        if (busy) return  // Retry on the next poll after the superseded capture returns.
        val primary = response.getBundle("panelIdentity")?.getBundle("d0")
        if (!moving || primary == null || physical.isEmpty() || primary.getString("id") != physical ||
            primary.getInt("state") != Display.STATE_ON || primary.getInt("committed") != Display.STATE_ON) {
            completedCapture = requested
            return
        }
        val width = primary.getInt("w")
        val height = primary.getInt("h")
        val rotation = primary.getInt("r")
        busy = true
        val power = context.getSystemService(PowerManager::class.java)
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        fun usable(frame: GlassFrame, now: Long) =
            power.isInteractive && !keyguard.isKeyguardLocked && frame.displayId == 0 && !frame.bitmap.isRecycled &&
            frame.bitmap.width == width && frame.bitmap.height == height &&
            LiveV2SourcePolicy.freshCapture(requested, frame.stamp, now) &&
            LiveV2SourcePolicy.samePanel(frame.physicalId, physical, frame.width, frame.height,
                frame.rotation, width, height, rotation)
        GlassFrames.liveDisplay(physical, maxOf(width, height), outgoing = true, onAcquiredFrame = { raw ->
            val now = SystemClock.elapsedRealtime()
            if (earlyHandoff && moving && token == windowSession(1) && requested == captureAt &&
                now < startupUntil && usable(raw, now)) {
                startupFrame = raw
                GlassFrames.refreshPrimaryRenderer()
            }
        }) { frame, note ->
            busy = false
            if (token != windowSession(1) || requested != captureAt) {
                discardUnpublished(frame)
                return@liveDisplay
            }
            val now = SystemClock.elapsedRealtime()
            if (frame != null && usable(frame, now)) {
                if (minOf(width, height).toFloat() / maxOf(width, height) > .7f) inner = frame else cover = frame
                if (requested == token && moving && !earlyHandoff) {
                    startupFrame = frame
                    // D1 may be asleep or not have a window yet. Prepare the same hidden
                    // buffer now so the native destination can be our first posture request.
                    ensurePresentation(context)
                }
                liveSource = null
                capturedAt = requested
                RecoveryLog.add("V2 OUTGOING_FRAME session=$token physical=$physical native=${width}x$height captureToDeliveryMs=${now-frame.stamp}")
            } else {
                discardUnpublished(frame)
                RecoveryLog.add("V2 OUTGOING_UNAVAILABLE session=$token elapsedMs=${now-requested} source=$physical $note")
            }
            completedCapture = requested
            LiveAngles.handoffReady()
        }
    }

    private fun discardUnpublished(frame: GlassFrame?) {
        if (frame == null) return
        (frame.levels + frame.bitmap).distinct().forEach { if (!it.isRecycled) it.recycle() }
    }

    // The window can attach while D1 is still the other panel or is powered off.
    // Drawing its contents requires the separate physical-frame check below.
    fun windowSession(displayId: Int): Long =
        if (displayId == 1 && SystemClock.elapsedRealtime() < windowUntil &&
            (!earlyHandoff || animateOutgoing && captureAt != 0L)) session else 0L

    // The capture service already checked physical D0 and the foreground at the
    // shutter. The pose can change while the worker builds the image pyramid.
    fun acquired(ticket: Long) {
        if (ticket > 0 && ticket == captureAt) {
            acquiredAt = ticket
            if (postedOnOrigin == ticket) LiveAngles.handoffReady()
        }
    }

    private fun onOrigin(source: GlassFrame, display: Display?, innerPanel: Boolean): Boolean =
        earlyHandoff && moving && animateOutgoing && captureAt > 0 && originSlot == (if (innerPanel) 1 else 0) &&
            source.physicalId == physical && source.matchesLivePrimary(display, captureAt)

    fun primaryFramePosted(source: GlassFrame, display: Display?, innerPanel: Boolean, angle: Float) {
        val ticket = captureAt
        if (!angle.isFinite() || !onOrigin(source, display, innerPanel)) return
        lastPrimaryAngle = angle
        lastPrimaryNanos = SystemClock.elapsedRealtimeNanos()
        if (postedOnOrigin == ticket) return
        postedOnOrigin = ticket
        RecoveryLog.add("V2 OUTGOING_PRIMARY_POST session=$session leg=$legStart physical=$physical")
        if (acquiredAt == ticket || capturedAt == ticket) LiveAngles.handoffReady()
    }

    fun needsSourceCommit(leg: Long, source: GlassFrame, display: Display?, innerPanel: Boolean): Boolean =
        leg > 0 && leg == legStart && committedOnOrigin != captureAt && onOrigin(source, display, innerPanel)

    fun sourceCommitted(leg: Long, source: GlassFrame, display: Display?, innerPanel: Boolean) {
        if (!needsSourceCommit(leg, source, display, innerPanel)) return
        committedOnOrigin = captureAt
        RecoveryLog.add("V2 OUTGOING_GLASS_COMMIT leg=$leg physical=$physical")
        LiveAngles.handoffReady()
    }

    // The physical hinge has one pose while Android changes logical display numbers.
    fun continuePrimaryAngle(raw: Float, now: Long, smoothing: Float): Float =
        if (postedOnOrigin == captureAt && captureAt > 0 && lastPrimaryNanos > 0 && now >= lastPrimaryNanos)
            FrameSmoothing.liveStep(lastPrimaryAngle, raw, (now - lastPrimaryNanos) / 1_000_000f, smoothing)
        else raw

    fun primaryAllowed(display: Display?, w: Int, h: Int): Boolean =
        !earlyHandoff || session == 0L || SystemClock.elapsedRealtime() < windowUntil &&
            originSlot in 0..1 &&
            (PanelIdentity.nativePrimaryMatches(display, 1 - originSlot, w, h, session) ||
                animateOutgoing && PanelIdentity.nativePrimaryMatches(display, originSlot, w, h, session))

    // Outer window bounds lag a native remap. Pixel eligibility belongs to the
    // selected renderer, which validates its own view and capture dimensions.
    fun primaryHostAllowed(display: Display?): Boolean {
        val native = Point()
        display?.getRealSize(native)
        return primaryAllowed(display, native.x, native.y)
    }

    // The same verified capture may start the glass on D0 before this physical
    // panel moves to D1. Never install it as the global live capture.
    fun sourceForPrimary(display: Display?, live: GlassFrame?): GlassFrame? {
        val raw = startupFrame ?: return live
        if (!earlyHandoff || !moving || !animateOutgoing || captureAt <= 0L ||
            SystemClock.elapsedRealtime() >= startupUntil || raw.physicalId != physical ||
            live?.matchesLivePrimary(display, captureAt) == true) return live
        return if (raw.matchesLivePrimary(display, captureAt) &&
            PanelIdentity.nativePrimaryMatches(display, originSlot, raw.width, raw.height, captureAt)) raw else live
    }

    // This paint contains no captured pixels. It still belongs to one confirmed
    // native renderer and the current leg, including direction changes mid-fold.
    fun startupShadeAllowed(display: Display?, inner: Boolean, width: Int, height: Int, rotation: Int): Boolean {
        if (!earlyHandoff || !moving || session == 0L || originSlot !in 0..1 || display?.rotation != rotation) return false
        val slot = if (inner) 1 else 0
        val now = SystemClock.elapsedRealtime()
        return (slot != originSlot || animateOutgoing) && legStart >= session && now >= legStart && now < windowUntil &&
            (animateOutgoing || now - legStart < LiveV2SourcePolicy.STARTUP_LAYER_MS) &&
            PanelIdentity.nativePrimaryMatches(display, slot, width, height, legStart)
    }

    // A regular glass sample may arrive before the full-resolution shot. Keep
    // only a complete image acquired on this leg's departing physical D0.
    fun rememberPrimary(frame: GlassFrame, primary: Display?) {
        if (!earlyHandoff || !animateOutgoing || capturedAt != 0L || session == 0L ||
            windowSession(1) == 0L || captureAt == 0L || frame.physicalId != physical ||
            !frame.matchesLivePrimary(primary, captureAt) ||
            !PanelIdentity.nativePrimaryMatches(primary, originSlot, frame.width, frame.height, session)) return
        val pixels = frame.bitmap
        if (pixels.width < 1 || pixels.height < 1 ||
            kotlin.math.abs(pixels.width.toLong() * frame.height - pixels.height.toLong() * frame.width) >
                maxOf(frame.width, frame.height)) return
        liveSource = frame
    }

    fun outgoingGeometry(secondary: Display, w: Int, h: Int): Boolean =
        earlyHandoff && animateOutgoing && moving && windowSession(secondary.displayId) > 0L &&
            originSlot in 0..1 && PanelIdentity.nativeSlot(physical) == originSlot &&
            PanelIdentity.outgoingWindowMapped(secondary, physical, w, h, secondary.rotation, captureAt)

    // The independent producer can paint its hidden first buffer while this
    // physical panel is still D0. Eligibility to show it on D1 is separate.
    fun departingFrame(): GlassFrame? {
        if (!earlyHandoff || !moving || !animateOutgoing || captureAt <= 0L || windowSession(1) == 0L ||
            originSlot !in 0..1 || PanelIdentity.nativeSlot(physical) != originSlot) return null
        val source = (if (originSlot == 1) inner else cover) ?: startupFrame ?: liveSource ?: return null
        return source.takeIf {
            it.physicalId == physical && it.stamp >= captureAt && !it.bitmap.isRecycled &&
                it.width > 0 && it.height > 0
        }
    }

    // Cross-panel previews use only the guarded full-size shutter from this leg.
    // The ordinary continuous glass capture is eligible solely on its own panel.
    fun transferFrame(): GlassFrame? {
        if (!followsNative || !moving || captureAt <= 0L || windowSession(1) == 0L) return null
        val frame = (if (originSlot == 1) inner else cover) ?: startupFrame ?: return null
        return frame.takeIf {
            it.displayId == 0 && it.physicalId == physical && it.stamp >= captureAt &&
                !it.bitmap.isRecycled && it.bitmap.width == it.width && it.bitmap.height == it.height
        }
    }

    fun windowFrame(secondary: Display, w: Int, h: Int): GlassFrame? {
        if (!earlyHandoff) return forDisplay(secondary)?.takeIf { it.width == w && it.height == h }
        if (!outgoingGeometry(secondary, w, h)) return null
        val source = (if (originSlot == 1) inner else cover) ?: liveSource ?: startupFrame ?: return null
        return source.takeIf {
            !it.bitmap.isRecycled && it.stamp >= captureAt &&
                LiveV2SourcePolicy.samePanel(it.physicalId, physical, it.width, it.height, it.rotation, w, h, secondary.rotation)
        }
    }

    fun drawWindowBackdrop(canvas: Canvas, secondary: Display, bounds: Rect, paint: Paint): GlassFrame? {
        if (earlyHandoff && (bounds.left != 0 || bounds.top != 0 ||
            bounds.right != canvas.width || bounds.bottom != canvas.height)) return null
        val source = windowFrame(secondary, bounds.width(), bounds.height()) ?: return null
        if (PanelIdentity.identity(secondary) != source.physicalId) return null
        canvas.drawBitmap(source.bitmap, null, bounds, paint)
        return source
    }

    fun forDisplay(display: Display): GlassFrame? {
        if (cover == null && inner == null) return null
        if (windowSession(display.displayId) == 0L || display.state != Display.STATE_ON ||
            !PanelIdentity.committedOn(display)) return null
        display.getRealSize(displaySize)
        val frame = (if (minOf(displaySize.x, displaySize.y).toFloat() / maxOf(displaySize.x, displaySize.y) > .7f) inner else cover) ?: return null
        return frame.takeIf {
            LiveV2SourcePolicy.samePanel(PanelIdentity.identity(display), frame.physicalId,
                frame.width, frame.height, frame.rotation, displaySize.x, displaySize.y, display.rotation)
        }
    }
}

/** The logical D1 window survives the physical panel exchange and starts transparent. */
internal class LiveV2OutgoingWindow(private val service: StandaloneService, panel: Display, val session: Long) {
    val originSlot = LiveV2Outgoing.originSlot
    private val windowType = WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
    private val context = service.createDisplayContext(panel).createWindowContext(windowType, null)
    private val wm = context.getSystemService(WindowManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val settings = RuntimeSettings.get(context)
    private val smoothing = FrameSmoothing.sanitize(context.getSharedPreferences("standalone", 0)
        .getFloat("smoothing_ms", FrameSmoothing.DEFAULT_MS))
    var draws = 0
        private set
    private var drawnSource: GlassFrame? = null
    private var drawnPanel = ""
    private var commitGeneration = 0L
    private var reportedContent = false
    private var firstAnimatedDrawLeg = 0L
    private var firstOutgoingCommitLeg = 0L
    private var nativeCommitGeneration = -1L
    private var startup: LiveV2StartupLayer? = null
    private var startupAttempt: GlassFrame? = null
    private var commitWatch: GlassFrame? = null
    private val startupChanged: () -> Unit = { updateStartup(); view.invalidate() }
    val hasFrame get() = drawnSource != null
    private val view = object : View(context) {
        private val painter = FrostSurface(context, standardAnimation = true)
        private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        private val bounds = Rect()
        private var visualAngle = Float.NaN
        private var previous = 0L
        private var poseTicket = 0L

        private fun withdrawContent() {
            if (drawnPanel.isNotEmpty() || reportedContent) commitGeneration++
            drawnSource = null
            drawnPanel = ""
            reportedContent = false
        }

        private fun advancePose(raw: Float) {
            if (poseTicket != LiveV2Outgoing.captureAt) {
                visualAngle = Float.NaN
                previous = 0L
                poseTicket = LiveV2Outgoing.captureAt
            }
            if (!LiveAngles.fresh()) {
                previous = 0L
                return
            }
            val now = SystemClock.elapsedRealtimeNanos()
            val dt = if (previous == 0L) 0f else (now - previous) / 1_000_000f
            visualAngle = if (!visualAngle.isFinite() && LiveV2Outgoing.earlyHandoff)
                LiveV2Outgoing.continuePrimaryAngle(raw, now, smoothing)
            else FrameSmoothing.liveStep(visualAngle, raw, dt, smoothing)
            previous = now
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            updateStartup()
            RecoveryLog.add("V2 OUTGOING_WINDOW_ATTACHED session=$session D1State=${display?.state} elapsedMs=${SystemClock.elapsedRealtime()-session}")
        }

        override fun onSizeChanged(w: Int, h: Int, oldWidth: Int, oldHeight: Int) {
            bounds.set(0, 0, w, h)
            painter.layout(0, 0, w, h)
            updateStartup()
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            val target = display
            val owned = target != null && originSlot == LiveV2Outgoing.originSlot &&
                session == LiveV2Outgoing.windowSession(1) && power.isInteractive && !keyguard.isKeyguardLocked &&
                settings.getBoolean("enabled", false) && settings.getBoolean("cover_preview", true) &&
                FoldingModeSettings.standaloneLiveV2(settings) && RuntimeConsent.ready(context)
            if (owned && target?.state == Display.STATE_ON && LiveV2Outgoing.earlyHandoff &&
                LiveV2Outgoing.moving && LiveAngles.effectAllowed && LiveAngles.fresh() && LiveAngles.poseAvailable()) {
                postInvalidateOnAnimation()
            }
            val raw = LiveAngles.currentAngle()
            val poseAvailable = raw.isFinite() && LiveAngles.effectAllowed && LiveAngles.poseAvailable()
            val source = if (owned && target != null && (!LiveV2Outgoing.earlyHandoff || poseAvailable)) {
                LiveV2Outgoing.drawWindowBackdrop(canvas, target, bounds, paint)
            } else null
            val panelId = target?.let(PanelIdentity::identity).orEmpty()
            if (source == null || target == null || source.bitmap.isRecycled || panelId != source.physicalId) {
                if (source != null) canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                if (owned && poseAvailable && target != null && LiveAngles.fresh() && canvas.width == width &&
                    canvas.height == height && LiveV2Outgoing.outgoingGeometry(target, width, height)) {
                    advancePose(raw)
                    painter.drawOutgoingShade(canvas, raw, visualAngle, originSlot == 1, target.rotation)
                }
                withdrawContent()
                if (!LiveV2Outgoing.earlyHandoff || !owned || !LiveV2Outgoing.moving) {
                    poseTicket = 0L
                    visualAngle = Float.NaN
                    previous = 0L
                }
                return
            }
            if (drawnPanel != panelId || drawnSource?.physicalId != source.physicalId) {
                reportedContent = false
                commitGeneration++
                drawnPanel = panelId
                RecoveryLog.add("V2 SECONDARY_DRAW session=$session panel=$panelId source=${source.physicalId} ownFrame=true view=${width}x$height")
            }
            if (LiveV2Outgoing.moving && poseAvailable) advancePose(raw)
            val animate = visualAngle.isFinite() && raw.isFinite() && LiveV2Outgoing.moving &&
                LiveAngles.effectAllowed && LiveAngles.poseAvailable()
            if (LiveV2Outgoing.earlyHandoff && !animate) {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                withdrawContent()
                return
            }
            val inner = minOf(width, height).toFloat() / maxOf(width, height) > .7f
            // The immutable native image can already be projected while its blur
            // levels are being prepared. Both use the same angle and physical view.
            if (animate && (LiveV2Outgoing.earlyHandoff || source.levels.isNotEmpty())) {
                painter.configureStandardSnapshot(source, raw, visualAngle, inner, target.rotation)
                if (LiveV2Outgoing.earlyHandoff) {
                    if (!painter.drawOverOutgoingImage(canvas)) {
                        canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                        painter.drawOutgoingShade(canvas, raw, visualAngle, inner, target.rotation)
                        withdrawContent()
                        return
                    }
                    FrameTelemetry.secondaryDraw(session, LiveV2Outgoing.captureAt, inner, SystemClock.elapsedRealtimeNanos())
                    if (firstAnimatedDrawLeg != LiveV2Outgoing.captureAt) {
                        firstAnimatedDrawLeg = LiveV2Outgoing.captureAt
                        FoldDiagnostics.event("RENDERER", "V2 OUTGOING_D1_DRAW leg=$firstAnimatedDrawLeg physical=$panelId")
                    }
                } else painter.drawEmbedded(canvas)
            }
            drawnSource = source
            draws++
            if (LiveV2Outgoing.earlyHandoff && !reportedContent && isHardwareAccelerated) {
                reportedContent = true
                val generation = commitGeneration
                val ticketAtDraw = LiveV2Outgoing.captureAt
                val primaryAtDraw = PanelIdentity.pairedPrimary(target, width, height, session)
                viewTreeObserver.registerFrameCommitCallback {
                    val stillOwned = generation == commitGeneration && session == LiveV2Outgoing.windowSession(1) &&
                        isAttachedToWindow && power.isInteractive && !keyguard.isKeyguardLocked &&
                        PanelIdentity.identity(target) == panelId && LiveV2Outgoing.physical == panelId &&
                        LiveV2Outgoing.captureAt == ticketAtDraw
                    if (stillOwned && firstAnimatedDrawLeg == ticketAtDraw &&
                        LiveV2Outgoing.outgoingGeometry(target, width, height)) {
                        nativeCommitGeneration = generation
                        if (firstOutgoingCommitLeg != ticketAtDraw) {
                            firstOutgoingCommitLeg = ticketAtDraw
                            FoldDiagnostics.event("RENDERER", "V2 OUTGOING_D1_COMMIT leg=$ticketAtDraw physical=$panelId")
                        }
                    }
                    if (stillOwned && primaryAtDraw.isNotEmpty() && PanelIdentity.pairedPrimary(target, width, height, session) == primaryAtDraw) {
                        FrameTelemetry.secondaryCommit(session, inner, SystemClock.elapsedRealtime())
                    } else if (generation == commitGeneration) reportedContent = false
                }
            }
            if (source === startupAttempt && commitWatch !== source && startup != null && isHardwareAccelerated) {
                commitWatch = source
                viewTreeObserver.registerFrameCommitCallback {
                    if (commitWatch === source && drawnSource === source) {
                        // D1 can clear again as Android reconciles sizes and identity.
                        // Leave its verified frame underneath until the bounded startup ends.
                        RecoveryLog.add("V2 STARTUP_WINDOW_COMMIT session=$session elapsedMs=${SystemClock.elapsedRealtime()-session}")
                    } else if (commitWatch === source) commitWatch = null
                }
            }
        }

        override fun onDetachedFromWindow() {
            stopStartup()
            drawnSource = null
            painter.releaseEmbedded()
            super.onDetachedFromWindow()
        }
    }


    private fun updateStartup() {
        val source = LiveV2Outgoing.startupFrame
        if (source == null || LiveV2Outgoing.windowSession(1) != session) {
            stopStartup()
            return
        }
        if (startupAttempt !== source) {
            stopStartup()
            startupAttempt = source
            if (SystemClock.elapsedRealtime() >= LiveV2Outgoing.startupUntil) return
            startup = LiveV2Outgoing.ensurePresentation(context)
        }
        startup?.attach(view.rootSurfaceControl)
    }

    private fun stopStartup() {
        LiveV2Outgoing.releasePresentation(startup)
        startup = null
        startupAttempt = null
        commitWatch = null
    }

    fun hasCommittedNativeFrame(ticket: Long): Boolean {
        val target = view.display ?: return false
        return ticket > 0L && ticket == firstOutgoingCommitLeg && nativeCommitGeneration == commitGeneration && drawnSource != null &&
            view.isAttachedToWindow && LiveV2Outgoing.outgoingGeometry(target, view.width, view.height)
    }

    private var layout: WindowManager.LayoutParams? = null

    private fun sizeForDepartingPanel(params: WindowManager.LayoutParams): Boolean {
        val frame = LiveV2Outgoing.departingFrame()
        val target = view.display
        val fixed = frame != null && (target == null || PanelIdentity.identity(target) != frame.physicalId ||
            target.rotation == frame.rotation)
        val width = if (fixed) frame!!.width else WindowManager.LayoutParams.MATCH_PARENT
        val height = if (fixed) frame!!.height else WindowManager.LayoutParams.MATCH_PARENT
        if (width == params.width && height == params.height) return false
        params.width = width
        params.height = height
        val flag = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        params.flags = if (fixed) params.flags or flag else params.flags and flag.inv()
        return true
    }

    fun show() {
        val flags = WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED
        val params = WindowManager.LayoutParams(-1, -1, windowType, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            windowAnimations = 0
            dimAmount = 0f
            preferredRefreshRate = 120f
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "Duo V2 outgoing native frame"
        }
        view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        sizeForDepartingPanel(params)
        wm.addView(view, params)
        layout = params
        LiveV2Outgoing.onStartupFrameChanged = startupChanged
        updateStartup()
        scheduleExpiry()
    }

    val added get() = view.parent != null

    private val main = Handler.createAsync(Looper.getMainLooper())
    private var scheduledExpiry = 0L
    private val expiry = Runnable {
        scheduledExpiry = 0L
        if (LiveV2Outgoing.windowSession(1) == session) scheduleExpiry() else close()
    }

    // The reader can stop delivering entirely. Remove even the last submitted
    // buffer when the shell's absolute ownership deadline passes.
    private fun scheduleExpiry() {
        val until = LiveV2Outgoing.windowUntil
        if (scheduledExpiry != 0L && scheduledExpiry <= until) return
        main.removeCallbacks(expiry)
        scheduledExpiry = until
        main.postDelayed(expiry, (until - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
    }

    fun refresh() {
        scheduleExpiry()
        layout?.let { if (added && sizeForDepartingPanel(it)) wm.updateViewLayout(view, it) }
        updateStartup()
        view.invalidate()
    }

    fun redrawMapped(): Boolean {
        val target = view.display ?: return false
        if (!view.isAttachedToWindow || session != LiveV2Outgoing.windowSession(1) || originSlot != LiveV2Outgoing.originSlot) return false
        val native = Point()
        target.getRealSize(native)
        if (!LiveV2Outgoing.outgoingGeometry(target, native.x, native.y)) return false
        if (view.width != native.x || view.height != native.y) view.requestLayout()
        view.invalidate()
        return true
    }

    fun close() {
        commitGeneration++
        if (LiveV2Outgoing.onStartupFrameChanged === startupChanged) LiveV2Outgoing.onStartupFrameChanged = null
        stopStartup()
        main.removeCallbacks(expiry)
        scheduledExpiry = 0L
        if (view.parent != null) runCatching { wm.removeViewImmediate(view) }
        layout = null
        drawnSource = null
    }
}
