package org.duofold.live;

import android.content.Context;
import android.os.Bundle;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

// Keep the shell samples independent of both the app Display and its compositor.
class LiveAngles {
    static void handoffReady() {}
    static volatile Bundle reply;
    static volatile CountDownLatch entered, resume;
    static final AtomicInteger reads = new AtomicInteger();
    static Bundle startupPanels(long session) throws Exception {
        Bundle observed = reply;
        CountDownLatch waiting = resume;
        if (waiting != null) {
            entered.countDown();
            if (!waiting.await(2, TimeUnit.SECONDS)) throw new IllegalStateException("blocked test IPC");
        }
        reads.incrementAndGet();
        return observed;
    }
}
class RuntimeSettings {
    static volatile boolean enabled = true;
    private static final RuntimeSettings instance = new RuntimeSettings();
    static RuntimeSettings get(Context c) { return instance; }
    boolean getBoolean(String name, boolean fallback) { return enabled; }
}
class FoldingModeSettings {
    static volatile boolean v2 = true;
    static boolean standaloneLiveV2(RuntimeSettings settings) { return v2; }
}
class RuntimeConsent {
    static volatile boolean consent = true;
    static boolean ready(Context c) { return consent; }
}
