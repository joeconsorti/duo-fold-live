package org.duofold.live.wallpaperlayer;

/** Temporarily withdraw the unanchored photo behind a verified fullscreen app. */
final class AppHandoffPhoto {
    // The foreground observer normally refreshes an idle app every five seconds.
    private static final long FOREGROUND_MAX_AGE_MS = 6500;
    private long foregroundAt = -1;
    private boolean opaque;
    private long latestLeg;
    private long deadline;
    private boolean hiding;
    private boolean previewReady;
    private long settingsUntil;

    boolean newLeg(long leg, long now) {
        return leg > latestLeg && leg <= now;
    }

    void leftSettingsWindow() {
        settingsUntil = 0;
    }

    void foreground(boolean opaqueApp, long when) {
        if (when < foregroundAt) return;
        foregroundAt = when;
        opaque = opaqueApp;
        if (!opaqueApp) {
            deadline = 0;
            hiding = false;
        } else if (when >= latestLeg && when < deadline) {
            hiding = true;
        }
    }

    void unknown(long when) {
        if (when < foregroundAt) return;
        foregroundAt = when;
        opaque = false;
    }

    boolean motion(long leg, long until, long now) {
        return motion(leg, until, now, false);
    }

    boolean motion(long leg, long until, long now, boolean focusedSettings) {
        return motion(leg, until, now, focusedSettings, true);
    }

    boolean motion(long leg, long until, long now, boolean focusedSettings, boolean hasPreview) {
        if (leg <= 0) {
            deadline = 0;
            settingsUntil = 0;
            hiding = false;
            previewReady = false;
        } else if (newLeg(leg, now)) {
            latestLeg = leg;
            deadline = until;
            previewReady = hasPreview;
            // The activity can attest to its own opaque window while the shell
            // still has no accessibility or root-task sample for the new display.
            settingsUntil = focusedSettings ? until : 0;
            hiding = opaque && foregroundAt >= 0 && foregroundAt <= now
                    && now - foregroundAt <= FOREGROUND_MAX_AGE_MS;
            return true;
        } else if (leg == latestLeg) {
            previewReady = hasPreview;
            if (now < deadline) deadline = until;
            if (now < settingsUntil) settingsUntil = until;
        }
        return false;
    }

    long hiddenUntil(long now) {
        long until = Math.max(hiding ? deadline : 0, settingsUntil);
        return previewReady && now < until ? until : 0;
    }
}
