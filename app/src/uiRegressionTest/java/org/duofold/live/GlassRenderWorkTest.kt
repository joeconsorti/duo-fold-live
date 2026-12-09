package org.duofold.live

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.os.SystemClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Exercise the real windowed-glass painter on transparent and opaque render targets. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GlassRenderWorkTest {
    private class RenderCanvas(val output: Bitmap) : Canvas(output) {
        // Native Skia renders the runtime effect into this bitmap. The framework checks the
        // production hardware-canvas capability before permitting RuntimeShader in a paint.
        override fun isHardwareAccelerated() = true
        var layers = 0
        var clears = 0
        override fun saveLayer(left: Float, top: Float, right: Float, bottom: Float, paint: Paint?): Int {
            layers++
            return super.saveLayer(left, top, right, bottom, paint)
        }
        override fun drawColor(color: Int) {
            clears++
            super.drawColor(color)
        }
        override fun drawColor(color: Int, mode: PorterDuff.Mode) {
            clears++
            super.drawColor(color, mode)
        }
    }

    @Test fun bothPanelsDrawDirectlyWithTheOriginalAlphaAndBackdrop() {
        val app = RuntimeEnvironment.getApplication()
        val angle = LiveAngles::class.java.getDeclaredField("angle").apply { isAccessible = true }
        val stamp = LiveAngles::class.java.getDeclaredField("last").apply { isAccessible = true }
        val oldAngle = angle.getFloat(null)
        val oldStamp = stamp.getLong(null)
        DiagnosticWindow.setDeadline(Long.MAX_VALUE)
        RecoveryLog.init(app)
        val painter = FrostSurface(app, standardAnimation = true)
        val width = 96
        val height = 64
        painter.layout(0, 0, width, height)
        val pixels = IntArray(width * height) { i ->
            Color.rgb(30 + i % width * 2, 50 + i / width * 2, 220)
        }
        val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        val frame = GlassFrame(bitmap, width, height, SystemClock.elapsedRealtime())
        val overlayPixels = IntArray(pixels.size)
        val opaquePixels = IntArray(pixels.size)
        val baselineComparison = java.util.zip.CRC32()
        var overlayPasses = 0
        var overlayClears = 0
        var backdropClears = 0
        try {
            for (inner in listOf(false, true)) for (rotation in 0..3) for (pose in listOf(20f, 60f, 72f, 85f, 112f, 172f)) {
                angle.setFloat(null, pose)
                stamp.setLong(null, SystemClock.elapsedRealtime())
                val overlay = RenderCanvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
                val opaque = RenderCanvas(Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888))
                val drawn = painter.drawLiveOverlay(overlay, frame, pose, pose, inner, rotation)
                assertTrue("overlay $inner/$rotation/$pose: ${RecoveryLog.report()}", drawn)
                painter.configureStandardSnapshot(frame, pose, pose, inner, rotation)
                assertTrue(painter.drawComposite(opaque, frame, FoldFrameStyle.STANDARD))
                overlay.output.getPixels(overlayPixels, 0, width, 0, 0, width, height)
                opaque.output.getPixels(opaquePixels, 0, width, 0, 0, width, height)
                assertTrue("opaque snapshot background", opaquePixels.all { Color.alpha(it) == 255 })
                if (inner && pose == 172f) assertTrue("reveal the native application", overlayPixels.all { it == 0 })
                if (inner && pose <= 60f) {
                    val (x, y) = when (rotation) {
                        1 -> width / 2 to 3 * height / 4
                        2 -> 3 * width / 4 to height / 2
                        3 -> width / 2 to height / 4
                        else -> width / 4 to height / 2
                    }
                    assertEquals("covered inner half", Color.BLACK, overlayPixels[y * width + x])
                }
                for (output in arrayOf(overlayPixels, opaquePixels)) for (pixel in output) {
                    baselineComparison.update(pixel ushr 24)
                    baselineComparison.update(pixel ushr 16)
                    baselineComparison.update(pixel ushr 8)
                    baselineComparison.update(pixel)
                }
                overlayPasses += overlay.layers
                overlayClears += overlay.clears
                backdropClears += opaque.clears
                overlay.output.recycle()
                opaque.output.recycle()
            }
            println("48 overlay + 48 backdrop frames: layers=$overlayPasses overlayClears=$overlayClears backdropClears=$backdropClears crc32=${baselineComparison.value}")
            assertEquals(0, overlayPasses)
            assertEquals(0, overlayClears)
            assertEquals(48, backdropClears)
        } finally {
            DiagnosticWindow.setDeadline(0)
            painter.releaseEmbedded()
            bitmap.recycle()
            angle.setFloat(null, oldAngle)
            stamp.setLong(null, oldStamp)
        }
    }
}
