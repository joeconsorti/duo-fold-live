package org.duofold.live.experimental.b8;

import android.os.Binder;
import android.os.Bundle;
import android.os.SystemClock;

/** V1 glass over a native primary app. The primary changes physical panels during motion. */
public final class LivePeerHandoff {
    static final float TRAVEL = 30f;
    private static final long RETURN_MS = 1200;
    private enum Stage { IDLE, SOURCE, SWITCHING, DESTINATION, RETURN }
    private Stage stage = Stage.IDLE;
    private LiveB8Power power;
    private LiveB8Task task;
    private long session, started, renewAt, prepareAt, checkAt, returnAt, windowCheck;
    private float first, furthest;
    private boolean closing, blocked, warmFrame, wantsFrame, overridesCleared;
    private boolean waitForBase, nativeReleased, endInner, endpointOff;
    private boolean settled;
    private String source = "", destination = "", endpointPanel = "";
    private int width, height, requestedAngle = -1, drawnAngle = -1;
    private String lastOpen = "", lastClose = "", status = "V3 ready";

    public String status() { return status; }
    public boolean active() { return stage != Stage.IDLE; }

    private void setStatus(String phase) {
        status = phase + (lastClose.isEmpty() ? "" : "\n" + lastClose)
                + (lastOpen.isEmpty() ? "" : "\n" + lastOpen);
    }

    public Bundle frames() {
        Bundle out = new Bundle();
        if (task == null || stage == Stage.RETURN || settled) return out;
        out.putLong("session", session);
        out.putInt("task", task.taskId());
        out.putBoolean("closing", closing);
        out.putString("source", source);
        out.putBoolean("prepareSource", warmFrame);
        out.putBoolean("showSource", wantsFrame);
        // The real task stays on D0. Only its outgoing frame follows its original panel to D1.
        out.putInt("display", 0);
        out.putString("physical", destination);
        out.putBoolean("active", stage == Stage.SWITCHING && windowCheck != 0);
        out.putBoolean("checkLanding", stage == Stage.SWITCHING && windowCheck != 0);
        out.putLong("verifyWindowAt", windowCheck);
        out.putInt("width", width);
        out.putInt("height", height);
        return out;
    }

