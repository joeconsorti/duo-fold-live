package org.duofold.live

import android.content.*
import android.hardware.display.DisplayManager
import android.os.*
import android.view.Display
import androidx.core.content.FileProvider
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/** One recorder per app process, shared by the fold settings and wallpaper activity. */
object FlashCapture {
    private val main = Handler(Looper.getMainLooper())
    internal val running = kotlinx.coroutines.flow.MutableStateFlow(false)
    private val io = Executors.newSingleThreadExecutor()
    private val dumps = Executors.newSingleThreadExecutor()
    @Volatile private var active: Session? = null
    private fun now() = SystemClock.elapsedRealtime()
    private fun key(fold: Boolean) = if (fold) "fold" else "unlock"
    private fun prefs(c: Context) = c.getSharedPreferences("flash-capture",0)
    private class Session(val c: Context, val fold: Boolean, val pacing: Boolean) {
        val id = "${System.currentTimeMillis()}-${now()}"
        val work = File(c.cacheDir,"flash-capture/$id")
        val mode = FoldingModeSettings.selected(c.getSharedPreferences("standalone",0))
        val focused = !pacing && fold && FoldingModeSettings.coordinatedLive(RuntimeSettings.get(c))
        val legs = linkedMapOf<Long,String>()
        var binding: HelperBinding? = null
        var binder: IBinder? = null
        @Volatile var start = 0L
        var end = 0L
        @Volatile var saving = false
        var imageEpoch: Int? = null
        @Volatile var wallpaperReport: String? = null
        var source = "Connecting to the capture helper"
        @Volatile var shell = "Perfetto has not started"
        @Volatile var remoteDone = false
        var remoteStarted = false
        var dumpBusy = false
        var dumpCount = 0
        var lastDump = -1000L
        var receiver: BroadcastReceiver? = null
        var angleObserver: LiveAngles.Listener? = null
        var displays: DisplayManager.DisplayListener? = null
        val events = mutableListOf<String>()
        @Synchronized fun mark(detail: String) {
            if (events.size < (if(pacing)8192 else 1000)) events.add("${now()}\t${detail.replace('\n',' ')}")
        }
        @Synchronized fun markers() = events.joinToString("\n")
    }

    internal fun focusedLeg(id: String, token: Long): Boolean {
        val s = active ?: return false
        if (!s.focused || s.id != id || s.saving || token !in s.start..(s.start+30_000)) return false
        s.legs[token] = "Leg $token · panel timing unavailable"
        return true
    }
    internal fun legacyPacingStart():Long {
        val s=active ?: return 0
        return if(s.pacing && s.mode==FoldingModeSettings.LIVE && collecting(s))s.start else 0
    }
    internal fun legacyImage(start:Long,physical:String,stamp:Long,same:Boolean?) {
        val s=active ?: return
        if(s.start==start && collecting(s))s.mark("SOURCE physical=$physical sampleElapsedMs=$stamp sameAsPrevious=${same?:"unknown"}")
    }
    internal fun pacingLeg(token: Long): Boolean {
        val s = active ?: return false
        if (!s.pacing || s.mode!=FoldingModeSettings.LIVE_V2 || !collecting(s) || token < s.start) return false
        s.legs.putIfAbsent(token, "Leg $token · panel timing unavailable")
        return true
    }
    internal fun legFinished(token: Long, summary: String) {
        active?.let { if (!it.saving && token in it.legs) it.legs[token] = summary }
    }

