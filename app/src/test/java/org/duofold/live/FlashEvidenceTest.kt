package org.duofold.live

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile

class FlashEvidenceTest {
    @get:Rule val temp=TemporaryFolder()
    private fun vi(value: Long): ByteArray {
        var n=value; val out=ByteArrayOutputStream()
        while ((n and -128L)!=0L) {out.write((n.toInt() and 127) or 128); n=n ushr 7}
        out.write(n.toInt()); return out.toByteArray()
    }
    private fun number(id: Int,n: Long)=vi(id.toLong()*8)+vi(n)
    private fun bytes(id: Int,b: ByteArray)=vi(id.toLong()*8+2)+vi(b.size.toLong())+b
    private fun fixed(id: Int,n: Long)=vi(id.toLong()*8+1)+ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(n).array()
    private fun packet(vararg contents: ByteArray)=bytes(1,contents.fold(byteArrayOf()) { a,b -> a+b })
    private val fade=number(1,15)+bytes(2,"ColorFade".toByteArray())+number(10,1073741825)+bytes(7,bytes(2,number(3,1248)+number(4,1972)))+
        bytes(20,vi(4L*8+5)+ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(1f).array())
    private val duo=number(1,16)+bytes(2,"Duo Glass".toByteArray())+number(25,17)+number(9,2)+bytes(27,number(1,1248)+number(2,1972))+number(37,18)
    private val parent=number(1,17)+bytes(2,"Window root".toByteArray())
    private val scene=bytes(3,bytes(1,fade)+bytes(1,duo)+bytes(1,parent))+bytes(7,number(1,123456789)+number(3,2))
    private fun inspect(data: ByteArray, at: Long=1000): Pair<FlashLayerIndex.Coverage,String> {
        val trace=temp.newFile(); trace.writeBytes(data); val output=temp.newFile()
        val coverage=FlashLayerIndex.write(trace,output,listOf(at to "black shutter"))
        return coverage to output.readText()
    }
    @Test fun bracketsBlackShutterWithPhysicalDisplayAndBothLayers() {
        val packets=packet(bytes(93,fixed(1,982_000_000)+scene))+packet(bytes(93,fixed(1,1_023_000_000)+scene))
        val (coverage,out)=inspect(packets)
        assertEquals(2,coverage.layers); assertEquals(1,coverage.matched); assertEquals("",coverage.error)
        for (value in listOf("deltaUs=-18000","deltaUs=23000","display=123456789 stack=2","name=ColorFade","alpha=1.0","visibleRects=1","bounds=0,0,1248,1972","name=Duo Glass","buffer=1248x1972","frame=18","Window root"))
            assertTrue(value,out.contains(value))
    }
    @Test fun respectsPerSequenceClocksAndMissingPackets() {
        val packet1=packet(number(10,7),bytes(59,number(58,3))) // MONOTONIC sequence
        val packet2=packet(number(10,7),number(8,1_000_000_000),bytes(93,scene))
        val denied=inspect(packet1+packet2)
        assertEquals(0,denied.first.matched); assertEquals(1,denied.first.unclocked)
        val restored=inspect(packet1+packet2+packet(number(10,7),number(13,1),number(8,1_000_010_000),bytes(93,scene)))
        assertEquals(1,restored.first.matched)
        val noFields=inspect(packet(bytes(94,number(1,5)))+packet(bytes(50,byteArrayOf(7))))
        assertEquals(0,noFields.first.layers); assertEquals(1,noFields.first.transactions); assertEquals(1,noFields.first.compressed)
    }
    @Test fun farEmptyAndTruncatedLayerPacketsCannotSupplyACloseSample() {
        assertEquals(0,inspect(packet(bytes(93,byteArrayOf()))).first.layers)
        assertEquals(0,inspect(packet(bytes(93,fixed(1,619_000_000)+scene))).first.matched)
        assertTrue(inspect(byteArrayOf(10,99,1)).first.error.contains("Truncated"))
        assertTrue(inspect(byteArrayOf()).first.error.contains("No compositor"))
    }
    @Test fun reportOnlyJoinsThisWindowAndCarriesThePhysicalEpisode() {
        val history="episode=2 physical=cover\n999 +0ms DISPLAY state=1\n1000 +1ms DISPLAY state=2\nepisode=3 physical=inner\n1100 +0ms HOST_REMAP\n1111 +11ms GLASS_COMMIT"
        assertEquals(listOf(1000L to "episode=2 physical=cover +1ms DISPLAY state=2",1100L to "episode=3 physical=inner +0ms HOST_REMAP"),FlashReport.timed(history,1000,1100))
        assertEquals(listOf(1001L to "angle=30.0 LIVE_V2 BOTH_ON_CONFIRMED"),FlashReport.timed("1001: angle=30.0 LIVE_V2 BOTH_ON_CONFIRMED",1000,1100))
        assertTrue(FlashReport.inWindow("1000-run-fold-sequence","run",1000,1100))
        assertFalse(FlashReport.inWindow("1000-other-fold-sequence","run",1000,1100))
        assertFalse(FlashReport.inWindow("999-run-fold-sequence","run",1000,1100))
        assertFalse(FlashReport.inWindow("1000-moving-D0","run",1000,1100))
    }
    @Test fun foldIndexFollowsOutgoingPanelThroughPowerDrawAndCommit() {
        val timeline = listOf(
            "999\t999\tRENDERER\tV2 OUTGOING_D1_DRAW leg=900 physical=old",
            "1001\t1001\tHEALTH\tthermal=0",
            "1010\t1012\tPOWER_INTERVAL\tphysical=local:42 state=1->2",
            "1013\t1013\tRENDERER\tV2 OUTGOING_REDRAW_REQUEST leg=1001 physical=local:42",
            "1019\t1019\tRENDERER\tV2 OUTGOING_D1_DRAW leg=1001 physical=local:42",
            "1028\t1028\tRENDERER\tV2 OUTGOING_D1_COMMIT leg=1001 physical=local:42"
        ).joinToString("\n")
        val index = FlashReport.outgoingIndex(FlashReport.timed(timeline,1000,1040))
        assertEquals(listOf(1010L,1013L,1019L,1028L),index.map { it.first })
        assertTrue(index.all { it.second.startsWith("FOLD\t") && "physical=local:42" in it.second })
    }
    @Test fun unlockZipIsAtomicAndExcludesUnfinishedTraceAndImages() {
        val work=temp.newFolder(); File(work,"live-trace.part").writeBytes(byteArrayOf(99))
        val wallpaper=temp.newFile().apply { writeText("test wallpaper event") }
        val exports=temp.newFolder()
        val r=FlashReport.write(exports,null,wallpaper,"fixture",work,"100-50",1000,1100,"helper denied","1002\tSCREEN_ON",
            "1003: PRIMARY REMAP","episode=4 physical=inner\n1004 +1ms GLASS_COMMIT","1004\t1006\tPOWER\tstate=2")
        assertTrue(r.summary.contains("no verified layer")); assertEquals(1,exports.list().size)
        ZipFile(r.file).use { zip ->
            assertNull(zip.getEntry("live-trace.part")); assertNotNull(zip.getEntry("wallpaper-host-last-report.txt"))
            assertFalse(zip.entries().asSequence().any { it.name.endsWith(".png") })
            val read={name:String -> zip.getInputStream(zip.getEntry(name)).bufferedReader().use { it.readText() }}
            assertTrue(read("flash-index.tsv").contains("GLASS_COMMIT"))
            assertTrue(read("trace-coverage.txt").contains("helper denied"))
            assertTrue(read("layers-at-flash.txt").contains("No compositor trace bytes"))
        }
    }
    @Test fun focusedArchivePairsImagesAndRetainsOnlyThisRecording() {
        val sequences=temp.newFolder()
        val dir=File(sequences,"105-run-fold-sequence").apply { mkdir() }
        File(dir,"frame-001.png").writeBytes(byteArrayOf(1))
        File(dir,"source-local-42-111.png").writeBytes(byteArrayOf(2))
        File(dir,"frame-003.png").writeBytes(byteArrayOf(3))
        File(dir,"frames.json").writeText("""{
            "session":105,"captureId":"run","build":"${BuildConfig.VERSION_NAME}","frames":[
            {"requested":112,"stamp":114,"file":"frame-001.png","sourceStamp":111,"sourceFile":"source-local-42-111.png","panel":"inner","physical":"local:42","role":"incoming","stage":"AFTER_PRIMARY","result":"RECORDED"},
            {"requested":120,"panel":"cover","role":"outgoing","result":"UNAVAILABLE: switching"},
            {"requested":199,"stamp":202,"file":"frame-003.png","result":"RECORDED"}]}""")
        val other=File(sequences,"110-run-fold-sequence").apply { mkdir() }
        File(other,"frames.json").writeText("""{"session":110,"captureId":"other","build":"${BuildConfig.VERSION_NAME}"}""")
        val result=FlashReport.writeFocused(temp.newFolder(),sequences,"Fold","run",100,200,
            mapOf(105L to "Unfold · leg 105",110L to "Fold · leg 110"))
        ZipFile(result.file).use { z ->
            assertEquals(setOf("report.txt","105/samples.tsv","105/frame-001.png","105/source-local-42-111.png"),
                z.entries().asSequence().map { it.name }.toSet())
            fun read(name:String)=z.getInputStream(z.getEntry(name)).bufferedReader().use { it.readText() }
            val samples=read("105/samples.tsv")
            assertTrue(samples.contains("7\t9\tinner\tlocal:42\tincoming\tAFTER_PRIMARY\tframe-001.png\t6"))
            assertTrue(samples.contains("UNAVAILABLE: switching"))
            val report=read("report.txt")
            assertTrue(report.contains("Screen images 1/2"))
            assertTrue(report.contains("Image sequence unavailable."))
        }
    }
    @Test fun focusedArchiveWithNoMotionSaysSo() {
        val result=FlashReport.writeFocused(temp.newFolder(),temp.newFolder(),"Fold","empty",100,200,emptyMap())
        ZipFile(result.file).use { z ->
            assertEquals(1,z.size())
            assertTrue(z.getInputStream(z.getEntry("report.txt")).bufferedReader().readText().contains("No coordinated Live V2 transition"))
        }
    }
}
