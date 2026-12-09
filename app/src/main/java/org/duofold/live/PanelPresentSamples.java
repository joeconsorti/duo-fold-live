package org.duofold.live;

import java.util.Arrays;
import java.util.Locale;

/** Per physical glass layer, allocated only for a timed capture. All times are CLOCK_MONOTONIC. */
final class PanelPresentSamples {
    // A 30 s recording at 120 Hz contains at most 3,600 displayed frames per panel.
    private static final int LIMIT = 8192;
    private long[] times = new long[128];
    private int count, missing, overflow, submitted;
    private final long inputNs;

    PanelPresentSamples(long inputNs) { this.inputNs = inputNs; }
    void submitted() { submitted++; }
    void record(long signalNs) {
        if (signalNs <= 0 || signalNs == Long.MAX_VALUE) {
            missing++;
            return;
        }
        if (count == LIMIT) {
            overflow++;
            return;
        }
        if (count == times.length) times = Arrays.copyOf(times, count * 2);
        times[count++] = signalNs;
    }

    String report() {
        String coverage = "submitted=" + submitted + " sampled=" + count + " missing/pending=" + missing
                + " callbacksOutstanding=" + Math.max(0, submitted-count-missing-overflow) + " overflow=" + overflow;
        if (count == 0) return "glass present fences unmeasured; " + coverage;
        long[] sorted = Arrays.copyOf(times, count);
        Arrays.sort(sorted);
        // Merged transactions may share a present; delivery can arrive out of order.
        int frames = 1;
        for (int i = 1; i < count; i++) if (sorted[i] != sorted[frames-1]) sorted[frames++] = sorted[i];
        String first = inputNs > 0 && sorted[0] >= inputNs ? ms(sorted[0]-inputNs) + " ms" : "unmeasured";
        boolean complete = count == submitted && missing == 0 && overflow == 0;
        String head = (complete ? "" : "PARTIAL coverage (observed gaps may span unsampled presents); ")
                + "glass present-fence times=" + frames + " first observed after hinge-input receipt=" + first + "; ";
        if (frames == 1) return head + "intervals unmeasured; " + coverage;
        long span = sorted[frames-1] - sorted[0];
        int intervals = frames-1, gaps = 0, slowFor120 = 0;
        for (int i = 0; i < intervals; i++) {
            sorted[i] = sorted[i+1] - sorted[i];
            if (sorted[i] >= 50_000_000L) gaps++;
            if (sorted[i] >= 12_500_000L) slowFor120++;
        }
        Arrays.sort(sorted, 0, intervals);
        double median = sorted[intervals/2] / 2.0 + sorted[(intervals-1)/2] / 2.0;
        return head + String.format(Locale.US,
                "%.1f/s median=%.2f ms p95=%s ms gaps>=50ms=%d longest=%s ms; gaps>=12.50ms (1.5 periods at 120Hz)=%d/%d; %s",
                intervals * 1e9 / span, median / 1e6, ms(sorted[(intervals*95+99)/100-1]),
                gaps, ms(sorted[intervals-1]), slowFor120, intervals, coverage);
    }
    private static String ms(long ns) { return String.format(Locale.US, "%.2f", ns/1e6); }
}
