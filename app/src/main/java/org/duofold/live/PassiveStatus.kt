package org.duofold.live

import android.content.Context
import android.os.Build

/** Reads already-published animation state. No service calls, sampling or capture on copy. */
internal object PassiveStatus {
    fun report(context: Context): String {
        val prefs = context.getSharedPreferences("standalone",0)
        val mode = FoldingModeSettings.selected(prefs)
        val sections = FoldReportHistory.Section.values().filter { prefs.getBoolean(it.key,it.initial) }.toSet()
        val label = FoldReportHistory.shared.modeLabel(mode)
        return buildString {
            appendLine("Duo Fold Live ${BuildConfig.VERSION_NAME} · ${Build.MODEL} / Android ${Build.VERSION.RELEASE}")
            appendLine(label)
            appendLine(StandaloneService.instance?.status ?: "Accessibility disconnected")
            appendLine(LiveAngles.status)
            if (FoldReportHistory.Section.ROUTE in sections) {
                if (FoldingModeSettings.coordinatedLive(RuntimeSettings.get(context))) append(B8Presentation.focusedStatus())
                else append(LiveAngles.handoffStatus)
            }
            appendLine()
            if (FoldReportHistory.Section.TIMING in sections) appendLine(LiveAngles.latencyReport())
            append(FoldReportHistory.shared.report(sections))
            if (FoldReportHistory.Section.POWER in sections) append("\nPower rows are Android display callbacks. Short transitions can fall between callbacks.")
        }.trimEnd()
    }
}
