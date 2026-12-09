package org.duofold.live

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.SystemClock
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.zip.CRC32
import kotlin.math.ceil
import kotlin.math.floor

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class IncomingRasterWorkTest {
    private class Target(val pixels: Bitmap, val w: Int, val h: Int) : Canvas(pixels) {
        val scaleX = pixels.width.toFloat() / w
        val scaleY = pixels.height.toFloat() / h
        var shaded = 0L
        init { scale(scaleX, scaleY) }
        override fun isHardwareAccelerated() = true
        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            if (paint.shader is RuntimeShader) {
                shaded += (ceil(right * scaleX) - floor(left * scaleX)).toLong() *
                    (ceil(bottom * scaleY) - floor(top * scaleY)).toLong()
            }
            super.drawRect(left, top, right, bottom, paint)
        }
    }

    @Test fun incomingOnReversalPreservesEveryPixelAtNativeAndScaledResolution() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("standalone", 0)
        val angle = LiveAngles::class.java.getDeclaredField("angle").apply { isAccessible = true }
        val stamp = LiveAngles::class.java.getDeclaredField("last").apply { isAccessible = true }
        val oldAngle = angle.getFloat(null)
        val oldStamp = stamp.getLong(null)
        val painter = FrostSurface(app, standardAnimation = true)
        val crc = CRC32()
        val counts = Array(2) { LongArray(2) }
        var frames = 0
        try {
            for (inner in listOf(false, true)) for (rotation in 0..3) {
                val portrait = rotation % 2 == 0
                val short = if (inner) 63 else 41
                val long = 83
                val w = if (portrait) short else long
                val h = if (portrait) long else short
                painter.layout(0, 0, w, h)
                for (percent in listOf(100, 61, 32)) {
                    prefs.edit().putBoolean("dual", percent != 61)
                        .putFloat("seam_offset", if (percent == 32) 0f else if (percent == 61) .15f else .07f)
                        .apply()
                    val target = Bitmap.createBitmap(w * percent / 100, h * percent / 100, Bitmap.Config.ARGB_8888)
                    val output = IntArray(target.width * target.height)
                    for (pose in listOf(20f, 59.9f, 60f, 60.1f, 72f, 85f, 112f, 172f, 112f, 85f, 72f, 60f, 35f)) {
                        angle.setFloat(null, pose)
                        stamp.setLong(null, SystemClock.elapsedRealtime())
                        val bw = (w + frames % 3) / 2
                        val bh = (h + frames % 3) / 2
                        val colors = IntArray(bw * bh) { i -> Color.rgb(
                            (frames * 13 + i * 7) % 256, (i / bw * 17 + frames * 3) % 256,
                            (i % bw * 11 + frames * 19) % 256) }
                        val bitmap = Bitmap.createBitmap(colors, bw, bh, Bitmap.Config.ARGB_8888)
                        val frame = GlassFrame(bitmap, w, h, SystemClock.elapsedRealtime())
                        target.eraseColor(Color.TRANSPARENT)
                        val canvas = Target(target, w, h)
                        assertTrue(painter.drawLiveOverlay(canvas, frame, pose, pose, inner, rotation))
                        target.getPixels(output, 0, target.width, 0, 0, target.width, target.height)
                        for (pixel in output) {
                            crc.update(pixel ushr 24); crc.update(pixel ushr 16); crc.update(pixel ushr 8); crc.update(pixel)
                        }
                        counts[if (inner) 1 else 0][if (pose <= 60f) 0 else 1] += canvas.shaded
                        bitmap.recycle()
                        frames++
                    }
                    target.recycle()
                }
            }
            println("frames=$frames crc=${crc.value} cover=${counts[0].contentToString()} inner=${counts[1].contentToString()}")
            assertEquals(312, frames)
            // Golden from the Alpha 64 cloud painter, including every alpha byte.
            assertEquals(3929283936L, crc.value)
            assertArrayEquals(longArrayOf(99820, 159712), counts[0])
            // Alpha 64 shaded 152,980 early-pose and 214,172 remaining inner pixels.
            assertTrue(counts[1][0] in 1..76_490L)
            assertTrue(counts[1][1] in 1..182_046L)
        } finally {
            painter.releaseEmbedded()
            prefs.edit().remove("dual").remove("seam_offset").apply()
            angle.setFloat(null, oldAngle)
            stamp.setLong(null, oldStamp)
        }
    }
}
