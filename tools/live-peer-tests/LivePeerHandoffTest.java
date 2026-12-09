package org.duofold.live.experimental.b8;

import android.app.ActivityTaskManager;
import android.app.IActivityTaskManager;
import android.hardware.devicestate.DeviceStateManager;
import android.hardware.devicestate.DeviceStateRequest;
import android.hardware.display.IDisplayManager;
import android.os.Bundle;
import android.os.IPowerManager;
import android.os.SystemClock;
import android.view.IWindowManager;

public class LivePeerHandoffTest {
    private static final float OPEN = 175f;
    private static final String INNER = "local:101", COVER = "local:202";
    private final boolean closing;
    private final LivePeerHandoff route = new LivePeerHandoff();
    private final IActivityTaskManager tasks;
    private final IActivityTaskManager.Info app;
    private long commit, drawn;
    private static int checks;

    LivePeerHandoffTest(boolean closing, int appType) {
        this.closing = closing;
        IWindowManager.locked = false;
        IPowerManager.interactive = true;
        IDisplayManager.swap = !closing;
        IDisplayManager.duplicate = IDisplayManager.staleRoles = false;
        IDisplayManager.rejectSecondOn = IDisplayManager.rejectClear = false;
        IDisplayManager.primaryWidthDelta = 0;
        IDisplayManager.primaryState = IDisplayManager.primaryCommitted = 2;
        IDisplayManager.secondaryState = IDisplayManager.secondaryCommitted = 1;
        IDisplayManager.calls.clear();
        DeviceStateManager.current = DeviceStateManager.base = closing ? 3 : 1;
        DeviceStateManager.request = null;
        DeviceStateManager.afterRequest = null;
        DeviceStateManager.rejectNextRequest = DeviceStateManager.rejectNextCancel = false;
        DeviceStateManager.cancels = 0;
        tasks = ActivityTaskManager.manager = new IActivityTaskManager();
        app = tasks.focused = new IActivityTaskManager.Info(17, 0, "example.app", appType);
        setAppLayout();
        tasks.roots.add(app);
    }

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    private void setAppLayout() {
        IDisplayManager.Info d = new IDisplayManager().getDisplayInfo(0);
        app.layout(d.logicalWidth, d.logicalHeight);
    }

    private void tick(float angle, boolean fresh, boolean allowed, boolean paused) {
        route.update(angle, OPEN, fresh, allowed, paused, !IDisplayManager.swap, commit, drawn);
    }

    private void at(float angle) { SystemClock.now += 100; tick(angle, true, true, false); }
    private void travel(float distance) { at(closing ? 171f - distance : 4f + distance); }
    private int sourceState() { return closing ? 4 : 5; }
    private int destinationState() { return closing ? 5 : 4; }
    private void lit() { IDisplayManager.secondaryState = IDisplayManager.secondaryCommitted = 2; }
    private void nativeAppOnly() {
        check(tasks.moves == 0 && tasks.focuses == 0 && app.displayId == 0,
                "no root transfer, focus write or return transaction");
    }

    private void start() {
        at(closing ? 179 : 0);
        check(!route.active() && IDisplayManager.calls.isEmpty(), "resting endpoint does no work");
        travel(0);
        check(route.active(), "first motion starts preparation");
        check(IDisplayManager.calls.size() == 2 && IDisplayManager.calls.get(0).state == 2
                && IDisplayManager.calls.get(1).state == 2 && IDisplayManager.calls.get(1).timeout == 10000,
                "both finite power holds at movement start");
        nativeAppOnly();
    }

