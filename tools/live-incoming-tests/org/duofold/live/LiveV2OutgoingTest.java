package org.duofold.live;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;

/** Drive the compiled image owner through a real-panel remap and its parked return. */
public class LiveV2OutgoingTest {
    private static final LiveV2Outgoing outgoing = LiveV2Outgoing.INSTANCE;
    private static int checks;

    private static void check(boolean ok, String message) {
        checks++;
        if (!ok) throw new AssertionError(message);
    }

    private static Display panel(String id, int width, int height) {
        Display d = new Display();
        d.id = 1;
        d.physical = id;
        d.width = width;
        d.height = height;
        return d;
    }

    private static Bundle response(long session, long captureAt, Display source) {
        Bundle row = new Bundle();
        row.putInt("w", source.width);
        row.putInt("h", source.height);
        row.putInt("r", source.rotation);
        row.putInt("state", 2);
        row.putInt("committed", 2);
        row.putString("id", source.physical);
        Bundle mapping = new Bundle();
        mapping.putBundle("d0", row);
        Bundle result = new Bundle();
        result.putBundle("panelIdentity", mapping);
        result.putString("outgoingPhysical", source.physical);
        result.putLong("outgoingSession", session);
        result.putLong("outgoingUntil", SystemClock.now + 350);
        result.putLong("liveV2Session", session);
        result.putLong("outgoingCaptureAt", captureAt);
        result.putBoolean("clientInteractive", true);
        result.putBoolean("clientAnimation", true);
        return result;
    }

    private static GlassFrame image(Display d) {
        return new GlassFrame(d.physical, d.width, d.height, d.rotation, SystemClock.now);
    }

    // Replay the alpha.21 close and open. Hardware timings are supplied inputs.
    // The standby window and the first allowed painted buffer have different gates.
    private static void replayStartup(Context host, long start, Display origin, Display destination,
                                      int delivery, int off, int on) {
        outgoing.clear();
        SystemClock.now = start;
        Bundle stroke = response(start, start, origin);
        outgoing.update(host, stroke);
        check(outgoing.windowSession(1) == start && outgoing.windowSession(0) == 0,
                "only the secondary window can attach before capture completes");
        check(outgoing.forDisplay(destination) == null, "empty window before source capture");
        SystemClock.now = start + delivery;
        GlassFrame saved = image(origin);
        GlassFrames.deliver(saved);
        check(outgoing.forDisplay(destination) == null, "existing D1 still belongs to the destination");
        SystemClock.now = start + off;
        origin.state = 1;
        check(outgoing.windowSession(1) == start && outgoing.forDisplay(origin) == null,
                "both OFF does not tear down the host or allow a bitmap");
        SystemClock.now = start + on;
        origin.state = 2;
        origin.committed = 1;
        check(outgoing.forDisplay(origin) == null, "wait for committed ON");
        origin.committed = 2;
        int nativeWidth = origin.width;
        origin.width = destination.width;
        check(outgoing.forDisplay(origin) == null, "old geometry during remap cannot show the source");
        origin.width = nativeWidth;
        check(outgoing.windowSession(1) == start && outgoing.forDisplay(origin) == saved,
                "same standby host can paint the correct outgoing screen as soon as mapping is usable");
        origin.id = 0;
        check(outgoing.forDisplay(origin) == null, "outgoing image cannot cover the native primary");
        origin.id = 1;
        outgoing.clear();
        check(outgoing.windowSession(1) == 0 && outgoing.forDisplay(origin) == null,
                "ending the fold releases the standby window and its content");
    }

