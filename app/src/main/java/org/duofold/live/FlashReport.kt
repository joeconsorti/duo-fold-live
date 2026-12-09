package org.duofold.live

import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** All included legs must start inside this recording. Other runs can coexist on disk. */
internal object FlashReport {
    private val stamp = Regex("""^(\d+)(?=[:\s])""")
    internal fun timed(text: String, start: Long, end: Long): List<Pair<Long,String>> {
        var panel = ""
        return buildList {
            for (line in text.lineSequence()) {
                if (line.startsWith("episode=")) { panel = line; continue }
                val match = stamp.find(line) ?: continue
                val time = match.value.toLongOrNull() ?: continue
                if (time in start..end) {
                    val detail = line.substring(match.value.length).trimStart(':',' ','\t')
                    add(time to if (panel.isEmpty()) detail else "$panel $detail")
                }
            }
        }
    }

    internal fun inWindow(name: String, id: String, start: Long, end: Long): Boolean =
        name.endsWith("-$id-fold-sequence") && name.removeSuffix("-$id-fold-sequence").toLongOrNull()?.let { it in start..end } == true

    internal fun outgoingIndex(timeline: List<Pair<Long,String>>): List<Pair<Long,String>> =
        timeline.filter { (_, detail) ->
            "V2 OUTGOING_" in detail || "V2 SECONDARY_DRAW" in detail || "\tPOWER_INTERVAL\t" in detail
        }.map { (at, detail) -> at to "FOLD\t$detail" }