    private void switchRequest() {
        start();
        check(DeviceStateManager.current == sourceState(), "starts in source-primary concurrency");
        long current = route.frames().getLong("session");
        travel(29);
        check(route.frames().getBoolean("prepareSource") && !route.frames().getBoolean("showSource"),
                "outgoing frame warms without an early freeze");
        lit(); commit = current - 1; travel(31);
        check(DeviceStateManager.current == sourceState(), "older commit cannot switch panel");
        IDisplayManager.secondaryCommitted = 1; commit = current; travel(33);
        check(DeviceStateManager.current == sourceState(), "both panels must be committed ON before exchange");
        DeviceStateRequest old = DeviceStateManager.request;
        DeviceStateRequest.Callback oldCallback = DeviceStateManager.callback;
        boolean[] replaced = {false};
        DeviceStateManager.afterRequest = () -> {
            check(IDisplayManager.calls.size() == 4 && IDisplayManager.calls.get(2).id == 0
                    && IDisplayManager.calls.get(3).id == 1 && IDisplayManager.calls.get(2).state == 0
                    && IDisplayManager.calls.get(3).state == 0, "clear both forced ON tokens before replacement");
            check(DeviceStateManager.cancels == 0, "no native posture inserted between the two requests");
            oldCallback.onRequestCanceled(old);
            replaced[0] = true;
        };
        lit(); travel(35);
        check(replaced[0] && DeviceStateManager.current == destinationState(), "direct destination-primary exchange");
        check(route.frames().getInt("display") == 0 && route.frames().getBoolean("showSource")
                && !route.frames().getBoolean("routed") && !route.frames().getBoolean("active"),
                "destination cannot use D1 stream or an early native acknowledgement");
        nativeAppOnly();
    }

    private void landed() {
        switchRequest();
        travel(40);
        check(!route.frames().getBoolean("checkLanding"), "request callback is not a physical remap");
        IDisplayManager.swap = closing; IDisplayManager.primaryCommitted = 1;
        travel(45);
        check(!route.frames().getBoolean("checkLanding"), "OFF destination cannot qualify");
        IDisplayManager.primaryCommitted = 2; IDisplayManager.primaryWidthDelta = 32; setAppLayout(); travel(50);
        check(!route.frames().getBoolean("checkLanding"), "wrong panel dimensions rejected even when app agrees");
        IDisplayManager.primaryWidthDelta = 0; travel(55);
        check(!route.frames().getBoolean("checkLanding"), "correct display with stale app layout rejected");
        setAppLayout(); travel(60);
        long firstCheck = route.frames().getLong("verifyWindowAt");
        check(firstCheck > 0 && route.frames().getBoolean("checkLanding"), "exact task window requested on physical D0");
        IDisplayManager.primaryState = 1; drawn = firstCheck; travel(62);
        check(route.frames().getLong("verifyWindowAt") == 0, "mapping or power loss invalidates the outstanding check");
        IDisplayManager.primaryState = 2; travel(65); travel(68);
        check(route.frames().getLong("verifyWindowAt") > firstCheck && !route.status().contains("app drawn"),
                "late pre-loss window result cannot acknowledge the new mapping");
        drawn = route.frames().getLong("verifyWindowAt"); travel(71);
        check(route.status().contains("primary · app drawn") && !route.frames().getBoolean("checkLanding"),
                "native app drawn during motion, verifier stops");
        check(IDisplayManager.calls.size() == 4, "no force-ON writes throughout remap");
        nativeAppOnly();
    }

    private void complete() {
        landed();
        int cancels = DeviceStateManager.cancels;
        if (closing) {
            // The trace reaches 0 before the device-state API necessarily reaches CLOSED.
            at(0);
            check(DeviceStateManager.cancels == cancels && route.active(), "no bounce to open while waiting for CLOSED");
        }
        DeviceStateManager.base = closing ? 0 : 3;
        at(closing ? 0 : 179);
        check(!route.active() && DeviceStateManager.cancels == cancels + 1
                && DeviceStateManager.current == DeviceStateManager.base, "release same-primary concurrency at endpoint");
        check(route.status().contains(closing ? "Last close · cover requested" : "Last open · inner requested")
                && route.status().contains("app drawn") && route.status().contains("native ON +"),
                "passive report uses verified in-motion and final observations");
        check(IDisplayManager.calls.size() == 4, "endpoint does not re-power either logical ID");
        nativeAppOnly();
    }

