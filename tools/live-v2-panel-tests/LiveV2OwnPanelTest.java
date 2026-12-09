package org.duofold.live;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.Display;

/** The production D1 window's content selector with independently supplied D0 and D1 readbacks. */
public final class LiveV2OwnPanelTest {
    private static final String COVER = "local:4630947123231501204";
    private static final String INNER = "local:4630947004648141459";
    private static final LiveV2Outgoing outgoing = LiveV2Outgoing.INSTANCE;
    private static int checks;

    private static void check(boolean result, String message) {
        checks++;
        if (!result) throw new AssertionError(message);
    }

    private static Display panel(boolean inner, boolean landscape, int logicalId) {
        Display d = new Display();
        d.id = logicalId;
        d.physical = inner ? INNER : COVER;
        d.width = inner ? 2448 : 1248;
        d.height = inner ? 1848 : 1972;
        if (landscape) {
            int w = d.width;
            d.width = d.height;
            d.height = w;
            d.rotation = inner ? 3 : 1;
        }
        return d;
    }

    private static Bundle row(Display d) {
        Bundle r = new Bundle();
        r.putString("id", d.physical);
        r.putInt("state", d.state);
        r.putInt("committed", d.committed);
        r.putInt("w", d.width);
        r.putInt("h", d.height);
        r.putInt("r", d.rotation);
        return r;
    }

    private static Bundle mapping(Display d0, Display d1) {
        Bundle pair = new Bundle();
        pair.putLong("stamp", SystemClock.now);
        pair.putString("nativeCover", COVER);
        pair.putString("nativeInner", INNER);
        pair.putBundle("d0", row(d0));
        pair.putBundle("d1", row(d1));
        PanelIdentity.accept(pair);
        return pair;
    }

    private static GlassFrame image(Display d) {
        return new GlassFrame(d.physical, d.width, d.height, d.rotation, SystemClock.now);
    }

    private static GlassFrame frame(Display d0, Display d1) {
        return outgoing.windowFrame(d1, d1.width, d1.height);
    }

    private static void checkDraw(Display target, GlassFrame expected) {
        Canvas canvas = new Canvas(target.width,target.height);
        Rect full = new Rect(0,0,target.width,target.height);
        GlassFrame drawn = outgoing.drawWindowBackdrop(canvas,target,full,new Paint());
        check(drawn==expected && canvas.drawn==(expected==null?null:expected.getBitmap()), "actual window draw selects the panel's bitmap or draws nothing");
        check(expected==null?canvas.placement==null:full.equals(canvas.placement), "physical framebuffer fills its entire view");
        Canvas torn = new Canvas(target.height,target.width);
        check(outgoing.drawWindowBackdrop(torn,target,full,new Paint())==null && torn.drawn==null, "old output buffer cannot receive a new panel's image");
        Rect center = new Rect(0,target.height/4,target.width,target.height*3/4);
        check(outgoing.drawWindowBackdrop(canvas,target,center,new Paint())==null, "a centered strip is never an eligible native viewport");
    }

