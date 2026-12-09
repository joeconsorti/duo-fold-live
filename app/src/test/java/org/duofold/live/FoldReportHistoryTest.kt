package org.duofold.live

import org.junit.Assert.*
import org.junit.Test

class FoldReportHistoryTest {
    @Test fun compareTwoModesAfterTheFact() {
        var now = 500L
        val h = FoldReportHistory { now }
        fun sample(mode: String, angle: Float, held: Long = 0) {
            now += 50
            h.sample(mode, angle, 175f, 3, held, if (held > 0) "native" else "moving", false)
        }
        sample("live_v3", 20f)
        sample("live_v3", 50f, 550)
        h.recordDisplay("live_v3", 0, "OFF")
        h.recordDisplay("live_v3", 0, "OFF")
        now += 130
        h.recordDisplay("live_v3", 0, "ON")
        sample("live_v3", 178f)
        sample("live", 20f)
        sample("live", 50f, 800)
        val report = h.report(setOf(FoldReportHistory.Section.ROUTE, FoldReportHistory.Section.POWER))
        assertTrue(report.contains("V3 (Experimental)"))
        assertTrue(report.contains("Legacy"))
        assertTrue(report.contains("settle entered"))
        assertTrue(report.contains("settle released"))
        assertEquals(1, Regex("D0 OFF").findAll(report).count())
        assertFalse(h.report(setOf(FoldReportHistory.Section.ROUTE)).contains("D0 OFF"))
        assertFalse(h.report(setOf(FoldReportHistory.Section.POWER)).contains("settle"))
        assertTrue(h.report(setOf(FoldReportHistory.Section.MOTION)).isBlank())
    }

    @Test fun detailedHingeIsOptionalAndReportIsBounded() {
        var now = 0L
        val h = FoldReportHistory { now++ }
        repeat(300) { h.sample("live", (it % 17 * 10).toFloat(), 175f, 3, 0, "moving", true) }
        val rows = h.report(setOf(FoldReportHistory.Section.MOTION)).lines().filter { it.startsWith("+") }
        assertEquals(70, rows.size)
        assertTrue(h.report(emptySet()).isBlank())
    }
}
