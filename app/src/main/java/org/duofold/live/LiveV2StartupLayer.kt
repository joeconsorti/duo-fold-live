package org.duofold.live

import android.app.KeyguardManager
import android.content.Context
import android.graphics.Color
import android.graphics.ColorSpace
import android.graphics.HardwareBufferRenderer
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RenderNode
import android.hardware.DataSpace
import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.AttachedSurfaceControl
import android.view.Display
import android.view.SurfaceControl
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** One immutable frame beneath the normal animation in the secure D1 window. */
internal class LiveV2StartupLayer @JvmOverloads constructor(
    context: Context,
    private val session: Long,
    private val frame: GlassFrame,
    initialDeadline: Long,
    private val onPrimaryReady: (Bundle) -> Boolean,
    private val earlyHandoff: Boolean = false
) : AutoCloseable {
    private val displays = context.getSystemService(DisplayManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val keyguard = context.getSystemService(KeyguardManager::class.java)
    private val app = context.applicationContext
    private val settings = RuntimeSettings.get(app)
    private val maximumDeadline = session + LiveV2SourcePolicy.MAX_LAYER_AGE_MS
    @Volatile private var deadline = minOf(initialDeadline, maximumDeadline)
    private val main = Handler.createAsync(Looper.getMainLooper())
    private val expiry = Runnable { expireIfDue() }
    private val layer = SurfaceControl.Builder().setName("Duo V2 startup source")
        .setBufferSize(frame.width, frame.height).setFormat(PixelFormat.RGBA_8888).setHidden(true).build()
    private var parentSubmitted = false
    private var parentCommitted = false
    private var bufferSubmittedAt = 0L
    private var bufferCommitted = false
    private var gpuReady = false
    private var observing = false
    private var visible = false
    @Volatile private var closed = false
    private var firstPrimaryHint = true
    @Volatile private var primaryPosted = false
    @Volatile private var primaryReported = false

    companion object {
        private val worker = ScheduledThreadPoolExecutor(1) { job ->
            Thread(job, "Duo V2 startup frame").apply { isDaemon = true }
        }.apply {
            setKeepAliveTime(1, TimeUnit.SECONDS)
            allowCoreThreadTimeOut(true)
        }
    }

    init {
        main.postDelayed(expiry, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(1))
        worker.execute(::renderSource)
        if (earlyHandoff) observeMapping()
    }

    @Synchronized private fun observeMapping() {
        if (closed || observing) return
        observing = true
        worker.execute(::checkMapping)
    }

    @Synchronized private fun expireIfDue() {
        if (closed) return
        val remaining = deadline - SystemClock.elapsedRealtime()
        if (remaining <= 0) close() else main.postDelayed(expiry, remaining)
    }

    @Synchronized fun updateDeadline(until: Long) {
        val next = minOf(until, maximumDeadline)
        if (closed || deadline == next) return
        if (SystemClock.elapsedRealtime() >= deadline) { close(); return }
        deadline = next
        main.removeCallbacks(expiry)
        expireIfDue()
    }

    @Synchronized fun readySession(): Long =
        if (!closed && bufferCommitted && parentCommitted && SystemClock.elapsedRealtime() < deadline) session else 0

    // A sleeping peer does not need to scan out or attach a window to finish GPU work.
    // Visibility still requires both compositor callbacks and the verified D1 mapping.
    @Synchronized fun stagedSession(): Long =
        if (!closed && gpuReady && SystemClock.elapsedRealtime() < deadline) session else 0L

    @Synchronized fun needsRootSession(): Long {
        val now = SystemClock.elapsedRealtime()
        if (closed || now >= deadline || (bufferCommitted && parentCommitted)) return 0
        // A sleeping window can accept a transaction yet delay both callbacks.
        // This reports a delayed parent independently of the GPU preparation signal.
        val waitingForParent = bufferCommitted && !parentCommitted
        val stalled = bufferSubmittedAt > 0 && now - bufferSubmittedAt >= 32
        if (!waitingForParent && !stalled) return 0
        return if (displays.getDisplay(1)?.state == Display.STATE_OFF) session else 0
    }

    // Only the UI thread asks an AttachedSurfaceControl for a reparent transaction.
    // The hidden buffer can be prepared even if Android has not created this parent yet.
    @Synchronized fun attach(root: AttachedSurfaceControl?) {
        if (closed || parentSubmitted || root == null) return
        try {
            val transaction = root.buildReparentTransaction(layer) ?: return
            parentSubmitted = true
            transaction.use {
                it.setLayer(layer, -1).addTransactionCommittedListener(worker) { committed(parent = true) }.apply()
            }
        } catch (e: Exception) { unavailable(e) }
    }

    private fun renderSource() {
        if (closed) return
        try {
            val usage = HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or
                HardwareBuffer.USAGE_COMPOSER_OVERLAY
            val buffer = HardwareBuffer.create(frame.width, frame.height, HardwareBuffer.RGBA_8888, 1, usage)
            try {
                renderSource(buffer)
            } catch (failure: Throwable) {
                buffer.close()
                throw failure
            }
        } catch (e: Exception) { unavailable(e) }
        catch (lowMemory: OutOfMemoryError) { unavailable(lowMemory) }
    }

    private fun renderSource(buffer: HardwareBuffer) {
        val node = RenderNode("Duo V2 outgoing image")
        val renderer = HardwareBufferRenderer(buffer)
        try {
            node.setPosition(0, 0, frame.width, frame.height)
            val canvas = node.beginRecording()
            try {
                canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
                canvas.drawBitmap(frame.bitmap, null, Rect(0, 0, frame.width, frame.height), null)
            } finally { node.endRecording() }
            renderer.setContentRoot(node)
            renderer.obtainRenderRequest().setColorSpace(ColorSpace.get(ColorSpace.Named.SRGB)).draw(worker) { result ->
                try {
                    result.fence.use { fence ->
                        check(result.status == HardwareBufferRenderer.RenderResult.SUCCESS) { "GPU frame status ${result.status}" }
                        if (awaitSource(fence)) submitSource(buffer, fence)
                        else if (!closed) throw IllegalStateException("outgoing GPU fence missed its deadline")
                    }
                } catch (e: Exception) { unavailable(e) }
                catch (lowMemory: OutOfMemoryError) { unavailable(lowMemory) }
                finally { renderer.close(); node.discardDisplayList(); buffer.close() }
            }
        } catch (failure: Throwable) {
            renderer.close()
            node.discardDisplayList()
            throw failure
        }
    }

    // A cancelled fold should release the worker promptly even if its fence never signals.
    private fun awaitSource(fence: SyncFence): Boolean {
        while (!closed) {
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) return false
            if (fence.await(java.time.Duration.ofMillis(minOf(16L, remaining)))) return true
        }
        return false
    }

    @Synchronized private fun submitSource(buffer: HardwareBuffer, fence: SyncFence) {
        if (closed || SystemClock.elapsedRealtime() >= deadline || !allowed()) return
        bufferSubmittedAt = SystemClock.elapsedRealtime()
        SurfaceControl.Transaction().use {
            it.setBuffer(layer, buffer, fence).setDataSpace(layer, DataSpace.DATASPACE_SRGB)
                .addTransactionCommittedListener(worker) { committed(parent = false) }.apply()
        }
        gpuReady = true
        LiveAngles.handoffReady()
        RecoveryLog.add("V2 STARTUP_GPU_STAGED session=$session physical=${frame.physicalId} parentCommitted=$parentCommitted elapsedMs=${SystemClock.elapsedRealtime()-session}")
    }

    @Synchronized private fun committed(parent: Boolean) {
        if (closed || SystemClock.elapsedRealtime() >= deadline) return
        if (!allowed()) { close(); return }
        if (parent) parentCommitted = true else bufferCommitted = true
        if (bufferCommitted && parentCommitted) {
            RecoveryLog.add("V2 STARTUP_BUFFER_READY session=$session physical=${frame.physicalId} elapsedMs=${SystemClock.elapsedRealtime()-session}")
            observeMapping()
        }
    }

    private fun allowed(): Boolean = power.isInteractive && !keyguard.isKeyguardLocked &&
        settings.getBoolean("enabled", false) && FoldingModeSettings.standaloneLiveV2(settings) &&
        settings.getBoolean("cover_preview", true) && RuntimeConsent.ready(app)

    private fun checkMapping() {
        if (closed) return
        try {
            if (SystemClock.elapsedRealtime() >= deadline || !allowed()) { close(); return }
            val beforeRead = deadline
            val sample = LiveAngles.startupPanels(session)
            if (sample == null || sample.getLong("startupSession") != session || !allowed()) { close(); return }
            val now = SystemClock.elapsedRealtime()
            if (now >= sample.getLong("startupUntil") || now >= deadline) { close(); return }
            synchronized(this) {
                if (beforeRead == deadline) updateDeadline(sample.getLong("startupUntil"))
            }
            val destination = PanelIdentity.readyNativePrimary(sample, now)
            if (!primaryReported && !primaryPosted && destination.isNotEmpty() && destination != frame.physicalId) {
                primaryPosted = true
                val deliver = Runnable {
                    try {
                        if (!closed && allowed() && PanelIdentity.currentStartupSample(sample, session, SystemClock.elapsedRealtime()))
                            primaryReported = onPrimaryReady(sample)
                    } finally { primaryPosted = false }
                }
                if (firstPrimaryHint) {
                    firstPrimaryHint = false
                    main.postAtFrontOfQueue(deliver)
                } else main.post(deliver)
            }
            val matches = PanelIdentity.startupSecondaryMapped(sample, session, now, displays.getDisplay(1),
                frame.physicalId, frame.width, frame.height, frame.rotation)
            synchronized(this) {
                if (closed) return
                // A sleeping display can hold the commit notifications until it lights.
                // The early route can enqueue visibility once its secure parent and
                // fenced pixels have been submitted. The empty layer has no fill.
                val submitted = parentSubmitted && gpuReady
                val mapped = matches && submitted &&
                    PanelIdentity.currentStartupSample(sample, session, SystemClock.elapsedRealtime())
                if (mapped != visible) {
                    SurfaceControl.Transaction().use { it.setVisibility(layer, mapped).apply() }
                    visible = mapped
                    if (mapped) RecoveryLog.add("V2 STARTUP_FRAME_ARMED session=$session physical=${frame.physicalId} sampleAt=${sample.getLong("stamp")} D1State=${sample.getBundle("d1")?.getInt("state")}")
                }
            }
            worker.schedule(::checkMapping, 12, TimeUnit.MILLISECONDS)
        } catch (e: Exception) { unavailable(e) }
    }

    private fun unavailable(e: Throwable) {
        if (!closed) RecoveryLog.add("V2 STARTUP_FRAME_UNAVAILABLE session=$session ${e.javaClass.simpleName}: ${e.message}")
        close()
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        main.removeCallbacks(expiry)
        try {
            SurfaceControl.Transaction().use { it.setVisibility(layer, false).setBuffer(layer, null).reparent(layer, null).apply() }
        } catch (e: RuntimeException) {
            RecoveryLog.add("V2 STARTUP_FRAME_CLEANUP session=$session ${e.javaClass.simpleName}")
        } finally { layer.release() }
    }
}
