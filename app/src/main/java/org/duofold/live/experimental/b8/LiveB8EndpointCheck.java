package org.duofold.live.experimental.b8;

import android.os.SystemClock;
import java.util.function.BooleanSupplier;

/** A bounded check after owned animation layers have been removed. */
final class LiveB8EndpointCheck {
    private final LiveB8Power power;
    private final LiveB8Task task;
    final int base;
    private final String physical;
    private final int rotation;
    private final long deadline;
    private final boolean confirmRotation;
    private boolean confirmedOnce;
    private long next, observedAt;
    private String previous = "";
    private boolean repaired, correctionStarted;
    boolean finished;

    LiveB8EndpointCheck(LiveB8Power power, LiveB8Task task, int base, String physical, long now, int rotation) {
        this(power, task, base, physical, now, rotation, false);
    }

    LiveB8EndpointCheck(LiveB8Power power, LiveB8Task task, int base, String physical, long now, int rotation, boolean liveBoth) {
        confirmRotation = liveBoth && rotation >= 0;
        this.rotation = rotation;
        this.power = power;
        this.task = task;
        this.base = base;
        this.physical = physical;
        // Observe a delayed native remap without keeping a display override.
        // Always restore the user's rotation setting if Android never settles.
        deadline = now + (confirmRotation ? 3000 : 500);
    }

    private boolean nativeEndpoint(BooleanSupplier eligible) {
        try {
            return SystemClock.elapsedRealtime() < deadline && eligible.getAsBoolean()
                    && power.state(true) == base && power.state(false) == base
                    && eligible.getAsBoolean();
        } catch (Exception unavailable) {
            return false;
        }
    }

    String tick(BooleanSupplier eligible) throws Exception {
        long now = SystemClock.elapsedRealtime();
        if (!eligible.getAsBoolean()) {
            finished = true;
            return "SKIPPED new motion, lock or stale input";
        }
        if (now >= deadline) {
            finished = true;
            return "UNRESOLVED " + previous;
        }
        if (now < next) return "";
        next = now + 50;
        boolean repeat = confirmedOnce;
        confirmedOnce = false;
        try {
            return observe(eligible, now, repeat);
        } catch (Exception unavailable) {
            if (!confirmRotation || correctionStarted || !eligible.getAsBoolean()) throw unavailable;
            previous = "native display unavailable";
            return "";
        }
    }

    private String observe(BooleanSupplier eligible, long now, boolean repeat) throws Exception {
        if (power.state(true) != base) {
            previous = "native posture settling";
            return "";
        }
        int current = power.state(false);
        Object display = power.info(0);
        if (display == null) {
            previous = "primary unavailable";
            return "";
        }
        String actual = LiveB8Power.physical(display);
        if (LiveB8Power.number(display, "state") != 2
                || LiveB8Power.number(display, "committedState") != 2) {
            previous = "primary power settling";
            return "";
        }
        if (rotation >= 0 && LiveB8Power.number(display, "rotation") != rotation) {
            previous = "native orientation settling";
            return "";
        }
        String issue = current != base ? "STATE " + current
                : !physical.equals(actual) ? "PANEL " + actual : task.endpointLayout(physical);
        if (!eligible.getAsBoolean() || power.state(true) != base) {
            finished = true;
            return "SKIPPED posture changed during check";
        }
        if (issue.isEmpty()) {
            if (confirmRotation && !repeat) {
                confirmedOnce = true;
                previous = "confirming stable orientation and layout";
                return "";
            }
            finished = true;
            return repaired ? "REPAIR_VERIFIED state and layout; pixels unmeasured"
                    : "OK native state, panel and layout; pixels unmeasured";
        }
        if (!issue.equals(previous)) {
            previous = issue;
            observedAt = now;
            return "";
        }
        if (repaired || now - observedAt < 50) return "";
        if (SystemClock.elapsedRealtime() >= deadline) {
            finished = true;
            return "UNRESOLVED check budget elapsed";
        }
        // A different state owner or unresolved physical remap is not authority to
        // force a new display mode. Only release our client's known last request.
        if (confirmRotation && current == base && !physical.equals(actual)) return "";
        if (current != base) {
            correctionStarted = true;
            if (!power.releaseEndpointOverride(base, current, eligible)) {
                finished = true;
                return "UNRESOLVED foreign or changed state";
            }
        } else if (!physical.equals(actual)) {
            finished = true;
            return "UNRESOLVED physical panel mismatch after native release";
        } else if (task.observesNativePlacement()) {
            // Give Android the remaining observation budget. Do not report a
            // successful correction or "layout changed" when none was attempted.
            return "";
        } else {
            correctionStarted = true;
            if (!task.repairEndpointLayout(physical, issue, () -> nativeEndpoint(eligible))) {
                finished = true;
                return "SKIPPED layout changed before correction";
            }
        }
        repaired = true;
        return "REPAIR_SUBMITTED " + issue + "; readback pending";
    }
}
