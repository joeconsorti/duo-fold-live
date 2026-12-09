package org.duofold.live

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.os.Bundle
import android.os.Parcel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native Skia capture processing; the source raster has already arrived over Binder. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiveCapturePixelsTest {
    private fun bitmap(w: Int, h: Int): Bitmap {
        val pixels = IntArray(w*h) { i -> (0xff000000 or ((i*259) and 0xffffff).toLong()).toInt() }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun prepare(image: GlassFrame, previous: GlassFrame?) =
        GlassFrames.prepareLiveCapture(image, previous) { GlassFrames.levels(it) }

    @Test fun comparesAllPixelsAndRequiresMatchingCaptureMetadata() {
        val image = GlassFrame(bitmap(128, 64), 1280, 640, 11, physicalId="local:cover", displayId=0)
        val first = prepare(image, null)
        fun fresh() = image.copy(bitmap=image.bitmap.copy(Bitmap.Config.ARGB_8888, false), stamp=23)
        val same = fresh()
        val reuse = GlassFrames.prepareLiveCapture(same, first) { error("Rebuilt unchanged pixels") }
        assertSame(first.bitmap,reuse.bitmap)
        assertSame(first.levels,reuse.levels)
        assertTrue(same.bitmap.isRecycled)
        assertEquals(23L,reuse.stamp)
        assertEquals(true,reuse.sameAsPreviousCapture)

        // The last pixel detects shortcuts that only sample or fingerprint a subset of the raster.
        val changed = image.bitmap.copy(Bitmap.Config.ARGB_8888,true)
        changed.setPixel(changed.width-1,changed.height-1,0xff123456.toInt())
        val next = prepare(image.copy(bitmap=changed,stamp=33),reuse)
        assertSame(changed,next.bitmap)
        assertNotSame(reuse.levels,next.levels)
        assertEquals(false,next.sameAsPreviousCapture)
        assertEquals(7,next.levels.size)
        val p3=fresh().also { it.bitmap.setColorSpace(ColorSpace.get(ColorSpace.Named.DISPLAY_P3)) }
        for (different in listOf(fresh().copy(physicalId="local:inner"),fresh().copy(rotation=1),
                fresh().copy(width=640,height=1280),fresh().copy(displayId=1),p3)) {
            assertSame(different.bitmap,prepare(different,first).bitmap)
        }
        assertFalse(first.bitmap.isRecycled)
    }

    @Test fun parcelRetainsPixelsAfterShellReleasesItsCopy() {
        val source=bitmap(640,593)
        val expected=source.getPixel(639,592)
        val reply=Parcel.obtain()
        try {
            reply.writeBundle(Bundle().apply{putParcelable("bitmap",source)})
            source.recycle()
            reply.setDataPosition(0)
            val decoded=reply.readBundle(Bitmap::class.java.classLoader)!!.getParcelable("bitmap",Bitmap::class.java)!!
            assertEquals(expected,decoded.getPixel(639,592))
        } finally { reply.recycle() }
    }

    @Test fun continuousMotionChecksOneInFourAndResumesSharingAfterRest() {
        val comparison=LiveCaptureComparison()
        repeat(2) {
            assertTrue(comparison.compare(false))
            comparison.accepted(false,false)
        }
        repeat(3) {
            assertFalse(comparison.compare(false))
            assertTrue(comparison.compare(true))
            comparison.accepted(null,false)
        }
        assertTrue(comparison.compare(false))
        comparison.accepted(true,false)
        assertTrue(comparison.compare(false))
        comparison.accepted(false,false)
        assertTrue("a single change still checks the next capture",comparison.compare(false))
        comparison.accepted(false,false)
        comparison.reset()
        assertTrue("new panel/layout can compare immediately",comparison.compare(false))
    }

    @Test fun measuresPriorAndCurrentCaptureWorkAtTheLiveRasterLimit() {
        for ((width,height) in listOf(405 to 640,640 to 593)) {
            val template=GlassFrame(bitmap(width,height),width,height,1,physicalId="local:test",displayId=0)
            val previous=prepare(template,null)
            for (same in listOf(true,false)) {
                val oldTimes=mutableListOf<Long>()
                val newTimes=mutableListOf<Long>()
                val comparison=LiveCaptureComparison()
                var lastFrame=previous
                var probes=0
                var oldMips=0
                var newMips=0
                repeat(36) { iteration ->
                    // Alternate order to share warmup and CPU conditions. Exclude synthetic capture creation.
                    for (candidate in if(iteration%2==0) listOf(false,true) else listOf(true,false)) {
                        val pixels=template.bitmap.copy(Bitmap.Config.ARGB_8888,true)
                        if(!same)pixels.setPixel(width-1,height-1,pixels.getPixel(width-1,height-1) xor (1+iteration%2))
                        val fresh=template.copy(bitmap=pixels,stamp=iteration+2L)
                        val start=System.nanoTime()
                        val result=if(candidate){
                            val prior=if(comparison.compare(false))lastFrame else null
                            if(prior!=null && iteration>=6)probes++
                            GlassFrames.prepareLiveCapture(fresh,prior){
                                GlassFrames.levels(it).also{levels->if(iteration>=6)newMips+=levels.size}
                            }.also{comparison.accepted(it.sameAsPreviousCapture,false)}
                        } else fresh.copy(levels=GlassFrames.levels(pixels).also{if(iteration>=6)oldMips+=it.size})
                        val elapsed=System.nanoTime()-start
                        if(iteration>=6)(if(candidate)newTimes else oldTimes).add(elapsed)
                        val released=if(candidate)lastFrame else result
                        if(!candidate || (released.bitmap!==result.bitmap && released.bitmap!==previous.bitmap)){
                            released.bitmap.recycle()
                            released.levels.forEach { it.recycle() }
                        }
                        if(candidate)lastFrame=result
                    }
                }
                fun medianMicros(values:List<Long>)=values.sorted()[values.size/2]/1000
                println("LIVE_CAPTURE_WORK ${width}x${height} lastPixelSame=$same samples=${oldTimes.size} " +
                        "alpha64MedianUs=${medianMicros(oldTimes)} currentMedianUs=${medianMicros(newTimes)} " +
                        "alpha64Mips=$oldMips currentMips=$newMips exactProbes=$probes")
                assertTrue(if(same) probes==30 else probes in 7..8)
                assertEquals(210,oldMips)
                assertEquals(if(same)0 else oldMips,newMips)
                if(lastFrame.bitmap!==previous.bitmap){
                    lastFrame.bitmap.recycle()
                    lastFrame.levels.forEach { it.recycle() }
                }
            }
            previous.bitmap.recycle()
            previous.levels.forEach { it.recycle() }
        }
    }
}
