package org.duofold.live

import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.Region
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Binder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Choreographer
import android.view.Display
import android.view.SurfaceControl
import android.view.SurfaceControlViewHost
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View

/** One independently sized, secure buffer producer for a physical fold panel. */
internal class LiveV2DepartingHost @JvmOverloads constructor(
    private val service: StandaloneService,
    val ticket: Long,
    private val first: GlassFrame,
    destination: Bundle? = null
) : AutoCloseable, SurfaceHolder.Callback, Choreographer.FrameCallback {
    private val stroke = LiveV2Outgoing.session
    private val leg = LiveV2Outgoing.legStart
    private val incoming = destination != null
    private val physical = destination?.getString("id") ?: first.physicalId
    private val rotation = destination?.getInt("r") ?: first.rotation
    private val inner = if (incoming) LiveV2Outgoing.originSlot == 0 else LiveV2Outgoing.originSlot == 1
    private val bounds = Rect(0, 0, destination?.getInt("w") ?: first.width, destination?.getInt("h") ?: first.height)
    private val previousPeer = if (!incoming && LiveV2Outgoing.followsNative)
        PanelIdentity.transitionPanel(first.physicalId, ticket, true)?.takeIf { it.getInt("display") == 1 }
    else null
    private val displays = service.getSystemService(DisplayManager::class.java)
    private val settings = RuntimeSettings.get(service)
    private val smoothing = FrameSmoothing.sanitize(service.getSharedPreferences("standalone", 0)
        .getFloat("smoothing_ms", FrameSmoothing.DEFAULT_MS))
    private val main = Handler.createAsync(Looper.getMainLooper())
    private val clock = Choreographer.getInstance()
    private val imagePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var owner: SurfaceControlViewHost? = null
    private var content: SurfaceControlViewHost.SurfacePackage? = null
    private val displayParents = arrayOfNulls<SurfaceControl>(2)
    private var pixels: SurfaceView? = null
    private var painter: FrostSurface? = null
    private var generation = 0L
    fun matchesGeometry(panel: Bundle) = rotation == panel.getInt("r") &&
        bounds.width() == panel.getInt("w") && bounds.height() == panel.getInt("h")

    private var available = false
    private var bufferFormat = 0
    private var attachedDisplay = -1
    private var posted = false
    private var committed = false
    private var placementRevision = 0L
    private var placementCommitted = false
    private var hadCommittedPreview = false
    private var waitingForCommit = false
    private var scheduled = false
    private var closed = false
    private var expiry = 0L
    private var visual = Float.NaN
    private var previous = 0L
    var visible = false
        private set

    fun start() {
        val primary = requireNotNull(displays.getDisplay(Display.DEFAULT_DISPLAY))
        // Render on the lit primary's frame clock. D1 can still be asleep and have the other size.
        val context = service.createDisplayContext(primary).createWindowContext(
            android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, null)
        painter = FrostSurface(context, standardAnimation = true).also { it.layout(0, 0, bounds.width(), bounds.height()) }
        val surface = SurfaceView(context).apply {
            setSecure(true)
            setZOrderOnTop(true)
            setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            holder.setFormat(PixelFormat.TRANSLUCENT)
            holder.setFixedSize(bounds.width(), bounds.height())
            holder.addCallback(this@LiveV2DepartingHost)
        }
        pixels = surface
        val host = SurfaceControlViewHost(context, primary, Binder())
        owner = host
        host.setView(surface, bounds.width(), bounds.height())
        val pkg = requireNotNull(host.surfacePackage)
        content = pkg
        if (incoming) {
            GlassFrames.surface(this, pkg.surfaceControl)
            // The same buffer will move between these two parents. Register them
            // before waking D1 so a WM attachment is not on the remap's critical path.
            for (logical in displayParents.indices) {
                if (displays.getDisplay(logical) != null) prepareParent(logical)
            }
        }
        SurfaceControl.Transaction().use { it.setAlpha(pkg.surfaceControl, 0f).apply() }
        refresh()
    }

    fun returning() = incoming && !closed && service.acceptsLiveV2PreviewReturn(stroke, leg, inner)

    fun coversAppHandoff(requestedLeg: Long) =
        incoming && leg == requestedLeg && hadCommittedPreview && current()

    private fun prepareParent(logical: Int): SurfaceControl {
        displayParents[logical]?.let { return it }
        val parent = SurfaceControl.Builder().setName("Duo incoming preview parent D$logical")
            .setHidden(true).build()
        displayParents[logical] = parent
        service.attachAccessibilityOverlayToDisplay(logical, parent)
        return parent
    }

    private fun current() = !closed && settings.getBoolean("cover_preview", true) &&
        (returning() || ticket == LiveV2Outgoing.captureAt &&
            LiveV2Outgoing.windowSession(1) == stroke && LiveV2Outgoing.moving &&
            service.acceptsLiveV2Capture(stroke) && (!incoming || LiveV2Outgoing.followsNative))

    private fun destinationDisplay(): Int {
        val panel = PanelIdentity.transitionPanel(first.physicalId, ticket, false) ?: return -1
        return if (physical == panel.getString("id") && rotation == panel.getInt("r")) panel.getInt("display") else -1
    }

    private fun mapped() = if (incoming) attachedDisplay >= 0 && destinationDisplay() == attachedDisplay
        else PanelIdentity.departingSurfaceMapped(physical, bounds.width(), bounds.height(), rotation, ticket, previousPeer)

    private fun bufferReady(ready: Boolean) {
        if (incoming) LiveV2Outgoing.peerBuffer(ticket, ready, ready && committed && placementCommitted)
        else if (ready) LiveV2Outgoing.departingBufferReady(ticket) else LiveV2Outgoing.departingBufferLost(ticket)
    }

    private fun setVisible(show: Boolean, parent: SurfaceControl? = null) {
        if (visible == show && parent == null) return
        val layer = content?.surfaceControl ?: return
        val revision = ++placementRevision
        placementCommitted = false
        SurfaceControl.Transaction().use { tx ->
            if (parent != null) {
                tx.reparent(layer, parent).setVisibility(layer, true)
                tx.setLayer(parent, 1).setVisibility(parent, true)
            }
            tx.setAlpha(layer, if (show) 1f else 0f)
            if (incoming && show) tx.addTransactionCommittedListener({ main.post(it) }) {
                if (revision == placementRevision && visible && current()) {
                    placementCommitted = true
                    refresh()
                }
            }
            tx.apply()
        }
        visible = show
        if (incoming && !show) bufferReady(false)
        if (show) FoldDiagnostics.event("RENDERER", if (incoming)
            "V2 INCOMING_PREVIEW_SHOW leg=$ticket physical=$physical D$attachedDisplay"
            else "V2 DEPARTING_SURFACE_SHOW leg=$ticket physical=$physical")
    }

    fun refresh() {
        if (closed) return
        try {
            updateAttachment()
        } catch (failure: RuntimeException) {
            RecoveryLog.add("V2 panel attachment unavailable: ${failure.javaClass.simpleName}")
            close()
        }
    }

    private fun updateAttachment() {
        if (!current()) { close(); return }
        val layer = content?.surfaceControl ?: return
        val logical = if (incoming) destinationDisplay() else 1
        val hasDisplay = logical >= 0 && displays.getDisplay(logical) != null
        var parent: SurfaceControl? = null
        if (!hasDisplay && attachedDisplay >= 0) {
            setVisible(false)
            // Samsung can briefly publish duplicate or missing IDs for two
            // existing displays. Hide the content but retain its parent and buffer
            // so the next authoritative mapping needs at most one attachment.
            if (displays.getDisplay(attachedDisplay) == null) {
                val oldParent = displayParents[attachedDisplay]
                SurfaceControl.Transaction().use { tx ->
                    tx.reparent(layer, null)
                    if (oldParent != null) tx.reparent(oldParent, null)
                    tx.apply()
                }
                oldParent?.release()
                displayParents[attachedDisplay] = null
                attachedDisplay = -1
            }
            bufferReady(false)
        } else if (hasDisplay && attachedDisplay != logical) {
            pixels?.rootSurfaceControl?.let { root ->
                root.setTouchableRegion(Region())
                // Move the existing buffer and set its alpha in the same transaction.
                val previousDisplay = attachedDisplay
                if (incoming) parent = prepareParent(logical)
                else service.attachAccessibilityOverlayToDisplay(logical, layer)
                attachedDisplay = logical
                if (incoming && previousDisplay >= 0) {
                    FoldDiagnostics.event("RENDERER", "V2 INCOMING_PREVIEW_REATTACHED leg=$leg physical=$physical from=D$previousDisplay to=D$logical")
                }
                if (posted && !incoming) bufferReady(true)
            }
        }
        val tail = returning()
        val pose = tail || LiveAngles.effectAllowed && LiveAngles.poseAvailable()
        val covered = if (incoming) LiveV2Outgoing.releasePreviewLeg == leg && !tail else service.departingWindowReady(ticket)
        setVisible(attachedDisplay >= 0 && available && posted && pose && mapped() && !covered, parent)
        if (incoming) {
            if (visible && committed && placementCommitted) hadCommittedPreview = true
            bufferReady(visible && attachedDisplay == 1)
        }
        if (available && pose && (!posted || visible && committed && LiveAngles.fresh() && displays.getDisplay(attachedDisplay)?.state == Display.STATE_ON) && !scheduled) {
            scheduled = true
            clock.postFrameCallback(this)
        }
        val until = if (tail) service.previewReturnDeadline() else LiveV2Outgoing.windowUntil
        if (expiry == 0L || until < expiry) {
            main.removeCallbacks(expire)
            expiry = until
            main.postDelayed(expire, (until - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
        }
    }

    private val expire = Runnable { expiry = 0L; if (!closed) refresh() }

    override fun surfaceCreated(holder: SurfaceHolder) = Unit
    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (closed) return
        val fits = width == bounds.width() && height == bounds.height()
        if (!fits || !available || bufferFormat != format) invalidateBuffer()
        bufferFormat = format
        available = fits
        refresh()
    }
    override fun surfaceDestroyed(holder: SurfaceHolder) {
        available = false
        invalidateBuffer()
    }

    private fun invalidateBuffer() {
        generation++
        hadCommittedPreview = false
        posted = false
        committed = false
        waitingForCommit = false
        bufferReady(false)
        setVisible(false)
    }

    override fun doFrame(frameTimeNanos: Long) {
        scheduled = false
        if (!current()) { close(); return }
        val surface = pixels ?: return
        val renderer = painter ?: return
        val tail = returning()
        val frame = if (incoming) LiveV2Outgoing.transferFrame() ?: first.takeIf { tail } else LiveV2Outgoing.departingFrame()
        val raw = LiveAngles.currentAngle()
        if (!available || frame == null || frame.bitmap.isRecycled || !raw.isFinite() || (!tail && (!LiveAngles.effectAllowed || !LiveAngles.poseAvailable())) ||
            frame.physicalId != first.physicalId || frame.rotation != first.rotation ||
            frame.width != first.width || frame.height != first.height) {
            hadCommittedPreview = false
            setVisible(false)
            return
        }
        if (visible && !mapped()) setVisible(false)
        if (posted && !visible) return
        val first = !posted
        try {
            val canvas = surface.holder.lockHardwareCanvas()
            try {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                if (canvas.width != bounds.width() || canvas.height != bounds.height()) {
                    invalidateBuffer()
                    return
                }
                val now = SystemClock.elapsedRealtimeNanos()
                visual = if (previous == 0L) LiveV2Outgoing.continuePrimaryAngle(raw, now, smoothing)
                    else FrameSmoothing.liveStep(visual, raw, (now - previous) / 1_000_000f, smoothing)
                previous = now
                renderer.configureStandardSnapshot(frame, raw, visual, inner, rotation)
                val drawn = if (incoming) {
                    renderer.drawTransferPreview(canvas, frame)
                } else {
                    canvas.drawBitmap(frame.bitmap, null, bounds, imagePaint)
                    renderer.drawOverOutgoingImage(canvas)
                }
                if (!drawn) {
                    canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                    renderer.drawOutgoingShade(canvas, raw, visual, inner, rotation)
                    invalidateBuffer()
                    return
                }
                if (first && !waitingForCommit) {
                    val epoch = generation
                    waitingForCommit = true
                    // This listener travels with this secure SurfaceView's next buffer.
                    // A parent View traversal cannot acknowledge the outgoing pixels.
                    val transaction = SurfaceControl.Transaction()
                    try {
                        transaction.addTransactionCommittedListener({ main.post(it) }) {
                            if (epoch == generation && available && current()) {
                                waitingForCommit = false
                                committed = true
                                FoldDiagnostics.event("RENDERER", if (incoming)
                                    "V2 INCOMING_PREVIEW_COMMIT leg=$ticket physical=$physical"
                                    else "V2 DEPARTING_BUFFER_COMMIT leg=$ticket physical=$physical")
                                refresh()
                            }
                        }
                        // On success Android owns the transaction.
                        surface.applyTransactionToFrame(transaction)
                    } catch (failure: RuntimeException) {
                        transaction.close()
                        throw failure
                    }
                }
                if (visible && !incoming) FrameTelemetry.secondaryDraw(stroke, ticket, inner, now)
            } finally {
                surface.holder.unlockCanvasAndPost(canvas)
            }
            if (first && current()) {
                // OFF can delay latch callbacks until after the remap. The full-size
                // buffer has already been queued, and its acquire fence follows it.
                posted = true
                if (attachedDisplay >= 0 && !incoming) bufferReady(true)
                refresh()
            }
        } catch (failure: RuntimeException) {
            RecoveryLog.add("V2 departing surface draw unavailable: ${failure.javaClass.simpleName}")
            close()
            return
        }
        if (visible && LiveAngles.fresh()) refresh()
    }

    override fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(expire)
        clock.removeFrameCallback(this)
        generation++
        posted = false
        committed = false
        bufferReady(false)
        runCatching { setVisible(false) }
        visible = false
        pixels?.holder?.removeCallback(this)
        pixels = null
        content?.let { pkg ->
            runCatching { SurfaceControl.Transaction().use { it.reparent(pkg.surfaceControl, null).apply() } }
            if (incoming) GlassFrames.surface(this, null)
            pkg.release()
        }
        content = null
        for (parent in displayParents.filterNotNull()) {
            runCatching { SurfaceControl.Transaction().use { it.reparent(parent, null).apply() } }
            parent.release()
        }
        displayParents.fill(null)
        owner?.release()
        owner = null
        painter?.releaseEmbedded()
        painter = null
    }
}