    private static void reversal() {
        LivePeerHandoffTest f = new LivePeerHandoffTest(false,1);
        f.landed(); f.at(119); f.at(92);
        long old = f.commit;
        check(f.route.frames().getLong("session") == old, "short reversal does not switch panels");
        f.at(86);
        Bundle next = f.route.frames();
        check(next.getString("source").equals(INNER) && next.getLong("session") > old
                && DeviceStateManager.current == 4, "reversal captures the now-native inner screen");
        f.at(80);
        check(DeviceStateManager.current == 4, "old leg cannot release a reversal");
        f.commit = next.getLong("session"); f.at(75);
        check(DeviceStateManager.current == 5 && IDisplayManager.calls.size() == 8
                && IDisplayManager.calls.get(6).state == 0 && IDisplayManager.calls.get(7).state == 0,
                "reversal releases its own power pair and uses one new exchange");
        IDisplayManager.swap = true; f.setAppLayout(); f.at(60);
        f.drawn = f.route.frames().getLong("verifyWindowAt"); f.at(47);
        DeviceStateManager.base = 0; f.at(0);
        check(f.route.status().contains("Last close · cover requested") && f.route.status().contains("native ON +"),
                "close after reversal reports the physical cover");
        f.nativeAppOnly();

        f = new LivePeerHandoffTest(false,1); f.switchRequest(); f.at(80); f.at(43);
        check(!f.route.active() && DeviceStateManager.cancels == 1, "in-flight reversal yields unresolved switch to Android");
        f.nativeAppOnly();
    }

    private static void fallback() {
        LivePeerHandoffTest f = new LivePeerHandoffTest(true,2); f.start(); f.lit(); f.travel(40);
        check(DeviceStateManager.request == null, "Home stays on native routing");
        SystemClock.now += 2100; f.travel(55);
        check(IDisplayManager.calls.size() == 4 && IDisplayManager.calls.get(0).token == IDisplayManager.calls.get(2).token,
                "native-only two-panel hold renews its original tokens");
        f.route.stop(); f.nativeAppOnly();

        f = new LivePeerHandoffTest(false,1); f.start(); f.lit(); f.travel(42);
        SystemClock.now += 1250; f.travel(44);
        check(!f.route.active() && DeviceStateManager.cancels == 1 && !f.route.frames().getBoolean("prepareSource"),
                "unavailable or protected source frame yields to ordinary policy");
        f.nativeAppOnly();

        f = new LivePeerHandoffTest(true,1); f.start(); IDisplayManager.rejectClear = true;
        DeviceStateManager.base = 0; f.at(0); SystemClock.now += 1300; f.at(0);
        check(DeviceStateManager.current == 0 && f.route.active(), "release posture despite transient token cleanup failure");
        SystemClock.now += LiveB8Power.ON_LEASE_MS; f.at(0);
        check(!f.route.active() && f.route.status().contains("native ON unconfirmed"), "expired finite tokens cannot block a later fold");

        f = new LivePeerHandoffTest(true,1); f.start(); f.lit();
        f.tasks.focused = new IActivityTaskManager.Info(23,0,"other.app",1); f.tasks.roots.add(f.tasks.focused);
        f.commit = f.route.frames().getLong("session"); f.travel(40); f.travel(45);
        check(!f.route.active() && f.tasks.focused.taskId == 23 && DeviceStateManager.current == 3,
                "foreground change cannot switch for the selected app or steal focus");
        f.nativeAppOnly();

        for (int interrupt = 0; interrupt < 3; interrupt++) {
            f = new LivePeerHandoffTest(false,1); f.switchRequest(); SystemClock.now += 120;
            IWindowManager.locked = interrupt == 0;
            f.tick(60,interrupt != 1,interrupt != 0,interrupt == 2);
            check(!f.route.active() && DeviceStateManager.current == DeviceStateManager.base,
                    "lock, stale input and pause release concurrency");
            f.nativeAppOnly();
        }
        f = new LivePeerHandoffTest(true,1); IDisplayManager.rejectSecondOn = true;
        f.travel(0); f.travel(1);
        check(!f.route.active() && IDisplayManager.calls.size() == 4, "partial power acquisition released");
        f = new LivePeerHandoffTest(true,1); f.start(); f.lit(); f.commit = f.route.frames().getLong("session");
        IDisplayManager.rejectClear = true; f.travel(37);
        check(DeviceStateManager.current == 4, "failed clear cannot start destination exchange");
        IDisplayManager.rejectClear = false; DeviceStateManager.rejectNextRequest = true;
        f.travel(43); f.travel(45);
        check(!f.route.active() && DeviceStateManager.current == 3, "replacement failure releases the old posture");
        f.nativeAppOnly();

        f = new LivePeerHandoffTest(true,1); f.landed();
        DeviceStateManager.base = 0; IDisplayManager.primaryState = 1; f.at(0); SystemClock.now += 2700; f.at(0);
        check(!f.route.active() && f.route.status().contains("OFF sampled") && f.route.status().contains("native ON unconfirmed"),
                "multi-second endpoint OFF is reported without an indefinite hold or a false pass");
        f.nativeAppOnly();
        f = new LivePeerHandoffTest(false,1); f.switchRequest(); f.route.stop();
        check(!f.route.active() && DeviceStateManager.current == DeviceStateManager.base,
                "mode change and service shutdown leave native control");
        f.nativeAppOnly();
    }

