package org.duofold.live

import android.os.SystemClock
import android.view.Display

/** Small process-local record of transitions. Collection reuses the reader and display callbacks. */
internal class FoldReportHistory(private val nowMs: () -> Long) {
    companion object { @JvmField val shared = FoldReportHistory { SystemClock.elapsedRealtime() } }
    enum class Section(val label: String, val initial: Boolean) {
        ROUTE("Handoff and settling", true),
        POWER("Display power and size", true),
        MOTION("Detailed hinge movement", false),
        TIMING("Reader timing", false);
        val key get() = "fold_report_" + name.lowercase(java.util.Locale.ROOT)
    }

    private data class Event(val time: Long, val section: Section, val text: String)
    private class History {
        val events = ArrayDeque<Event>()
        val displays = mutableMapOf<Int, String>()
        var route = ""
        var base = -99
        var held = -1L
        var angle = Float.NaN
        var motion = 0
        var endpoint = ""
        var bucket = -1
    }

    private val histories = linkedMapOf<String, History>()
    private var lastMode = ""
    private fun history(mode: String) = histories.getOrPut(mode) { History() }
    private fun History.add(section: Section, text: String) {
        if (events.size >= 180) events.removeFirst()
        events.addLast(Event(nowMs(), section, text))
    }

    @Synchronized fun sample(mode: String, angle: Float, open: Float, base: Int,
                                        held: Long, route: String, detailed: Boolean) {
        val h = history(mode)
        if (mode != lastMode) {
            lastMode = mode
            h.add(Section.ROUTE, "Mode active")
            h.angle = Float.NaN
            h.motion = 0
            h.held = -1
            h.endpoint = ""
            h.bucket = -1
            h.route = ""
            h.base = -99
            h.displays.clear()
        }
        val valid = angle.isFinite()
        val changed = h.route != route
        if (changed || h.base != base || h.held != held) {
            val pose = if (valid) "${Math.round(angle)}°" else "angle unavailable"
            if (changed) h.add(Section.ROUTE, "$pose · ${route.substringBefore('\n')}")
            if (h.base != base) h.add(Section.ROUTE, "$pose · base posture $base")
            if (h.held != held && (held > 0 || h.held > 0)) h.add(Section.ROUTE, "$pose · " + if (held > 0) "settle entered" else "settle released")
            h.route = route
            h.base = base
            h.held = held
        }
        if (!valid) { h.angle = Float.NaN; return }
        val end = when { angle <= 1 -> "closed"; angle >= open -> "open"; else -> "" }
        if (end != h.endpoint && end.isNotEmpty()) h.add(Section.ROUTE, "${Math.round(angle)}° · $end endpoint")
        h.endpoint = end
        if (!h.angle.isFinite()) h.angle = angle
        val delta = angle - h.angle
        if (kotlin.math.abs(delta) >= 5f) {
            val direction = if (delta > 0) 1 else -1
            if (direction != h.motion) h.add(Section.ROUTE, "${Math.round(angle)}° · " + if (direction > 0) "opening" else "closing")
            h.motion = direction
            h.angle = angle
        }
        if (!detailed) { h.bucket = -1; return }
        val bucket = (angle / 10).toInt()
        if (bucket != h.bucket) h.add(Section.MOTION, "${Math.round(angle)}°")
        h.bucket = bucket
    }

    @Synchronized fun display(mode: String, id: Int, display: Display?) {
        if (id !in 0..1) return
        val value = if (display == null) "unavailable" else {
            val size = display.mode
            val state = when (display.state) { Display.STATE_ON -> "ON"; Display.STATE_OFF -> "OFF"; else -> "state ${display.state}" }
            val panel = PanelIdentity.identity(display)
            "$state · ${size.physicalWidth}×${size.physicalHeight} · $panel"
        }
        recordDisplay(mode, id, value)
    }

    @Synchronized fun screenEvent(mode: String, action: String) {
        history(mode).add(Section.POWER, action.substringAfterLast('.'))
    }

    @Synchronized fun recordDisplay(mode: String, id: Int, value: String) {
        val h = history(mode)
        if (h.displays.put(id, value) != value) h.add(Section.POWER, "D$id $value")
    }

    @Synchronized fun report(sections: Set<Section>): String = buildString {
        val now = nowMs()
        for ((mode, h) in histories) {
            val rows = h.events.filter { it.section in sections }.takeLast(70)
            if (rows.isEmpty()) continue
            appendLine("\n${modeLabel(mode)} · recent events")
            appendLine("First row ${(now - rows.first().time) / 1000}s ago")
            for (row in rows) appendLine("+${row.time - rows.first().time} ms  ${row.text}")
        }
    }.trimEnd()

    fun modeLabel(mode: String) = when (mode) {
        FoldingModeSettings.LIVE_V3 -> FoldingModeSettings.LIVE_V3_LABEL
        FoldingModeSettings.LIVE_V2 -> FoldingModeSettings.LIVE_V2_LABEL
        FoldingModeSettings.LIVE -> FoldingModeSettings.LIVE_LABEL
        FoldingModeSettings.SCREENSHOT_V2 -> FoldingModeSettings.SCREENSHOT_V2_LABEL
        else -> FoldingModeSettings.DUO_LABEL
    }
}