    public void update(float angle, float open, boolean fresh, boolean allowed, boolean paused,
                       boolean primaryInner, long committedSession, long landingSession) {
        long token = Binder.clearCallingIdentity();
        long now = SystemClock.elapsedRealtime();
        try {
            tick(angle, open, fresh && Float.isFinite(angle), allowed, paused, primaryInner,
                    committedSession, landingSession, now);
        } catch (Exception failure) {
            Throwable cause = failure;
            while (cause.getCause() != null) cause = cause.getCause();
            setStatus("V3 returning to native control · " + cause.getClass().getSimpleName());
            if (stage != Stage.RETURN) startReturn(false, false, now);
            else if (nativeReleased && overridesCleared && now - returnAt >= RETURN_MS) completeReturn(false, now);
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private void tick(float angle, float open, boolean fresh, boolean allowed, boolean paused,
                      boolean primaryInner, long committedSession, long landingSession, long now) throws Exception {
        boolean endpoint = fresh && (angle <= 1f || angle >= open);
        if (endpoint) blocked = false;
        if (stage == Stage.RETURN) {
            boolean leavingEndpoint = !endpointPanel.isEmpty() && fresh && (!endpoint || (angle >= open) != endInner);
            if (leavingEndpoint) waitForBase = false;
            finishReturn(allowed, now, leavingEndpoint);
            return;
        }
        if (stage == Stage.IDLE) {
            if (allowed && fresh && !paused && !endpoint && !blocked) begin(angle, primaryInner, now);
            return;
        }
        // A verified native task already occupies D0. Releasing the concurrent
        // posture here would ask Android to remap the stationary hinge again.
        if (paused && stage == Stage.DESTINATION && !endpoint && allowed && fresh && !power.canceled) {
            if (!settled) {
                settled = true;
                setStatus("V3 settled on " + targetName() + " · keeping current primary");
            }
            return;
        }
        if (settled) {
            settled = false;
            started = now;
        }
        if (endpoint || !allowed || !fresh || paused || power.canceled || now - started >= 30000) {
            startReturn(endpoint, angle >= open, now);
            if (paused && fresh && allowed) blocked = false;
            finishReturn(allowed, now);
            return;
        }

        float travel = closing ? first - angle : angle - first;
        furthest = Math.max(furthest, travel);
        if (furthest - travel >= TRAVEL) {
            if (stage == Stage.DESTINATION) {
                // D0 already belongs to the new source. A reversal needs this panel's own new frame.
                task.verifyHandoffSource(destination);
                String previous = source;
                source = destination;
                destination = previous;
                float peak = closing ? first - furthest : first + furthest;
                setLeg(!closing, peak, now);
                overridesCleared = false;
                power.on();
                renewAt = now + 2000;
                setStatus("V3 reversing · preparing the departing panel");
                travel = closing ? first - angle : angle - first;
                furthest = travel;
            } else if (stage == Stage.SWITCHING) {
                // Android can still be exchanging panels. Do not issue a competing request.
                startReturn(false, false, now);
                finishReturn(allowed, now);
                return;
            } else {
                setLeg(closing, angle, now);
                travel = 0;
            }
        }
        if (stage == Stage.SWITCHING) {
            observeDestination(angle, landingSession, now);
            return;
        }
        if (stage != Stage.SOURCE) return;
        if (!overridesCleared && now >= renewAt) {
            power.on();
            renewAt = now + 2000;
        }
        if (task == null) return;
        if (travel >= TRAVEL / 2) warmFrame = true;
        if (travel < TRAVEL) return;
        if (!wantsFrame) {
            wantsFrame = true;
            prepareAt = now;
        }
        if (now - prepareAt >= RETURN_MS) {
            setStatus("V3 native routing · outgoing frame or second panel unavailable");
            startReturn(false, false, now);
            finishReturn(allowed, now);
            return;
        }
        if (committedSession != session || now < checkAt) return;
        checkAt = now + 40;
        if (!power.ready()) return;
        Object d = power.info(1);
        if (!destination.equals(LiveB8Power.physical(d))) return;
        width = LiveB8Power.number(d, "logicalWidth");
        height = LiveB8Power.number(d, "logicalHeight");
        if (width <= 1 || height <= 1 || ((float)Math.min(width,height)/Math.max(width,height) > .7f) == closing) return;
        task.verifyHandoffSource(source);
        // The concurrent posture already enables both panels. Let Samsung's mapper finish its
        // OFF handshake without competing forced-ON writes, including at the final single-panel return.
        if (!power.clearOnOverrides()) return;
        overridesCleared = true;
        if (!power.holdsRequestedState() || !LiveB8Power.interactiveUnlocked()
                || !source.equals(LiveB8Power.physical(power.info(0)))
                || !destination.equals(LiveB8Power.physical(power.info(1)))) {
            startReturn(false, false, now);
            finishReturn(false, now);
            return;
        }
        power.request(closing ? 2 : 1); // Replace our source-primary request directly.
        requestedAngle = Math.round(angle);
        stage = Stage.SWITCHING;
        setStatus("V3 requested " + targetName() + " primary at " + requestedAngle + "°");
    }

    private void observeDestination(float angle, long landingSession, long now) throws Exception {
        if (now < checkAt) return;
        checkAt = now + 80;
        Object primary = power.info(0);
        if (primary == null || !destination.equals(LiveB8Power.physical(primary)) || !on(primary)) {
            windowCheck = 0;
            return;
        }
        int w = LiveB8Power.number(primary, "logicalWidth"), h = LiveB8Power.number(primary, "logicalHeight");
        if (Math.min(w,h) != Math.min(width,height) || Math.max(w,h) != Math.max(width,height)) {
            windowCheck = 0;
            return;
        }
        // Independent checks for physical identity, current app bounds and its drawn native window.
        // Revalidate any acknowledgement against this same task, mapping and geometry.
        if (windowCheck == 0 || w != width || h != height) {
            windowCheck = 0;
            try { task.verifyNativePrimary(destination); }
            catch (IllegalStateException pendingLayout) { return; }
            width = w;
            height = h;
            windowCheck = now;
            return;
        }
        if (landingSession == windowCheck) {
            try { task.verifyNativePrimary(destination); }
            catch (IllegalStateException pendingLayout) { windowCheck = 0; return; }
            drawnAngle = Math.round(angle);
            stage = Stage.DESTINATION;
            setStatus("V3 " + targetName() + " primary · app drawn at " + drawnAngle + "° · " + w + "×" + h);
        }
    }

    private static boolean on(Object display) throws Exception {
        return LiveB8Power.number(display, "state") == 2 && LiveB8Power.number(display, "committedState") == 2;
    }

    private String targetName() { return closing ? "cover" : "inner"; }

    private void setLeg(boolean innerSource, float angle, long now) {
        stage = Stage.SOURCE;
        closing = innerSource;
        first = angle;
        furthest = 0;
        session = now;
        checkAt = 0;
        width = height = 0;
        requestedAngle = drawnAngle = -1;
        windowCheck = 0;
        warmFrame = wantsFrame = false;
    }

    private void begin(float angle, boolean inner, long now) throws Exception {
        blocked = true;
        started = now;
        power = new LiveB8Power();
        setLeg(inner, angle, now);
        if (!power.nativeOrHeldState(-1)) throw new IllegalStateException("Another display request is active");
        source = LiveB8Power.physical(power.info(0));
        destination = LiveB8Power.physical(power.info(1));
        if (!source.startsWith("local:") || !destination.startsWith("local:") || source.equals(destination)
                || inner != (power.primary() == 1)) throw new IllegalStateException("Built-in display mapping unavailable");
        power.on();
        renewAt = now + 2000;
        try {
            LiveB8Task selected = new LiveB8Task(null, LiveB8Task.focusedPackage());
            selected.selectNativePrimary();
            if (selected.observesNativePlacement()) task = selected;
        } catch (Exception ineligible) { /* Native policy owns Home, multi-window and a changing foreground. */ }
        if (task != null) {
            power.request(inner ? 1 : 2);
            setStatus("V3 both panels requested · app on starting primary");
        } else {
            setStatus("V3 native routing · no eligible fullscreen app");
        }
    }

    private void startReturn(boolean endpoint, boolean inner, long now) {
        endInner = inner;
        endpointPanel = endpoint ? (inner == closing ? source : destination) : "";
        waitForBase = endpoint && destination.equals(endpointPanel) && requestedAngle >= 0;
        stage = Stage.RETURN;
        returnAt = now;
        checkAt = 0;
        endpointOff = false;
    }

    private void finishReturn(boolean allowed, long now) throws Exception {
        finishReturn(allowed, now, false);
    }

    private void finishReturn(boolean allowed, long now, boolean leavingEndpoint) throws Exception {
        if (power == null) { reset(); return; }
        if (allowed && !leavingEndpoint && now < checkAt) return;
        checkAt = now + 64;
        boolean expired = now - returnAt >= RETURN_MS;
        // No ON token is renewed after returnAt. An inaccessible display cannot keep this route active past its lease.
        if (!overridesCleared) overridesCleared = power.clearOnOverrides() || now - returnAt >= LiveB8Power.ON_LEASE_MS;
        if (!overridesCleared && allowed && !expired && !leavingEndpoint) return;
        // Avoid bouncing back to the departing display if the hinge reaches zero before CLOSED.
        if (!nativeReleased && allowed && !expired && waitForBase && !power.canceled
                && power.state(true) != (endInner ? 3 : 0)) return;
        if (!nativeReleased) {
            power.nativeRelease();
            nativeReleased = true;
        }
        if (!overridesCleared) { checkAt = now + 250; return; }
        boolean confirmed = false;
        if (!endpointPanel.isEmpty() && allowed) {
            Object primary = power.info(0);
            if (primary != null && endpointPanel.equals(LiveB8Power.physical(primary))) {
                if (LiveB8Power.number(primary, "state") == 1) endpointOff = true;
                confirmed = on(primary) && power.atNativeEndpoint(endInner);
            }
            if (!confirmed && !expired && !leavingEndpoint) return;
        }
        completeReturn(confirmed, now);
    }

    private void completeReturn(boolean confirmed, long now) {
        if (!endpointPanel.isEmpty()) {
            String row = (endInner ? "Last open" : "Last close") + " · "
                    + (requestedAngle < 0 ? "native routing" : targetName() + " requested " + requestedAngle + "°")
                    + (drawnAngle < 0 ? " · app draw during motion unconfirmed" :
                        " · app drawn " + drawnAngle + "° (" + width + "×" + height + ")")
                    + (endpointOff ? " · final primary OFF sampled" : "")
                    + (confirmed ? " · native ON +" + (now-returnAt) + " ms" : " · native ON unconfirmed");
            if (endInner) lastOpen = row; else lastClose = row;
            setStatus("V3 native return");
        } else if (!status.startsWith("V3 native routing") && !status.startsWith("V3 returning")) {
            setStatus("V3 returned to native display control");
        }
        reset();
    }

    private void reset() {
        stage = Stage.IDLE;
        settled = false;
        power = null;
        task = null;
        source = destination = endpointPanel = "";
        session = 0;
        windowCheck = 0;
        warmFrame = wantsFrame = overridesCleared = nativeReleased = waitForBase = false;
    }

    public void stop() {
        long token = Binder.clearCallingIdentity();
        try {
            if (power != null) {
                power.clearOnOverrides();
                power.close();
            }
            reset();
            blocked = false;
        } finally { Binder.restoreCallingIdentity(token); }
    }
}