    private static void stroke(boolean closing, boolean landscape, boolean animateOutgoing) {
        Context context = new Context();
        outgoing.clear();
        SystemClock.now += 3000;
        long start = SystemClock.now;
        Display source = panel(closing, landscape, 0);
        Display destination = panel(!closing, landscape, 1);
        destination.state = destination.committed = Display.STATE_OFF;
        Bundle reply = new Bundle();
        reply.putBundle("panelIdentity", mapping(source, destination));
        reply.putLong("liveV2Session", start);
        reply.putLong("outgoingSession", start);
        reply.putLong("outgoingCaptureAt", animateOutgoing ? start : 0);
        reply.putString("outgoingPhysical", animateOutgoing ? source.physical : "");
        reply.putLong("outgoingUntil", start + 2000);
        reply.putLong("startupUntil", start + 800);
        reply.putBoolean("clientInteractive", true);
        reply.putBoolean("clientAnimation", true);
        reply.putBoolean("liveV2EarlyHandoff", true);
        reply.putBoolean("liveV2AnimateOutgoing", animateOutgoing);
        reply.putInt("liveV2OriginSlot", closing ? 1 : 0);
        outgoing.update(context, reply);
        check(outgoing.primaryAllowed(source, source.width, source.height)==animateOutgoing,
                "the valid outgoing primary stays available until its physical mapping changes");
        check(outgoing.startupShadeAllowed(source,closing,source.width,source.height,source.rotation)==animateOutgoing,
                "the original primary respects the outgoing animation switch");
        check(!outgoing.startupShadeAllowed(source,!closing,source.width,source.height,source.rotation),
                "the other panel's shade cannot paint the original primary");
        if (animateOutgoing) {
            GlassFrame raw = new GlassFrame(source.physical,source.width,source.height,source.rotation,start,true);
            int refreshes = GlassFrames.primaryRefreshes;
            GlassFrames.acquired.invoke(raw);
            check(GlassFrames.primaryRefreshes==refreshes+1,"acquired pixels wake the primary without waiting for mip delivery");
            check(outgoing.sourceForPrimary(source,null)==raw,"the original primary can project its own fresh raw pixels");
            GlassFrame live=image(source);
            check(outgoing.sourceForPrimary(source,live)==live,"a matching regular source retains priority");
        }
        checkDraw(destination,null);
        GlassFrame own = image(source);
        if (animateOutgoing) {
            outgoing.acquired(start - 1);
            check(outgoing.getHandoffCaptureDone()==0,"a retired shutter cannot release this leg");
            if (!landscape) {
                outgoing.acquired(start);
                check(outgoing.getHandoffCaptureDone()==0,"the shutter alone must not release the early switch");
            }
            outgoing.primaryFramePosted(image(destination),source,closing,80);
            outgoing.primaryFramePosted(own,source,!closing,80);
            check(outgoing.getHandoffCaptureDone()==0,"another panel or renderer cannot release the early switch");
            outgoing.primaryFramePosted(own,source,closing,80);
            check(outgoing.getAnimatedSourceReadyAt()==0,"posting glass does not acknowledge a compositor commit");
            outgoing.sourceCommitted(start-1,own,source,closing);
            outgoing.sourceCommitted(start,own,source,!closing);
            check(outgoing.needsSourceCommit(start,own,source,closing),"wrong leg or renderer cannot acknowledge outgoing glass");
            outgoing.sourceCommitted(start,own,source,closing);
            check(!outgoing.needsSourceCommit(start,own,source,closing)&&outgoing.getAnimatedSourceReadyAt()==0,
                    "a matching glass commit alone still needs the retained backdrop");
            if (landscape) {
                check(outgoing.getHandoffCaptureDone()==0,"an animation post alone must wait for the shutter");
                outgoing.acquired(start);
            }
            check(outgoing.getHandoffCaptureDone()==start&&outgoing.getCapturedAt()==0,
                    "outgoing readiness is reported once both the animation post and shutter arrive");
        }
        SystemClock.now += 4;
        GlassFrame reduced = image(source);
        reduced.getBitmap().width = Math.round(reduced.getWidth() * (640f / Math.max(source.width, source.height)));
        reduced.getBitmap().height = Math.round(reduced.getHeight() * (640f / Math.max(source.width, source.height)));
        GlassFrames.current = reduced;
        outgoing.rememberPrimary(reduced, source);
        check(frame(source, destination) == null, "an OFF peer has no drawable content");
        SystemClock.now += 24;
        destination.state = Display.STATE_ON;
        mapping(source, destination);
        check(frame(source, destination) == null, "requested power without committed ON is insufficient");
        destination.committed = Display.STATE_ON;
        mapping(source, destination);
        if(animateOutgoing){
            reply.putBoolean("liveV2SourcePinned",true);
            outgoing.update(context,reply);
            check(frame(source,destination)==null,"a previous helper's pin hint cannot project D0 onto its peer");
            checkDraw(destination,null);
            source.rotation=(source.rotation+1)%4;
            mapping(source,destination);
            check(frame(source,destination)==null,"a stale rotation cannot fill the secondary panel");
            source.rotation=(source.rotation+3)%4;
            mapping(source,destination);
            reply.putBoolean("liveV2SourcePinned",false);
            outgoing.update(context,reply);
        }
        for (int i = 0; i < 3; i++) {
            SystemClock.now += 16;
            mapping(source, destination);
            GlassFrames.current = image(source);
            check(frame(source, destination) == null, "never fit or stretch the current primary onto D1 before the remap");
        }
        checkDraw(destination,null);
        check(outgoing.windowFrame(destination, destination.height, destination.width) == null, "local D1 view is still the old size");
        source.committed = Display.STATE_OFF;
        mapping(source, destination);
        check(frame(source, destination) == null, "a paired ON readback is required at the draw");
        source.committed = Display.STATE_ON;
        Bundle mixed = mapping(source, destination);
        mixed.getBundle("d1").putString("id", source.physical);
        check(frame(source, destination) == null, "a torn remap cannot paint the primary twice");
        source.id = 1;
        destination.id = 0;
        SystemClock.now += 25;
        Bundle partial = mapping(destination, source);
        partial.getBundle("d0").putInt("w",source.width);
        partial.getBundle("d0").putInt("h",source.height);
        check(!outgoing.primaryAllowed(destination, source.width, source.height), "new ID with departing dimensions cannot expose the old primary host");
        check(!outgoing.primaryHostAllowed(destination), "the outer host still rejects a mixed physical readback");
        check(!outgoing.startupShadeAllowed(destination,!closing,destination.width,destination.height,destination.rotation),
                "mixed physical dimensions cannot authorize even the untextured fold shade");
        check(frame(destination, source) == (animateOutgoing ? reduced : null),
                "the outgoing panel can show its own image while D0 still has departing dimensions");
        destination.state=destination.committed=Display.STATE_OFF;
        mapping(destination,source);
        checkDraw(source,animateOutgoing ? reduced : null);
        check(!outgoing.primaryAllowed(destination,destination.width,destination.height),
                "the incoming primary still requires its own committed ON state");
        check(!outgoing.startupShadeAllowed(destination,!closing,destination.width,destination.height,destination.rotation),
                "the incoming panel cannot be shaded while reported OFF");
        source.committed=Display.STATE_OFF;
        mapping(destination,source);
        checkDraw(source,null);
        source.committed=Display.STATE_ON;
        destination.state=destination.committed=Display.STATE_ON;
        mapping(destination, source);
        check(outgoing.primaryHostAllowed(destination), "native mapping enables the host independently of its delayed layout");
        check(!outgoing.primaryAllowed(destination, source.width, source.height), "old renderer bounds still cannot expose new primary content");
        check(outgoing.primaryAllowed(destination, destination.width, destination.height), "new primary with its native bounds can expose its renderer");
        check(outgoing.startupShadeAllowed(destination,!closing,destination.width,destination.height,destination.rotation),
                "verified incoming geometry can show fold shading before any incoming screenshot");
        check(!outgoing.startupShadeAllowed(destination,!closing,destination.width,destination.height,(destination.rotation+2)%4),
                "a renderer in the prior rotation cannot paint a native shade");
        check(outgoing.sourceForPrimary(destination,null)==null,"an outgoing raw image never supplies the incoming primary");
        check(frame(destination, source) == (animateOutgoing ? reduced : null), "source-only fallback can cover D1 while the native image is in transit");
        checkDraw(source,animateOutgoing?reduced:null);
        GlassFrame preExchange = image(destination);
        outgoing.destinationCommit(start,preExchange,destination,!closing);
        check(outgoing.getCommittedLeg()==0,"a frame from before exchange authorization cannot uncover the panels");
        SystemClock.now++;
        reply.putLong("liveV2ExchangeAt",SystemClock.now);
        outgoing.update(context,reply);
        mapping(destination,source);
        outgoing.destinationCommit(start,preExchange,destination,!closing);
        check(outgoing.getCommittedLeg()==0,"an old capture with a delayed commit is still ineligible");
        GlassFrames.current = image(destination);
        outgoing.destinationCommit(start-1,GlassFrames.current,destination,!closing);
        check(outgoing.getCommittedLeg()==0,"the new destination image cannot acknowledge a previous leg");
        outgoing.destinationCommit(start,GlassFrames.current,destination,!closing);
        check(outgoing.getCommittedLeg()==start,"a current committed destination frame acknowledges its own exchange");
        outgoing.rememberPrimary(GlassFrames.current, destination);
        check(frame(destination, source) == (animateOutgoing ? reduced : null), "capturing the native incoming screen cannot overwrite the departing image");
        if (animateOutgoing) {
            SystemClock.now = start + 204;
            mapping(destination, source);
            GlassFrames.deliver(own);
            check(outgoing.getAnimatedSourceReadyAt()==start,"only this leg's validated capture and source commit authorize animated protection");
            check(frame(destination, source) == own, "a 204 ms late same-panel copy from the old D0 replaces only its own fallback");
            checkDraw(source,own);
            source.rotation = (source.rotation + 2) % 4;
            check(frame(destination, source) == null, "a rotation ahead of the shell sample is unusable");
            mapping(destination, source);
            check(frame(destination, source) == null, "a wrong-rotation outgoing capture never falls back to D0");
            source.rotation = (source.rotation + 2) % 4;
            mapping(destination, source);
            check(frame(destination, source) == own, "verified rotation restores only this panel's capture");
            // Reverse while the old shutter is complete. The stale bitmap and the
            // incoming D0 must both be rejected until a new, matching D1 exists.
            long reverse = ++SystemClock.now;
            reply.putInt("liveV2OriginSlot", closing ? 0 : 1);
            reply.putString("outgoingPhysical",destination.physical);
            reply.putLong("outgoingCaptureAt",reverse);
            reply.putBundle("panelIdentity",mapping(destination,source));
            outgoing.update(context,reply);
            check(frame(destination,source)==null && outgoing.primaryAllowed(destination,destination.width,destination.height),
                    "reversing revokes the last secondary picture and retains the correctly mapped primary");
            GlassFrame reversed = image(destination);
            GlassFrames.deliver(reversed);
            source.id=0;destination.id=1;
            mapping(source,destination);
            checkDraw(destination,reversed);
            check(frame(source,destination)==reversed && outgoing.primaryAllowed(source,source.width,source.height),
                    "after reversal each display uses its own native dimensions");
            source.id=1;destination.id=0;
        }
        GlassFrames.current = null;
        SystemClock.now += 351;
        check(frame(destination, source) == null, "a stale mapping cannot paint either source");
        SystemClock.now=start+1100;
        mapping(destination,source);
        check(outgoing.startupShadeAllowed(destination,!closing,destination.width,destination.height,destination.rotation)==animateOutgoing,
                "the animated fold remains shaded if a capture is late beyond the first 800 ms");
        if (!animateOutgoing) {
            // A new leg may share a session without ever requesting an outgoing screenshot.
            long reverse=SystemClock.now;
            reply.putLong("liveV2LegStart",reverse);
            reply.putInt("liveV2OriginSlot",closing?0:1);
            outgoing.update(context,reply);
            source.id=0;destination.id=1;
            mapping(source,destination);
            check(outgoing.startupShadeAllowed(source,closing,source.width,source.height,source.rotation),
                    "the incoming shade follows a reversal with outgoing capture disabled");
            reply.putLong("liveV2LegStart",start);
            reply.putInt("liveV2OriginSlot",closing?1:0);
            outgoing.update(context,reply);
            check(outgoing.startupShadeAllowed(source,closing,source.width,source.height,source.rotation),
                    "an older response cannot reinstate the previous leg");
            source.id=1;destination.id=0;
        }
        SystemClock.now = start + 2000;
        mapping(destination, source);
        check(frame(destination, source) == null && !outgoing.primaryAllowed(destination,destination.width,destination.height),
                "even a fresh mapping cannot extend an expired motion session");
        check(!outgoing.startupShadeAllowed(destination,!closing,destination.width,destination.height,destination.rotation),
                "a fresh mapping cannot extend shading past the motion lease");
        outgoing.clear();
        PanelIdentity.accept(null);
    }

    public static void main(String[] args) {
        for (boolean closing : new boolean[]{false, true})
            for (boolean landscape : new boolean[]{false, true})
                for (boolean outgoingEnabled : new boolean[]{false, true}) stroke(closing, landscape, outgoingEnabled);
        System.out.println("LiveV2OwnPanelTest: " + checks + " physical source, full-window draws, delayed capture, reversal and expiry checks passed");
    }
}