    public static void main(String[] args) {
        Context host = new Context();
        Display inner = panel("local:101", 2448, 1848);
        Display cover = panel("local:202", 1248, 1972);
        long session = SystemClock.now;
        Bundle stroke = response(session, session, inner);
        outgoing.update(host, stroke);
        outgoing.update(host, stroke);
        check(GlassFrames.calls == 1 && GlassFrames.outgoing && GlassFrames.side == 2448,
                "one full-resolution source request per movement");
        GlassFrame nativeInner = image(inner);
        GlassFrames.deliver(nativeInner);
        check(outgoing.getStartupFrame() == nativeInner, "preload only the validated image for this startup");
        check(outgoing.getUnhostedCaptureAt() == session, "a validated source can request its missing secondary window");
        check(outgoing.forDisplay(inner) == nativeInner && outgoing.forDisplay(cover) == null,
                "outgoing inner owns its full native image");
        check(outgoing.getCapturedAt() == session && outgoing.getCompletedCapture() == session,
                "validated native image acknowledges the exact protected startup");
        inner.id = 0;
        check(outgoing.forDisplay(inner) == null, "never overlay the incoming live primary");
        inner.id = 1;
        inner.committed = 1;
        check(outgoing.forDisplay(inner) == null, "secondary must be committed ON");
        inner.committed = 2;
        inner.rotation = 2;
        check(outgoing.forDisplay(inner) == null, "reject mismatched rotation even with identical geometry");
        inner.rotation = 0;

        SystemClock.now += 700;
        Bundle returning = response(session, SystemClock.now, cover);
        outgoing.update(host, returning);
        check(outgoing.getStartupFrame() == null, "retire the startup buffer as soon as a return capture is requested");
        check(outgoing.getUnhostedCaptureAt() == 0, "a held return cannot acquire a startup window");
        check(outgoing.forDisplay(inner) == nativeInner, "retain outgoing inner until the reversal remaps");
        GlassFrame nativeCover = image(cover);
        GlassFrames.deliver(nativeCover);
        check(outgoing.getStartupFrame() == null, "a successful hold capture uses only the existing return path");
        returning.putLong("liveV2Session", 0);
        outgoing.update(host, returning);
        host.displays.display.state = 1;
        check(!outgoing.getMoving() && outgoing.forDisplay(cover) == nativeCover,
                "keep own crisp cover on D1 while D0 transitions through OFF");
        SystemClock.now += 351;
        check(outgoing.forDisplay(cover) == null, "expired helper heartbeat cannot show the photo");
        outgoing.update(host, response(0, 0, cover));
        check(outgoing.forDisplay(cover) == null && outgoing.getCompletedCapture() == 0,
                "verified return discards both references");
        check(!nativeInner.getBitmap().recycled && !nativeCover.getBitmap().recycled,
                "published images stay valid for previously submitted display lists");

        long next = ++SystemClock.now;
        outgoing.update(host, response(next, next, cover));
        host.keyguard.locked = true;
        GlassFrame locked = image(cover);
        GlassFrames.deliver(locked);
        check(locked.getBitmap().recycled && outgoing.forDisplay(cover) == null,
                "lock between acquisition and callback discards the unpublished capture");
        host.keyguard.locked = false;
        next = ++SystemClock.now;
        outgoing.update(host, response(next, next, cover));
        outgoing.clear();
        int callsBeforeReplay = GlassFrames.calls;
        outgoing.update(host, response(next, next, cover));
        check(outgoing.getSession()==0 && GlassFrames.calls==callsBeforeReplay,
                "a delayed reply cannot resurrect a cleared session after lock or stop");
        GlassFrame late = image(cover);
        GlassFrames.deliver(late);
        check(late.getBitmap().recycled && late.getLevels().stream().allMatch(b -> b.recycled),
                "late callbacks discard the entire unpublished image");
        next = ++SystemClock.now;
        outgoing.update(host, response(next, next, cover));
        GlassFrame scaled = image(cover);
        scaled.getBitmap().width = 640;
        GlassFrames.deliver(scaled);
        check(scaled.getBitmap().recycled && outgoing.forDisplay(cover) == null,
                "logical metadata cannot promote a downscaled capture");
        check(outgoing.getCapturedAt() == 0 && outgoing.getCompletedCapture() == next,
                "a failed attempt reports completion without publishing image readiness");
        long obsolete = ++SystemClock.now;
        outgoing.update(host, response(obsolete, obsolete, cover));
        next = ++SystemClock.now;
        outgoing.update(host, response(next, next, inner));
        GlassFrame superseded = image(cover);
        GlassFrames.deliver(superseded);
        check(superseded.getBitmap().recycled && outgoing.getCapturedAt() == 0 && outgoing.getCompletedCapture() == 0,
                "an old in-flight capture cannot fail or authorize a new fold");
        outgoing.update(host, response(next, next, inner));
        GlassFrame replacement = image(inner);
        GlassFrames.deliver(replacement);
        check(outgoing.getCapturedAt() == next && outgoing.forDisplay(inner) == replacement,
                "replacement fold retries its own full-size frame after the prior capture exits");
        replayStartup(host, 33725824L, inner, cover, 54, 107, 189);
        replayStartup(host, 33728925L, cover, inner, 29, 78, 132);
        for (int gap : new int[]{469, 508}) {
            Display from = gap == 469 ? cover : inner;
            long start = ++SystemClock.now;
            Bundle leg = response(start, start, from);
            outgoing.update(host, leg);
            GlassFrame frame = image(from);
            GlassFrames.deliver(frame);
            SystemClock.now += 34;
            long lastInput = SystemClock.now;
            leg.putLong("outgoingUntil", lastInput + 2000);
            outgoing.update(host, leg);
            SystemClock.now += gap;
            check(outgoing.windowSession(1) == start && outgoing.forDisplay(from) == frame,
                    "retain an identified D1 image across the reported " + gap + " ms hinge delivery gap");
            from.committed = 1;
            check(outgoing.forDisplay(from) == null, "a longer ownership window cannot override panel power");
            from.committed = 2;
            SystemClock.now = lastInput + 2000;
            check(outgoing.windowSession(1) == 0 && outgoing.forDisplay(from) == null, "absolute deadline expires without a poll");
            outgoing.update(host, leg);
            check(outgoing.getSession() == 0, "replaying a queued response cannot extend expired ownership");
        }
        long expiringSession = ++SystemClock.now;
        outgoing.update(host, response(expiringSession, expiringSession, inner));
        SystemClock.now += 351;
        GlassFrame expired = image(inner);
        GlassFrames.deliver(expired);
        check(expired.getBitmap().recycled && outgoing.getCapturedAt() == 0, "capture completing after its permission expires is discarded");
        check(outgoing.getStartupFrame() == null, "expired screenshot never reaches the startup layer");
        for (Display source : new Display[]{cover, inner}) {
            long token = ++SystemClock.now;
            Bundle nativeFold = response(token, token, source);
            nativeFold.putInt("liveV2OriginSlot", source == cover ? 0 : 1);
            nativeFold.putBoolean("liveV2EarlyHandoff", true);
            nativeFold.putLong("startupUntil", token + 800);
            outgoing.update(host, nativeFold);
            GlassFrame raw = image(source);
            GlassFrames.acquired.invoke(raw);
            check(outgoing.getStartupFrame() == raw && outgoing.ensurePresentation(host) == null &&
                    outgoing.getPresentation() == null, "raw image can serve the ordinary window without starting the extra presenter");
            GlassFrame full = image(source);
            GlassFrames.deliver(full);
            check(outgoing.getCapturedAt() == token && outgoing.getStartupFrame() == raw &&
                    outgoing.ensurePresentation(host) == null, "early handoff captures an optional image without a GPU startup layer");
            Display other = source == cover ? inner : cover;
            check(outgoing.forDisplay(other) == null && outgoing.forDisplay(source) == full,
                    "the optional image belongs to exactly one mapped physical panel");
            source.state = 1;
            check(outgoing.forDisplay(source) == null, "an OFF source never displays an optional frame");
            source.state = 2;
            outgoing.update(host, response(token - 1, token - 1, other));
            check(outgoing.getEarlyHandoff() && outgoing.forDisplay(source) == full, "obsolete comparison replies cannot change route ownership");
            outgoing.clear();
        }
        System.out.println("LiveV2OutgoingTest: " + checks + " compiled native frame ownership checks passed");
    }
}