    private static void recentDirections() {
        LivePeerHandoffTest f = new LivePeerHandoffTest(false,1);
        f.complete();
        f.at(165); f.lit(); f.commit = f.route.frames().getLong("session"); f.at(130);
        check(f.route.status().startsWith("V3 requested cover") && f.route.status().contains("Last open · inner requested"),
                "previous result remains available throughout the next movement");
        IDisplayManager.swap = true; f.setAppLayout(); f.at(90);
        f.drawn = f.route.frames().getLong("verifyWindowAt"); f.at(70);
        DeviceStateManager.base = 0; f.at(0);
        check(f.route.status().contains("Last close · cover requested") && f.route.status().contains("Last open · inner requested"),
                "the ordinary status report retains both directions");
        f.nativeAppOnly();
    }

    // Recorded alpha.52 accepted hinge angles in order. Display, layout and drawn callbacks are simulated independently.
    private static void recordedAngles(boolean closing, int... angles) {
        LivePeerHandoffTest f = new LivePeerHandoffTest(closing,1);
        f.start(); f.lit();
        f.commit = f.route.frames().getLong("session");
        int sinceRequest = 0;
        for (int angle : angles) {
            if (DeviceStateManager.current == f.destinationState()) {
                sinceRequest++;
                if (sinceRequest == 1) IDisplayManager.primaryCommitted = 1;
                if (sinceRequest == 2) { IDisplayManager.swap = closing; IDisplayManager.primaryCommitted = 2; f.setAppLayout(); }
            }
            if (f.route.frames().getBoolean("checkLanding")) f.drawn = f.route.frames().getLong("verifyWindowAt");
            f.at(angle);
        }
        // A window callback can arrive between the recorded hinge samples at the same pose.
        if (f.route.frames().getBoolean("checkLanding")) {
            f.drawn = f.route.frames().getLong("verifyWindowAt");
            f.at(angles[angles.length - 1]);
        }
        DeviceStateManager.base = closing ? 0 : 3;
        f.at(closing ? 0 : 179);
        check(!f.route.active() && f.route.status().contains("app drawn") && !f.route.status().contains("unconfirmed"),
                "recorded trajectory reaches the normal endpoint with a valid app on its native panel");
        f.nativeAppOnly();
    }

    public static void main(String[] args) {
        new LivePeerHandoffTest(false,1).complete();
        new LivePeerHandoffTest(true,1).complete();
        reversal();
        for (boolean closing : new boolean[]{true,false}) {
            LivePeerHandoffTest f = new LivePeerHandoffTest(closing,1);
            f.landed();
            float angle = closing ? 100 : 75;
            int heldState = DeviceStateManager.current;
            f.tick(angle,true,true,true);
            SystemClock.now += 31000;
            f.tick(angle,true,true,true);
            check(f.route.active() && DeviceStateManager.current == heldState && DeviceStateManager.cancels == 0,
                    "stationary destination retains its existing request beyond moving timeout");
            check(f.route.frames().getLong("session") == 0 && f.route.status().contains("settled on"),
                    "settle drops outgoing frame work");
            f.at(angle + (closing ? 6 : -6));
            check(DeviceStateManager.current == heldState, "small movement keeps the landed primary");
            f.at(angle + (closing ? 35 : -35));
            check(f.route.frames().getLong("session") != f.commit, "deliberate reversal prepares a fresh leg");
            f.route.stop();
        }
        fallback();
        recentDirections();
        recordedAngles(true,153,134,102,73,62,49,25,10,4);
        recordedAngles(false,22,31,58,96,138,163);
        recordedAngles(true,169,143,113,68,26,9);
        recordedAngles(false,16,35,65,107,148);
        recordedAngles(true,167,124,95,57,14,4);
        recordedAngles(false,11,31,57,85,135);
        recordedAngles(true,164,142,124,60,34,18);
        System.out.println("Live V3 native primary: " + checks + " checks passed");
    }
}