    data class Result(val file: File, val summary: String)
    /** Per-leg software timing and sampled images from this recording only. */
    fun writeFocused(exports: File, sequences: File, model: String, id: String, start: Long, end: Long,
                     summaries: Map<Long,String>): Result {
        check(exports.isDirectory || exports.mkdirs()) { "Cannot create export directory" }
        val out = File(exports,"Duo-fold-flash-$id.zip")
        val partial = File(exports,"${out.name}.part")
        val report = StringBuilder("Duo Fold Live ${BuildConfig.VERSION_NAME} · $model · Live Screen V2\n")
        report.appendLine("Software callback timing from the renderer. Images sample the composed screen and the source used by the effect at separate times. Missing images are unmeasured.")
        var imageCount = 0
        fun ZipOutputStream.textEntry(name: String, body: String) {
            putNextEntry(ZipEntry(name))
            write(body.toByteArray(Charsets.UTF_8))
            closeEntry()
        }
        try {
            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                for ((token,summary) in summaries.toSortedMap()) {
                    if (token !in start..end) continue
                    report.appendLine().appendLine(summary)
                    val dir = File(sequences,"$token-$id-fold-sequence")
                    val file = File(dir,"frames.json")
                    val meta = if (file.isFile) JSONObject(file.readText()) else null
                    if (meta == null || meta.optString("captureId")!=id ||
                        meta.optString("build")!=BuildConfig.VERSION_NAME || meta.optLong("session")!=token) {
                        report.appendLine("Image sequence unavailable.")
                        continue
                    }
                    val samples = StringBuilder("requestedMs\tscreenMs\tpanel\tphysicalPanelId\trole\tstage\tscreenFile\tsourceMs\tsourcePanelId\tsourceFile\tresult\n")
                    val added = mutableSetOf<String>()
                    fun image(name: String): String {
                        if (!name.matches(sampleImage)) return ""
                        val f = File(dir,name)
                        if (!f.isFile) return ""
                        if (added.add(name)) {
                            zip.putNextEntry(ZipEntry("$token/$name"))
                            f.inputStream().buffered().use { it.copyTo(zip) }
                            zip.closeEntry()
                        }
                        return name
                    }
                    val rows = meta.getJSONArray("frames")
                    var recorded = 0
                    var attempts = 0
                    for (i in 0 until rows.length()) {
                        val row = rows.getJSONObject(i)
                        val requested = row.getLong("requested")
                        val at = row.optLong("stamp",requested)
                        if (requested !in start..end || at !in start..end) continue
                        attempts++
                        val screen = image(row.optString("file"))
                        if (screen.isNotEmpty()) recorded++
                        val source = image(row.optString("sourceFile"))
                        val result = if (row.optString("result")=="RECORDED" && screen.isEmpty()) "Image file missing" else row.optString("result")
                        val fields = listOf(requested-token,if(row.has("stamp")) (at-token).toString() else "",
                            row.optString("panel","unknown"),row.optString("physical"),row.optString("role","unknown"),row.optString("stage"),screen,
                            if(row.has("sourceStamp")) (row.getLong("sourceStamp")-token).toString() else "",
                            row.optString("sourcePhysical"),source,result)
                        samples.appendLine(fields.joinToString("\t") { it.toString().replace('\t',' ').replace('\n',' ') })
                    }
                    zip.textEntry("$token/samples.tsv",samples.toString())
                    imageCount+=recorded
                    report.appendLine("Screen images $recorded/$attempts · busy skips ${meta.optInt("skippedBusy")} · timestamps in $token/samples.tsv are ms from leg start.")
                }
                if (summaries.isEmpty()) report.appendLine("No coordinated Live V2 transition started during this recording.")
                zip.textEntry("report.txt",report.toString())
            }
            Files.move(partial.toPath(),out.toPath(),StandardCopyOption.ATOMIC_MOVE)
        } finally { partial.delete() }
        return Result(out,"${summaries.size} transitions, $imageCount screen images")
    }

    fun writePacing(exports:File, work:File, id:String, mode:String, model:String, traceStatus:String,
                    markers:String, legs:Map<Long,String>):Result {
        check(exports.isDirectory || exports.mkdirs())
        val out=File(exports,"Duo-fold-flash-$id.zip")
        val partial=File(exports,"${out.name}.part")
        val report=buildString {
            appendLine("Duo Fold Live ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · ${BuildConfig.APPLICATION_ID} · $model · $mode")
            appendLine("Glass fence times come from individual layer transactions. Check the named layer, visible region and physical output in the trace across each remap.")
            appendLine("Hinge timing starts at software input receipt (millisecond precision). Source pixel changes compare consecutive accepted capture rasters.")
            if(legs.isEmpty())appendLine("No direct-layer measurements in this recording. Use the compositor trace where layer coverage exists.")
            legs.toSortedMap().values.forEach { appendLine().appendLine(it) }
            appendLine().appendLine("Compositor trace: $traceStatus")
        }
        try {
            ZipOutputStream(partial.outputStream().buffered()).use { zip->
                fun text(name:String,value:String) {
                    zip.putNextEntry(ZipEntry(name));zip.write(value.toByteArray(Charsets.UTF_8));zip.closeEntry()
                }
                text("pacing.txt",report)
                text("panel-events.tsv","elapsedMs\tevent\n$markers\n")
                val trace=File(work,"surfaceflinger.perfetto-trace")
                if(trace.length()>0) {
                    zip.putNextEntry(ZipEntry(trace.name));trace.inputStream().buffered().use{it.copyTo(zip)};zip.closeEntry()
                }
            }
            Files.move(partial.toPath(),out.toPath(),StandardCopyOption.ATOMIC_MOVE)
        }finally{partial.delete()}
        return Result(out,"Frame pacing · $mode")
    }

    private val sampleImage = Regex("""(?:frame-[0-9]+|source-[A-Za-z0-9_.-]+)\.png""")
    fun write(exports: File, sequences: File?, wallpaper: File?, model: String, work: File, id: String, start: Long, end: Long,
              shell: String, events: String, power: String, renderer: String, timeline: String): Result {
        val fold = sequences != null
        val trace = File(work,"surfaceflinger.perfetto-trace")
        File(work,"trace-config.txt").writeText(FlashTraceService.CONFIG)
        File(work,"capture-events.tsv").writeText("elapsedMs\tevent\n$events\n")
        val handoff = timed(power,start,end)
        val render = timed(renderer,start,end)
        val foldTimeline = timed(timeline,start,end)
        fun lines(rows: List<Pair<Long,String>>) = rows.joinToString("\n", postfix="\n") { "${it.first}\t${it.second}" }
        File(work,"fold-timeline.tsv").writeText("observedElapsedMs\treceivedElapsedMs\tkind\tdetails\n"+lines(foldTimeline))
        File(work,"handoff-power-and-windows.tsv").writeText("elapsedMs\tdetail\n"+lines(handoff))
        File(work,"renderer-startup.tsv").writeText("elapsedMs\tepisode and physical panel, callback offset, event\n"+lines(render))

        val index = mutableListOf<Pair<Long,String>>()
        val markers = listOf("PRIMARY REMAP","EARLY_LEG","PROTECTED_EXCHANGE","BOTH_ON_REQUEST","BOTH_ON_CONFIRMED","HAS_DRAWN","EARLY_END","interactive=")
        handoff.filter { row -> markers.any { it in row.second } }.forEach { index.add(it.first to "HANDOFF\t${it.second}") }
        render.forEach { index.add(it.first to "RENDERER\t${it.second}") }
        if (fold) index.addAll(outgoingIndex(foldTimeline))
        check(exports.isDirectory || exports.mkdirs()) { "Cannot create export directory" }
        val prefix = if (fold) "Duo-fold-flash-" else "Duo-unlock-trace-"
        val out = File(exports,"$prefix$id.zip")
        val partial = File(exports,"${out.name}.part")
        var legs = 0; var frames = 0; var dark = 0
        val summary: String
        fun ZipOutputStream.add(file: File, name: String) {
            putNextEntry(ZipEntry(name)); file.inputStream().buffered().use { it.copyTo(this) }; closeEntry()
        }
        try {
            ZipOutputStream(partial.outputStream().buffered()).use { zip ->
                if (sequences != null) synchronized(CompositionDiagnostic.fileLock) {
                    val dirs = sequences.listFiles().orEmpty()
                        .filter { it.isDirectory && inWindow(it.name,id,start,end) }.sortedBy { it.name }
                    for (dir in dirs) {
                        val meta = File(dir,"frames.json")
                        if (!meta.isFile) continue
                        val data = JSONObject(meta.readText())
                        if (data.optString("captureId")!=id || data.optString("build") != BuildConfig.VERSION_NAME ||
                            data.optLong("session") != dir.name.substringBefore('-').toLong()) continue
                        legs++
                        val rows = data.getJSONArray("frames")
                        for (n in 0 until rows.length()) {
                            val row = rows.getJSONObject(n)
                            // Readback time and request time differ when capture is busy.
                            val at = row.optLong("stamp",row.optLong("requested"))
                            if (at !in start..end) continue
                            val file = row.optString("file")
                            if (file.isNotEmpty()) frames++
                            if (row.optString("darkness").contains("nearBlack=true")) dark++
                            val role = row.optString("requestedRole", row.optString("stage"))
                            index.add(at to "CAPTURE\tleg=${data.getLong("session")} role=$role stage=${row.optString("stage")} panel=${row.optString("physical")} requested=${row.optLong("requested")} completed=${row.optString("captureCompleted","unmeasured")} ${row.optString("result")} ${row.optString("darkness")} ${row.optString("window")} ${dir.name}/$file")
                        }
                        dir.listFiles().orEmpty().filter { it.isFile }.forEach { zip.add(it,"${dir.name}/${it.name}") }
                    }
                }
                if (!fold && wallpaper!=null && wallpaper.isFile && wallpaper.length()<=2*1024*1024)
                    zip.add(wallpaper,"wallpaper-host-last-report.txt")
                File(work,"flash-index.tsv").writeText("elapsedMs\tsource\tdetail\n"+lines(index.sortedBy { it.first }))
                val snapshots = work.listFiles().orEmpty().count { it.name.endsWith(".winscope") && it.length()>0 }
                val anchors=index.filter { (_,value) -> "nearBlack=true" in value || "PROTECTED_EXCHANGE_BOTH_OFF" in value ||
                    "PRIMARY REMAP" in value || "BOTH_ON_CONFIRMED" in value }.map { it.first to it.second.take(400) }
                val coverage=FlashLayerIndex.write(trace,File(work,"layers-at-flash.txt"),anchors)
                File(work,"trace-coverage.txt").writeText("$shell\n${coverage.report()}\n")
                val layerStatus=if (coverage.layers>0) "${coverage.layers} layer snapshots, ${coverage.matched} matched times" else "no verified layer snapshots"
                summary = if (fold) "$legs fold legs, $frames images, $dark near-black. $layerStatus."
                          else "$layerStatus. $snapshots layer dump files."
                File(work,"README.txt").writeText("""
                    Duo Fold Live ${BuildConfig.VERSION_NAME} on $model. Recording $id
                    Scope ${if(fold) "Live V2 fold" else "lock/unlock"}, elapsedRealtime $start..$end ms.
                    $summary
                    Open flash-index.tsv for the sample shutter, panel OFF/ON, remap, native window readiness and first Duo glass post/commit on one clock. Separate TSV files retain the detailed observations. No matching row means unmeasured.
                    Open layers-at-flash.txt for the nearest layer snapshots and signed time differences. Inspect surfaceflinger.perfetto-trace in Winscope at the same elapsed time. Follow physical display ID through the layer stack remap. At each black sample inspect ColorFade's visible region, alpha and relative Z order, and the destination Duo surface's buffer, parent visibility and first latch. Both conditions can overlap. Check before and after the sample.
                    trace-coverage.txt records actual packet counts and command outcome. Dumps are discrete samples with start/end times in capture-events.tsv. Compare their timestamps before attributing a frame. Frames marked near-black include genuinely dark scene content. Display captures can omit protected or excluded layers. Panel light and exact blackout duration are unmeasured.
                """.trimIndent()+"\n" + if (fold)
                    "For a flash on the departing screen, follow its physical ID from D0 to D1. Compare the panel's OFF and ON observations, its ColorFade layer, the first animated OUTGOING_D1_DRAW and the OUTGOING_D1_COMMIT callback. A missing or protected image is a gap.\n"
                    else "")
                work.listFiles().orEmpty().filter { it.isFile && it.extension!="part" }.sortedBy { it.name }.forEach { zip.add(it,it.name) }
            }
            Files.move(partial.toPath(),out.toPath(),StandardCopyOption.ATOMIC_MOVE)
        } finally { partial.delete() }
        return Result(out,summary)
    }
}
