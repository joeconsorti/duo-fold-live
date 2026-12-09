package org.duofold.live

import android.content.Context
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Same capture controls in both settings screens. The visible view never owns the recording. */
class FlashCapturePanel(context: Context, private val fold: Boolean): LinearLayout(context) {
    private val status = TextView(context)
    private var actionStatus = ""
    private var copying = false
    private val start = button(if (fold) "Start 30-second flash capture" else "Start 30-second unlock capture")
    private val pacing = if (fold) button("Record 30 seconds of frame pacing") else null
    private val share = button(if (fold) "Share fold recording" else "Share unlock trace")
    private val save = button("Save trace to Downloads")
    private var refresh: Job? = null
    init {
        orientation = VERTICAL
        val intro = TextView(context).apply {
            text = if (fold && FoldingModeSettings.coordinatedLive(RuntimeSettings.get(context)))
                "Unfold once and fold once during the countdown. The ZIP pairs app images with both screen captures and their frame timings."
                   else if (fold) "Fold flash capture includes screen images and layer names. Unfold once and fold once while the countdown runs."
                   else "Unlock capture records display and window metadata. Go Home, lock, then unlock during the countdown."
        }
        addView(intro,0)
        status.isSingleLine = false
        status.setPadding(0,(8*resources.displayMetrics.density).toInt(),0,(8*resources.displayMetrics.density).toInt())
        addView(status,2)
        start.setOnClickListener {
            actionStatus = ""
            FlashCapture.start(context,fold); render()
            status.announceForAccessibility(status.text)
        }
        pacing?.setOnClickListener {
            actionStatus = ""
            FlashCapture.start(context,true,pacing=true); render()
            status.announceForAccessibility(status.text)
        }
        share.setOnClickListener {
            val file = FlashCapture.lastFile(context,fold)
            if (file == null) actionStatus = "Capture file unavailable. Start a new recording."
            else runCatching { context.startActivity(FlashCapture.share(context,file)) }
                .onFailure { actionStatus = "Could not share ZIP: ${it.message}" }
            render()
        }
        save.setOnClickListener {
            val file = FlashCapture.lastFile(context,fold) ?: return@setOnClickListener
            copying = true; actionStatus = "Saving to Downloads…"; render()
            val app = context.applicationContext
            exportWorker.execute {
                val message = runCatching { "Saved to Downloads/DuoFoldLive/${DiagnosticDownloads.save(app,file)}" }
                    .getOrElse { "Could not save ZIP: ${it.message}" }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    copying = false; actionStatus = message
                    if (isAttachedToWindow) render()
                }
            }
        }
        render()
    }
    private fun button(label: String) = Button(context).also {
        it.isAllCaps = false; it.text = label; addView(it)
    }
    private fun render() {
        val busy = FlashCapture.busy()
        val message = FlashCapture.describe(context,fold)
        start.isEnabled = !busy && !copying
        pacing?.isEnabled = !busy && !copying
        val label = when {
            busy -> message.lineSequence().first()
            fold -> "Start 30-second flash capture"
            else -> "Start 30-second unlock capture"
        }
        if (start.text.toString()!=label) start.text=label
        val available = !busy && FlashCapture.lastFile(context,fold)!=null
        share.isEnabled = available; save.isEnabled = available && !copying
        val value = if (actionStatus.isEmpty() || busy) message else "$message\n$actionStatus"
        if (status.text.toString()!=value) status.text=value
    }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        refresh = CoroutineScope(Dispatchers.Main.immediate).launch {
            FlashCapture.running.collectLatest { recording ->
                render()
                while (recording) { delay(500); render() }
            }
        }
    }
    override fun onDetachedFromWindow() { refresh?.cancel(); refresh=null; super.onDetachedFromWindow() }
    companion object { private val exportWorker=Executors.newSingleThreadExecutor() }
}
