package org.duofold.live

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale

/** A bounded index into Perfetto's TracePacket/SurfaceFlingerLayersSnapshot protobuf.
 * Read only direct layer payloads; keep the original trace for clocks/compression we cannot resolve. */
internal object FlashLayerIndex {
    data class Coverage(var layers: Int=0, var transactions: Int=0, var compressed: Int=0,
        var oversize: Int=0, var unclocked: Int=0, var matched: Int=0, var error: String="") {
        fun report() = "Layer snapshot payloads=$layers\nTransaction payloads=$transactions\n"+
            "Compressed fields (unexpanded)=$compressed\nOversized packets skipped=$oversize\n"+
            "Layer packets without an eligible boottime timestamp=$unclocked\nAnchors with a nearby layer snapshot=$matched\n$error"
    }
    private data class Bookmark(val ns: Long,val offset: Long,val size: Int)
    private data class Anchor(val ms: Long,val label: String,var before: Bookmark?=null,var after: Bookmark?=null) {
        fun observe(snap: Bookmark) {
            val delta = snap.ns-ms*1_000_000L
            if (delta !in -250_000_000L..250_000_000L) return
            if (delta<=0 && (before==null || snap.ns>before!!.ns)) before=snap
            if (delta>=0 && (after==null || snap.ns<after!!.ns)) after=snap
        }
    }
    private data class Field(val id: Int,val wire: Int,val n: Long=0,val data: ByteBuffer?=null)
    private fun varint(read: ()->Int): Long {
        var n=0L
        for (i in 0..9) {
            val b=read()
            if (b<0 || i==9 && b>1) throw IOException("Invalid protobuf varint")
            n=n or ((b and 127).toLong() shl (7*i))
            if (b<128) return n
        }
        throw IOException("Unterminated protobuf varint")
    }
    private fun fields(message: ByteBuffer): List<Field> {
        val b=message.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        fun readInt()=varint { b.get().toInt() and 255 }
        return buildList {
            while (b.hasRemaining()) {
                val tag=readInt()
                require(tag in 8..0xffff_ffffL) { "Invalid field tag" }
                val id=(tag ushr 3).toInt()
                when (val wire=(tag and 7).toInt()) {
                    0 -> add(Field(id,wire,readInt()))
                    1 -> add(Field(id,wire,b.long))
                    5 -> add(Field(id,wire,b.int.toLong()))
                    2 -> {
                        val n=readInt(); require(n in 0..b.remaining().toLong()) { "Truncated field" }
                        val part=b.slice(); part.limit(n.toInt()); b.position(b.position()+n.toInt())
                        add(Field(id,wire,data=part))
                    }
                    else -> throw IOException("Unsupported protobuf wire type $wire")
                }
            }
        }
    }
    private fun List<Field>.value(id: Int,wire: Int=0)=firstOrNull { it.id==id && it.wire==wire }?.n
    private fun List<Field>.payload(id: Int)=firstOrNull { it.id==id && it.wire==2 }?.data
    private fun List<Field>.children(id: Int)=filter { it.id==id && it.wire==2 }.map { fields(it.data!!) }
    private fun List<Field>.name(id: Int): String {
        val data=payload(id) ?: return ""
        val bytes=ByteArray(minOf(data.remaining(),300)); data.duplicate().get(bytes)
        return bytes.toString(Charsets.UTF_8).replace(Regex("[\\r\\n\\t]")," ")
    }
    fun write(trace: File,output: File,at: List<Pair<Long,String>>): Coverage {
        val result=Coverage()
        val anchors=at.distinct().sortedBy { it.first }.take(96).map { Anchor(it.first,it.second) }
        output.bufferedWriter().use { writer ->
            writer.appendLine("Layer snapshots within 250 ms on either side of each shutter or power event. Compare deltas, display stacks, parents, bounds and visible regions in the full trace. Missing metadata is shown as ?. Layer names and packet presence alone cannot identify what covered a panel.")
            if (!trace.isFile || trace.length()==0L) {
                result.error="No compositor trace bytes received"; writer.appendLine(result.error); return result
            }
            try {
                RandomAccessFile(trace,"r").use { f ->
                    val clocks=mutableMapOf<Long,Long>()
                    while (f.filePointer<f.length()) {
                        val tag=varint { f.read() }; require(tag==10L) { "Unexpected top-level trace field $tag" }
                        val size=varint { f.read() }; val start=f.filePointer
                        require(size in 0..(f.length()-start)) { "Truncated trace packet" }
                        if (size>4L*1024*1024) { f.seek(start+size); result.oversize++; continue }
                        val bytes=ByteArray(size.toInt()); f.readFully(bytes)
                        val packet=fields(ByteBuffer.wrap(bytes))
                        val seq=packet.value(10) ?: 0L
                        if (packet.value(42)==1L) clocks[seq]=-1L
                        if ((packet.value(13) ?: 0L) and 1L !=0L || packet.value(41)==1L) clocks.remove(seq)
                        packet.payload(59)?.let { clocks[seq]=fields(it).value(58) ?: 6L }
                        if (packet.payload(50)!=null || packet.payload(133)!=null) result.compressed++
                        if (packet.payload(94)?.hasRemaining()==true) result.transactions++
                        val body=packet.payload(93) ?: continue
                        val snapshot=fields(body)
                        if (snapshot.payload(3)?.hasRemaining()!=true) continue
                        result.layers++
                        val clock=packet.value(58) ?: clocks[seq] ?: 6L
                        val ns=snapshot.value(1,1)?.takeIf { it>0 } ?: packet.value(8)?.takeIf { clock==6L && it>0 }
                        if (ns==null) result.unclocked++ else {
                            val book=Bookmark(ns,start+body.arrayOffset(),body.remaining())
                            anchors.forEach { it.observe(book) }
                        }
                    }
                    for (anchor in anchors) {
                        writer.appendLine("\n${anchor.ms} ${anchor.label}")
                        val near=listOfNotNull(anchor.before,anchor.after).distinct()
                        if (near.isEmpty()) { writer.appendLine("No clock-matched layer snapshot within 250 ms."); continue }
                        result.matched++
                        for (book in near) {
                            f.seek(book.offset); val raw=ByteArray(book.size); f.readFully(raw)
                            writer.appendLine("snapshotNs=${book.ns} deltaUs=${(book.ns-anchor.ms*1_000_000L)/1000}")
                            writer.append(describe(fields(ByteBuffer.wrap(raw))))
                        }
                    }
                }
            } catch (e: Exception) {
                result.error="Incomplete layer index: ${e.message ?: e.javaClass.simpleName}"; writer.appendLine(result.error)
            }
            if (anchors.isEmpty()) writer.appendLine("No matching fold marker or near-black shutter in this window.")
            writer.appendLine(result.report())
        }
        return result
    }
    private fun describe(snapshot: List<Field>): String = buildString {
        appendLine("excludesComposition=${snapshot.value(5) ?: "unspecified"} missedEntries=${snapshot.value(6) ?: "unspecified"}")
        for (d in snapshot.children(7)) appendLine("display=${d.value(1)?.let { java.lang.Long.toUnsignedString(it) } ?: "?"} stack=${d.value(3) ?: "?"} name=${d.name(2)}")
        val layers=snapshot.payload(3)?.let { fields(it).children(1) }.orEmpty()
        val byID=layers.associateBy { it.value(1)?.toInt() }
        val relevant=linkedSetOf<List<Field>>()
        for (layer in layers) {
            val name=layer.name(2).lowercase(Locale.ROOT)
            if (listOf("colorfade","color fade","duo","foldinteractive","screenshot","screenfreeze").none { it in name }) continue
            var node: List<Field>?=layer
            while (node!=null && relevant.add(node)) node=node.value(25)?.toInt()?.let { byID[it] }
        }
        if (relevant.isEmpty()) appendLine("No layer matched the name filter. Full layer tree is in the raw trace.")
        for (l in relevant.take(160)) {
            val region=l.payload(7)?.let { fields(it).children(2) }
            val rects=region?.take(3)?.joinToString("|") { rect -> (1..4).joinToString(",") { (rect.value(it) ?: 0).toInt().toString() } }
            val alpha=l.payload(20)?.let { fields(it).value(4,5)?.let { bits -> Float.fromBits(bits.toInt()) } }
            val buffer=l.payload(27)?.let { val b=fields(it); "${b.value(1) ?: "?"}x${b.value(2) ?: "?"}" }
            appendLine("id=${l.value(1)} name=${l.name(2)} stack=${l.value(9) ?: "?"} z=${l.value(10)?.toInt() ?: "?"} parent=${l.value(25)?.toInt() ?: "?"} relativeTo=${l.value(26)?.toInt() ?: "?"} flags=${l.value(22) ?: "?"} alpha=${alpha ?: "?"} visibleRects=${region?.size ?: "?"} bounds=${rects ?: "?"} buffer=${buffer ?: "?"} frame=${l.value(37) ?: "?"}")
        }
        if (relevant.size>160) appendLine("Matched layer list truncated. Full tree retained in trace.")
    }
}
