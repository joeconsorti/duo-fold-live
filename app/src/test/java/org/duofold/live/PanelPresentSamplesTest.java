package org.duofold.live;

import static org.junit.Assert.*;
import org.junit.Test;

public class PanelPresentSamplesTest {
    @Test public void deliveryOrderAndMergedTransactionsCannotInflateFrameRate() {
        PanelPresentSamples s = new PanelPresentSamples(90_000_000L);
        long[] timestamps = {100, 116, 108, 116, 166, 226};
        for (long stamp : timestamps) { s.submitted(); s.record(stamp * 1_000_000L); }
        String report = s.report();
        assertTrue(report.contains("times=5 first observed after hinge-input receipt=10.00 ms"));
        assertTrue(report.contains("median=29.00 ms p95=60.00 ms gaps>=50ms=2 longest=60.00 ms"));
        assertFalse(report.contains("PARTIAL"));
        assertEquals(report, s.report());
    }

    @Test public void gapsWithMissingSignalsAreExplicitlyPartial() {
        PanelPresentSamples s = new PanelPresentSamples(0);
        for (int i=0; i<5; i++) s.submitted();
        s.record(Long.MAX_VALUE); s.record(-1); s.record(30_000_000L); s.record(80_000_000L);
        String report = s.report();
        assertTrue(report.contains("PARTIAL coverage"));
        assertTrue(report.contains("missing/pending=2 callbacksOutstanding=1"));
        assertTrue(report.contains("receipt=unmeasured"));
        assertTrue(report.contains("gaps>=50ms=1"));
    }

    @Test public void countsIntervalsAboveOneAndAHalfTargetPeriods() {
        PanelPresentSamples s = new PanelPresentSamples(0);
        for (long stamp : new long[]{1, 8_333_334L, 20_833_333L, 33_333_333L, 50_000_001L, 50_000_001L}) {
            s.submitted();
            s.record(stamp);
        }
        assertTrue(s.report().contains("gaps>=12.50ms (1.5 periods at 120Hz)=2/4"));
    }

    @Test public void absenceAndSingletonHaveNoFakeIntervals() {
        PanelPresentSamples s = new PanelPresentSamples(200L);
        assertTrue(s.report().contains("fences unmeasured"));
        s.submitted(); s.record(100L);
        assertTrue(s.report().contains("receipt=unmeasured; intervals unmeasured"));
    }
}
