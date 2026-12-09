package org.duofold.live;

/** Main-thread pacing. Two outstanding presentations may overlap, with only one GPU draw at once. */
final class B8FramePipeline {
    private static final int LIMIT = 2;
    private final long[] tickets = new long[LIMIT];
    private final long[] startedAt = new long[LIMIT];
    private long serial, drawing, lastCompleted;
    private int count, peak;
    private boolean waitingForBuffer;

    boolean canBegin() { return !waitingForBuffer && drawing == 0 && count < LIMIT; }
    void awaitBuffer() { waitingForBuffer = true; }
    void bufferAvailable() { waitingForBuffer = false; }

    long begin(long now) {
        if (!canBegin()) throw new IllegalStateException("Frame pipeline full");
        drawing = ++serial;
        tickets[count] = drawing;
        startedAt[count++] = now;
        peak = Math.max(peak, count);
        return drawing;
    }

    void submitted(long ticket) { if (drawing == ticket) drawing = 0; }
    void latched(long ticket) { submitted(ticket); }

    private int indexOf(long ticket) {
        for (int i = 0; i < count; i++) if (tickets[i] == ticket) return i;
        return -1;
    }

    private boolean retire(long ticket) {
        int index = indexOf(ticket);
        if (index < 0) return false;
        // Keep the older outstanding frame in slot zero for the watchdog.
        count--;
        tickets[index] = tickets[count];
        startedAt[index] = startedAt[count];
        submitted(ticket);
        return true;
    }

    boolean complete(long ticket) {
        if (!retire(ticket) || ticket <= lastCompleted) return false;
        lastCompleted = ticket;
        return true;
    }
    void discard(long ticket) { retire(ticket); }
    boolean contains(long ticket) { return indexOf(ticket) >= 0; }
    boolean pending() { return count != 0; }
    long oldestAge(long now) { return pending() ? Math.max(0, now - startedAt[0]) : 0; }
    String report() {
        return "inFlight="+count+" peakInFlight="+peak+" limit="+LIMIT+" waitingForBuffer="+waitingForBuffer
                +"; submission-paced at vsync, release-fence buffer reuse";
    }
}