    @JvmStatic fun busy() = active != null
    private fun collecting(s: Session) = active === s && s.start > 0 && !s.saving && now()<s.start+30_000
    @JvmStatic fun recordingUnlock() = active?.let { !it.fold && collecting(it) } == true
    @JvmStatic fun wallpaperSnapshot(report: String) {
        active?.let { if (!it.fold && collecting(it)) it.wallpaperReport=report }
    }
    @JvmStatic fun wallpaperStatus() = if (recordingUnlock()) "Unlock capture active" else "Unlock trace idle"
    @JvmStatic fun wallpaperEvent(note: String) {
        val s = active ?: return
        if (!s.fold && collecting(s)) s.mark("WALLPAPER $note")
    }
    @JvmStatic fun describe(c: Context, fold: Boolean): String {
        val s = active
        if (s == null) {
            val p = prefs(c); val k = key(fold)
            if (p.getBoolean("$k.pending",false)) return if (lastFile(c,fold)!=null) "Capture saved · ZIP available"
                else "Capture interrupted when Duo stopped. Tap Start to retry."
            val message = p.getString("$k.status",null)
            if (message?.startsWith("Capture saved")==true && lastFile(c,fold)==null)
                return "The saved ZIP is no longer available. Tap Start to record again."
            return message ?: if (lastFile(c,fold)!=null) "Previous capture available" else "Ready to capture"
        }
        val name = if (s.pacing) "frame pacing" else if (s.fold) "fold" else "unlock"
        if (s.saving) return "Saving $name capture…"
        if (s.start == 0L) return "Starting $name capture…"
        val seconds = ceil((s.start+30_000-now()).coerceAtLeast(0)/1000.0).toInt()
        return "Capturing · $seconds s left · $name\n${s.source}"
    }

    @JvmOverloads fun start(context: Context, fold: Boolean, pacing: Boolean = false) {
        if (active != null) return
        val s = Session(context.applicationContext,fold,pacing)
        active = s; running.value = true
        val p = prefs(s.c); val k = key(fold)
        p.edit().putBoolean("$k.pending",true).putString("$k.id",s.id).remove("$k.file").remove("$k.status").apply()
        try {
            check(s.work.mkdirs()) { "Cannot create private capture folder" }
            io.execute {
                // No previous process can still own one of this app's older staging directories.
                s.work.parentFile?.listFiles().orEmpty().filter { it!=s.work && it.isDirectory &&
                    it.name.matches(Regex("[0-9]+-[0-9]+")) }.forEach { it.deleteRecursively() }
            }
            s.mark("TAP wallMs=${System.currentTimeMillis()} elapsedNs=${SystemClock.elapsedRealtimeNanos()} build=${BuildConfig.VERSION_NAME}")
            if (s.focused) {
                begin(s,"Sampling both panels and frame timing")
                return
            }
            if (!PrivilegedAccess.pingBinder() || PrivilegedAccess.checkSelfPermission() != 0) {
                begin(s,"Capture helper unavailable. Check Connection & setup for compositor access.")
                return
            }
            val args = PrivilegedAccess.UserServiceArgs(ComponentName(s.c,FlashTraceService::class.java))
                .daemon(false).processNameSuffix("flash_capture").version(BuildConfig.VERSION_CODE)
            val connection = object: ServiceConnection {
                override fun onServiceConnected(name: ComponentName, b: IBinder) {
                    if (active !== s || s.start != 0L) return
                    s.binder = b
                    io.execute {
                        val result = runCatching { call(s,b,if(s.pacing)FlashTraceService.START_PACING else FlashTraceService.START,File(s.work,"live-trace.part")) }
                        main.post {
                            if (active !== s || s.start != 0L) return@post
                            result.onSuccess {
                                s.remoteStarted = true
                                s.mark("SHELL_START elapsed=${it.getLong("began")}")
                                updateShell(s,it)
                                begin(s,s.source)
                            }.onFailure { begin(s,"Compositor start failed: ${it.message}") }
                        }
                    }
                }
                override fun onServiceDisconnected(name: ComponentName) {}
            }
            s.binding = HelperBinding(args,"Flash capture helper",connection) { reason ->
                if (active === s && !s.saving) {
                    s.binder = null; s.remoteDone = true; s.shell = reason; s.source = reason
                    if (s.start == 0L) begin(s,reason) else s.mark(reason)
                }
            }
            s.binding?.start()
            main.postDelayed({
                if (active === s && s.start == 0L) {
                    s.binding?.close(); s.binder = null
                    begin(s,"Capture helper did not start within 8 seconds. Recording phone events.")
                }
            },8000)
        } catch (e: Exception) {
            if (s.work.isDirectory) begin(s,"Compositor unavailable: ${e.message}")
            else complete(s,null,"Capture could not start: ${e.message}")
        }
    }

    private fun begin(s: Session, note: String) {
        if (active !== s || s.start != 0L) return
        s.source = note
        if (!s.remoteStarted) s.shell = note
        try {
            s.start = now()
            if(s.pacing) {
                val selected=s.c.getSharedPreferences("standalone",0)
                val thermal=s.c.getSystemService(PowerManager::class.java).currentThermalStatus
                s.mark("SETTINGS mode=${s.mode} coordinatedV2=${FoldingModeSettings.coordinatedLive(RuntimeSettings.get(s.c))} thermal=$thermal contentCap=${selected.getInt("content_fps",120)} effectPercent=${GlassEffectSettings.resolution(selected)}")
            }
            if (!s.focused) {
                if (!s.pacing) FoldDiagnostics.startCapture(s.c,s.start+30_000)
                watch(s)
            }
            if (s.fold && !s.pacing) s.imageEpoch = CompositionDiagnostic.arm(s.c,true,30_000,s.id)
            s.mark("CAPTURING $note. WallMs=${System.currentTimeMillis()} elapsedNs=${SystemClock.elapsedRealtimeNanos()}")
            if (!s.fold) snapshot(s,"start of unlock recording")
            tick(s)
        } catch (e: Exception) {
            unwatch(s)
            complete(s,null,"Capture could not start: ${e.message}")
        }
    }
    private fun watch(s: Session) {
        if(s.pacing) {
            var previous=Float.NaN
            s.angleObserver=LiveAngles.Listener { angle, stamp ->
                if(angle.isFinite() && angle!=previous && collecting(s)) {
                    s.mark("HINGE angle=$angle reportedElapsedNs=$stamp callbackMonotonicNs=${System.nanoTime()}")
                    previous=angle
                }
            }.also{LiveAngles.add(it)}
        }
        val dm = s.c.getSystemService(DisplayManager::class.java)
        val power = s.c.getSystemService(PowerManager::class.java)
        var prior = ""
        fun sample(cause: String, id: Int) {
            if (s.saving || now() > s.start+30_000) return
            val d = dm.getDisplay(id)
            val description = if (d == null) "removed" else
                "state=${d.state} physical=${PanelIdentity.identity(d)} mode=${d.mode.physicalWidth}x${d.mode.physicalHeight}@${d.mode.refreshRate}Hz rotation=${d.rotation}"
            if (id == Display.DEFAULT_DISPLAY) {
                if (description != prior) {
                    val changed = prior.isNotEmpty()
                    prior = description
                    s.mark("D0 $description interactive=${power.isInteractive} $cause")
                    if (changed && !s.pacing) snapshot(s,"D0 $description")
                }
            } else s.mark("D$id $description $cause")
        }
        s.displays = object: DisplayManager.DisplayListener {
            override fun onDisplayChanged(id: Int) = sample("changed",id)
            override fun onDisplayAdded(id: Int) = sample("added",id)
            override fun onDisplayRemoved(id: Int) = sample("removed",id)
        }.also { dm.registerDisplayListener(it,main) }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT)
        }
        s.receiver = object: BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (s.saving || now()>s.start+30_000) return
                s.mark("SCREEN ${i.action} interactive=${power.isInteractive}")
                if (!s.fold) {
                    snapshot(s,i.action ?: "screen")
                    if (i.action != Intent.ACTION_SCREEN_OFF) main.postDelayed({
                        if (active === s && !s.saving && now()<s.start+30_000) snapshot(s,"after ${i.action}")
                    },325)
                }
            }
        }.also { s.c.registerReceiver(it,filter,Context.RECEIVER_EXPORTED) }
        dm.displays.forEach { sample("initial",it.displayId) }
    }
    private fun unwatch(s: Session) {
        s.displays?.let { runCatching { s.c.getSystemService(DisplayManager::class.java).unregisterDisplayListener(it) } }
        s.receiver?.let { runCatching { s.c.unregisterReceiver(it) } }
        s.angleObserver?.let{LiveAngles.remove(it)}; s.angleObserver=null
        s.displays = null; s.receiver = null
    }
    private fun call(s: Session, b: IBinder, op: Int, file: File? = null): Bundle {
        val p = Parcel.obtain(); val r = Parcel.obtain()
        try {
            p.writeInterfaceToken(FlashTraceService.TOKEN); p.writeString(s.id)
            val fd = file?.let { ParcelFileDescriptor.open(it,ParcelFileDescriptor.MODE_CREATE or
                ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY) }
            fd.use {
                if (it != null) p.writeTypedObject(it,0)
                check(b.transact(op,p,r,0)) { "Capture helper does not support this operation" }
                r.readException()
                return checkNotNull(r.readBundle()) { "Empty capture helper reply" }
            }
        } finally { p.recycle(); r.recycle() }
    }
    private fun updateShell(s: Session, result: Bundle) {
        s.shell = result.getString("detail","Missing helper status")
        s.remoteDone = result.getBoolean("done")
        val bytes = result.getLong("bytes")
        s.source = when {
            s.remoteDone && bytes == 0L -> "Compositor returned no data. Recording other diagnostics. ${s.shell.take(160)}"
            s.remoteDone -> "Compositor recording ended · $bytes bytes"
            bytes > 0 -> "Compositor trace receiving data"
            else -> "Recording phone events · waiting for compositor data"
        }
    }
    private fun tick(s: Session) {
        if (active !== s || s.saving) return
        if (now() >= s.start+30_000) { end(s); return }
        val b = s.binder
        if (b != null && s.remoteStarted && !s.remoteDone) io.execute {
            val result = runCatching { call(s,b,FlashTraceService.STATUS) }
            main.post {
                if (active !== s || s.saving) return@post
                result.onSuccess { updateShell(s,it) }.onFailure {
                    s.shell = "Capture helper disconnected: ${it.message}"; s.source = s.shell; s.remoteDone = true
                }
            }
        }
        main.postDelayed({ tick(s) },750)
    }
    private fun snapshot(s: Session, reason: String) {
        val b = s.binder ?: return
        if (!s.remoteStarted || s.dumpCount >= 6 || s.dumpBusy || now()-s.lastDump < 280) return
        s.dumpBusy = true; s.lastDump = now()
        val n = ++s.dumpCount
        s.mark("SNAPSHOT $n requested $reason")
        dumps.execute {
            for ((op,name) in listOf(FlashTraceService.LAYERS to "layers.winscope", FlashTraceService.DISPLAY to "display.txt")) {
                if (!collecting(s)) break
                val outcome = runCatching { call(s,b,op,File(s.work,"$n-$name")) }
                outcome.onSuccess { s.mark("SNAPSHOT $n $name began=${it.getLong("began")} ended=${it.getLong("ended")} ${it.getString("detail")}") }
                    .onFailure { s.mark("SNAPSHOT $n $name unavailable: ${it.message}") }
            }
            main.post { s.dumpBusy = false }
        }
    }
    private fun end(s: Session) {
        s.saving = true; s.end = s.start+30_000; unwatch(s)
        if (!s.focused && !s.pacing) FoldDiagnostics.endCapture(s.end)
        if(s.pacing) {
            val mode=FoldingModeSettings.selected(s.c.getSharedPreferences("standalone",0))
            s.mark("FINAL mode=$mode thermal=${s.c.getSystemService(PowerManager::class.java).currentThermalStatus}")
        }
        s.mark("WINDOW_END scheduled=${s.end} received=${now()}")
        val renderer = if (s.focused || s.pacing) "" else HandoffStartupTrace.report()
        val power = if (s.focused || s.pacing) "" else LiveAngles.screenshotTrace
        val timeline = if (s.focused || s.pacing) "" else FoldDiagnostics.export()
        if (s.focused || s.pacing) B8Presentation.activeLiveSummary()?.let { (token, summary) ->
            if (token in s.legs) s.legs[token] = summary
        }
        if(s.pacing)B8Presentation.stopPacing()
        val summaries = s.legs.toMap()
        val flushed = CountDownLatch(1)
        s.imageEpoch?.let { CompositionDiagnostic.endWindow(it) { flushed.countDown() } } ?: flushed.countDown()
        // Queue after already-issued snapshots. All archive work is off the render/angle threads.
        dumps.execute {
            val result = runCatching {
                if (s.focused) {
                    check(flushed.await(30,TimeUnit.SECONDS)) { "Timed out finishing image files" }
                    return@runCatching synchronized(CompositionDiagnostic.fileLock) {
                        FlashReport.writeFocused(File(s.c.cacheDir,"exports"),CompositionDiagnostic.folder(s.c),
                            Build.MODEL,s.id,s.start,s.end,summaries)
                    }
                }
                if (!flushed.await(5,TimeUnit.SECONDS)) s.mark("Image writer did not drain before export")
                val b = s.binder
                val deadline = now()+9500
                if (b!=null && s.remoteStarted) {
                    var writerFinished = false
                    do {
                        val reply = try { call(s,b,FlashTraceService.STATUS) } catch (e: Exception) {
                            s.shell = "Final compositor status unavailable: ${e.message}"; break
                        }
                        s.shell = reply.getString("detail","Missing final status")
                        if (reply.getBoolean("done")) {
                            writerFinished = true
                            s.mark("SHELL_END elapsed=${reply.getLong("ended")}")
                            val partial = File(s.work,"live-trace.part")
                            if (partial.length()>0) java.nio.file.Files.move(partial.toPath(),File(s.work,"surfaceflinger.perfetto-trace").toPath())
                            break
                        }
                        if (now() < deadline) Thread.sleep(200)
                    } while (now()<deadline)
                    if (!writerFinished) {
                        s.shell = "Compositor output completion unconfirmed. ${s.shell}"
                        s.mark(s.shell)
                    }
                }
                if(s.pacing) return@runCatching FlashReport.writePacing(File(s.c.cacheDir,"exports"), s.work, s.id,
                    s.mode, Build.MODEL, s.shell, s.markers(), summaries)
                s.wallpaperReport?.let { File(s.work,"wallpaper-host-last-report.txt").writeText(it) }
                FlashReport.write(File(s.c.cacheDir,"exports"),if (s.fold) CompositionDiagnostic.folder(s.c) else null,
                    null,Build.MODEL,s.work,s.id,s.start,s.end,
                    s.shell,s.markers(),power,renderer,timeline)
            }
            main.post {
                result.onSuccess { complete(s,it.file,"Capture saved · ${it.summary}") }
                    .onFailure { complete(s,null,"Could not save capture: ${it.message}") }
            }
        }
    }
    private fun complete(s: Session, file: File?, message: String) {
        if (!s.focused && !s.pacing && s.start>0) FoldDiagnostics.endCapture(s.start+30_000)
        if(s.pacing)B8Presentation.stopPacing()
        s.binding?.close()
        val k = key(s.fold)
        prefs(s.c).edit().putBoolean("$k.pending",false).putString("$k.file",file?.name).putString("$k.status",message).apply()
        if (active === s) { active = null; running.value = false }
        io.execute {
            s.work.deleteRecursively()
            val exports = File(s.c.cacheDir,"exports")
            val prefix = if (s.fold) "Duo-fold-flash-" else "Duo-unlock-trace-"
            exports.listFiles().orEmpty().filter { it.name.startsWith(prefix) && it.extension=="zip" }
                .sortedByDescending { it.lastModified() }.drop(2).forEach { it.delete() }
        }
    }
    fun lastFile(c: Context, fold: Boolean): File? {
        val p = prefs(c); val k = key(fold)
        val prefix = if (fold) "Duo-fold-flash-" else "Duo-unlock-trace-"
        val name = if (p.getBoolean("$k.pending",false)) {
            if (active!=null) return null
            prefix + (p.getString("$k.id",null) ?: return null) + ".zip"
        } else p.getString("$k.file",null) ?: if (!fold && !p.contains("$k.status"))
            c.getSharedPreferences("unlock_trace",0).getString("zip",null) else null
        if (name==null || !name.matches(Regex("${prefix}[0-9-]+\\.zip"))) return null
        return File(File(c.cacheDir,"exports"),name).takeIf { it.isFile && it.length()>0 }
    }
    fun share(c: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(c,c.packageName+".files",file)
        return Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"; putExtra(Intent.EXTRA_STREAM,uri)
            clipData = ClipData.newRawUri("Duo trace",uri); addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        },"Share capture")
    }
}
