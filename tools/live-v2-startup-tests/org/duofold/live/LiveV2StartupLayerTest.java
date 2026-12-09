package org.duofold.live;

import android.content.Context;
import android.graphics.HardwareBufferRenderer;
import android.hardware.HardwareBuffer;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.view.Display;
import android.view.SurfaceControl;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

public class LiveV2StartupLayerTest {
    private static final String INNER = "local:4630947004648141459", COVER = "local:4630947123231501204";
    private static final List<String> shellReplay = new ArrayList<>();
    private static final List<String> directReplay = new ArrayList<>();
    private static int checks;

    private static void check(boolean value, String message) {
        checks++;
        if (!value) throw new AssertionError(message);
    }
    private static void await(BooleanSupplier condition, String message) throws Exception {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
        while (!condition.getAsBoolean() && System.nanoTime() < end) Thread.sleep(1);
        check(condition.getAsBoolean(), message);
    }
    private static Runnable take(BlockingQueue<Runnable> queue) throws Exception {
        Runnable next = queue.poll(2, TimeUnit.SECONDS);
        check(next != null, "expected an independent callback"); return next;
    }
    private static Bundle row(String id, int w, int h, int power, int committed) {
        Bundle row = new Bundle();
        row.putString("id", id);
        row.putInt("w", w); row.putInt("h", h); row.putInt("r", 0);
        row.putInt("state", power); row.putInt("committed", committed);
        return row;
    }
    private static class Stroke implements AutoCloseable {
        final Context host = new Context();
        final Display display = host.displays.display;
        final SurfaceControl root = new SurfaceControl(), child;
        final AtomicInteger primaryHints = new AtomicInteger();
        final boolean fromInner;
        final long start;
        long authorizedUntil;
        final GlassFrame source;
        final LiveV2StartupLayer layer;

        Stroke(long start, boolean fromInner, int captureMs) {
            this(start, fromInner, captureMs, false);
        }
        Stroke(long start, boolean fromInner, int captureMs, boolean early) {
            this.start = start;
            authorizedUntil = start + 800;
            this.fromInner = fromInner;
            display.id = 1;
            source = new GlassFrame(fromInner ? INNER : COVER, fromInner ? 2448 : 1248,
                    fromInner ? 1848 : 1972, 0, start + 1);
            sample(captureMs, false, 1, 1);
            layer = new LiveV2StartupLayer(host, start, source, start + 800, panels -> {
                primaryHints.incrementAndGet(); return true;
            }, early);
            child = SurfaceControl.latest;
        }
        void attach() { layer.attach(sc -> new SurfaceControl.Transaction().reparent(sc, root)); }
        void prepare() throws Exception {
            attach();
            take(SurfaceControl.commits).run();
            take(HardwareBufferRenderer.draws).run();
            take(SurfaceControl.commits).run();
            await(() -> layer.readySession() == start, "buffer and parent have both committed");
            check(child.posted == source.getBitmap() && child.fenced && child.parent == root && !child.visible && child.z < 0,
                    "the same full-size image is staged below the secure animation before any swap");
        }
        Bundle sample(int elapsed, boolean swapped, int state, int committed) {
            SystemClock.now = start + elapsed;
            boolean primaryInner = swapped != fromInner;
            Bundle sample = new Bundle();
            sample.putString("nativeInner", INNER); sample.putString("nativeCover", COVER);
            sample.putLong("stamp", SystemClock.now);
            sample.putLong("startupSession", start); sample.putLong("startupUntil", authorizedUntil);
            sample.putBundle("d0", row(primaryInner ? INNER : COVER, primaryInner ? 2448 : 1248,
                    primaryInner ? 1848 : 1972, swapped ? state : 2, swapped ? committed : 2));
            int w = primaryInner ? 1248 : 2448, h = primaryInner ? 1972 : 1848;
            sample.putBundle("d1", row(primaryInner ? COVER : INNER, w, h, state, committed));
            display.state = state; display.width = w; display.height = h; display.rotation = 0;
            LiveAngles.reply = sample;
            return sample;
        }
        void record(int elapsed) {
            long ready = layer.readySession(), needsRoot = layer.needsRootSession();
            check((ready == start || ready == 0) && (needsRoot == start || needsRoot == 0), "ack belongs to this stroke");
            shellReplay.add(start+" "+(fromInner?1:0)+" "+elapsed+" "+(ready==start?1:0)+" "+(needsRoot==start?1:0));
        }
        void verifyHidden(String why) throws Exception {
            int after = LiveAngles.reads.get() + 2;
            await(() -> LiveAngles.reads.get() >= after, "observer ran for " + why);
            check(!child.visible, why);
        }
        @Override public void close() {
            layer.close();
            Runnable job;
            while ((job = Handler.ui.poll()) != null) job.run();
        }
    }

    private static void order(boolean inner, int capture, int oldSwap, int staged, boolean noRoot) throws Exception {
        long start = inner ? (staged > 350 ? 40715681 : 40900000) : 40710746;
        try (Stroke s = new Stroke(start, inner, capture)) {
            if (!noRoot) { s.attach(); take(SurfaceControl.commits).run(); }
            check(s.layer.readySession() == 0, "capture delivery cannot authorize the swap");
            s.record(capture);
            s.sample(oldSwap, false, 1, 1);
            take(HardwareBufferRenderer.draws).run();
            Runnable gpuCommit = take(SurfaceControl.commits);
            check(s.child.posted == s.source.getBitmap() && s.layer.readySession() == 0, "GPU submission still awaits compositor");
            s.record(oldSwap);
            if (noRoot) {
                gpuCommit.run();
                await(() -> s.layer.needsRootSession() == start, "already rendered but no secure parent");
                s.sample(oldSwap+1, false, 1, 1); s.record(oldSwap+1);
                s.attach();
                gpuCommit = take(SurfaceControl.commits);
            }
            s.sample(staged, false, 1, 1);
            gpuCommit.run();
            await(() -> s.layer.readySession() == start, "compositor releases matching startup image");
            s.record(staged);
            check(!s.child.visible, "prior D1 cannot show the outgoing screenshot");
        }
    }

    private static void replay(long start, boolean fromInner, int capture, int off, int on, int normalDraw)
            throws Exception {
        try (Stroke s = new Stroke(start, fromInner, capture)) {
            s.prepare();
            s.sample(capture+1, false, 2, 2);
            s.verifyHidden("a lit D1 that still belongs to the other panel stays transparent");
            s.sample(off, true, 1, 1);
            await(() -> s.child.visible, "verified buffer armed on physical D1 while still OFF");
            check(s.primaryHints.get() == 0, "OFF does not imply the incoming primary is ready");
            Runnable queued = () -> {};
            Handler.ui.offer(queued);
            s.sample(on, true, 2, 2);
            await(() -> Handler.ui.size() >= 2, "independent destination hint");
            Runnable hint = take(Handler.ui);
            check(hint != queued, "the first verified native mapping passes queued UI work");
            hint.run(); take(Handler.ui).run();
            check(s.primaryHints.get() == 1, "native destination reaches primary host");
            s.sample(normalDraw, true, 2, 2);
            check(s.child.visible, "underlay remains below the ordinary animation across its first frame");
            Bundle torn = s.sample(normalDraw + 5, true, 2, 2);
            torn.getBundle("d0").putString("id", s.source.getPhysicalId());
            s.verifyHidden("withdraw from conflicting identities");
            s.sample(normalDraw + 12, true, 2, 2);
            await(() -> s.child.visible, "re-arm the existing image after a transient mapping loss");
            Handler.expire(start + 800);
            check(!s.child.visible && s.child.parent == null && s.child.released && !s.source.getBitmap().isRecycled(),
                    "bounded cleanup leaves the normal animation owning its source");
        }
    }

    private static void powerPreparationDeadline() throws Exception {
        try (Stroke s = new Stroke(46_000_000, false, 48)) {
            s.prepare();
            s.authorizedUntil = s.start + 2000;
            s.sample(180, false, 2, 2);
            await(() -> Handler.deadlines.containsValue(s.authorizedUntil), "shell power preparation extends the staged image");
            Handler.expire(s.start + 800);
            check(s.layer.readySession() == s.start && !s.child.visible, "same image survives slow brightness preparation on the source");
            s.authorizedUntil = s.start + 1750;
            s.sample(950, true, 2, 2);
            await(() -> s.child.visible && Handler.deadlines.containsValue(s.authorizedUntil),
                    "remap starts the shorter outgoing frame deadline");
            Handler.expire(s.authorizedUntil - 1);
            check(s.layer.readySession() == s.start, "staged image is usable through its last authorized millisecond");
            Handler.expire(s.authorizedUntil);
            s.layer.updateDeadline(s.start + 2500);
            check(s.child.released && !s.child.visible && s.layer.readySession() == 0, "late extension cannot revive the retired image");
        }
    }

    private static void sleepingCompositor() throws Exception {
        try (Stroke s = new Stroke(48_000_000, true, 63)) {
            s.attach();
            Runnable parent = take(SurfaceControl.commits);
            take(HardwareBufferRenderer.draws).run();
            Runnable buffer = take(SurfaceControl.commits);
            s.sample(94, false, 1, 1);
            check(s.layer.needsRootSession() == 0 && s.layer.readySession() == 0, "give in-flight callbacks a chance");
            s.sample(95, false, 1, 1);
            check(s.layer.needsRootSession() == s.start && s.layer.readySession() == 0, "sleeping compositor can wake without a swap");
            s.sample(120, false, 2, 2);
            check(s.layer.needsRootSession() == 0, "an already lit peer needs no wake");
            s.sample(125, false, 1, 1);
            buffer.run();
            await(() -> s.layer.needsRootSession() == s.start, "root can delay its commit after the GPU buffer");
            check(s.layer.readySession() == 0, "a submitted but uncommitted parent cannot authorize the destination");
            parent.run();
            await(() -> s.layer.readySession() == s.start && s.layer.needsRootSession() == 0, "both callbacks resolve the wait");
        }
    }

    private static void interruptions() throws Exception {
        for (int cause = 0; cause < 7; cause++) {
            try (Stroke s = new Stroke(50_000_000L + cause * 1000, true, 50)) {
                s.prepare();
                s.sample(250, true, 2, 2);
                await(() -> s.child.visible, "source before interruption");
                switch (cause) {
                    case 0: s.host.keyguard.locked = true; break;
                    case 1: s.host.power.interactive = false; break;
                    case 2: RuntimeConsent.consent = false; break;
                    case 3: RuntimeSettings.enabled = false; break;
                    case 4: FoldingModeSettings.v2 = false; break;
                    case 5: LiveAngles.reply = null; break;
                    default: s.sample(300, false, 2, 2);
                }
                await(() -> !s.child.visible, "withdraw on interruption " + cause);
                if (cause < 6) await(() -> s.child.released && s.layer.readySession() == 0, "revoke ownership");
            } finally { RuntimeConsent.consent = RuntimeSettings.enabled = FoldingModeSettings.v2 = true; }
        }
        try (Stroke s = new Stroke(51_000_000, false, 55)) {
            s.prepare();
            LiveAngles.entered = new CountDownLatch(1);
            LiveAngles.resume = new CountDownLatch(1);
            check(LiveAngles.entered.await(2, TimeUnit.SECONDS), "shell read held in flight");
            Handler.expire(s.start + 800);
            check(!s.child.visible && s.child.released, "expire during blocked IPC");
            LiveAngles.resume.countDown();
            check(s.layer.readySession() == 0, "late shell response cannot authorize another remap");
        } finally { LiveAngles.resume = null; }
        try (Stroke s = new Stroke(52_000_000, true, 50)) {
            s.attach();
            Runnable oldParent = take(SurfaceControl.commits), oldGpu = take(HardwareBufferRenderer.draws);
            s.layer.close(); oldParent.run(); oldGpu.run();
            HardwareBuffer last = HardwareBuffer.all.get(HardwareBuffer.all.size()-1);
            await(() -> last.closed, "free late GPU results after session cancellation");
            check(!s.child.visible && s.layer.readySession() == 0 && SurfaceControl.commits.isEmpty(),
                    "late callbacks cannot publish or approve an obsolete frame");
        }
    }

    private static void sleepingPeer(long start, boolean inner, int captureMs, int stagedMs) throws Exception {
        try (Stroke s = new Stroke(start, inner, captureMs)) {
            android.hardware.SyncFence fence = new android.hardware.SyncFence(false);
            HardwareBufferRenderer.nextFence = fence;
            take(HardwareBufferRenderer.draws).run();
            check(fence.waiting.await(2, TimeUnit.SECONDS), "GPU wait starts independently of the display");
            check(s.layer.stagedSession() == 0 && s.layer.readySession() == 0 && !s.child.visible,
                    "submitted work with an unsignalled fence cannot authorize the swap");
            directReplay.add(start+" "+(inner?1:0)+" "+captureMs+" 0");
            s.sample(stagedMs, false, 1, 1);
            fence.signal.countDown();
            Runnable buffer = take(SurfaceControl.commits);
            await(() -> s.layer.stagedSession() == start, "GPU signals while the sleeping peer has no parent");
            check(s.child.parent == null && !s.child.visible && s.child.posted == s.source.getBitmap(),
                    "the unhosted image is the captured native frame and stays hidden");
            directReplay.add(start+" "+(inner?1:0)+" "+stagedMs+" 1");
            buffer.run();s.attach();
            Runnable parent = take(SurfaceControl.commits);
            s.sample(stagedMs+30, true, 1, 1);
            check(!s.child.visible && s.layer.readySession() == 0, "a new D1 mapping alone cannot reveal the uncommitted child");
            parent.run();
            await(() -> s.layer.readySession() == start && s.child.visible, "both callbacks arm the outgoing image on its own D1");
            check(s.child.parent == s.root && s.child.z < 0, "same buffer is underneath the secure parent");
        }
    }

    private static void ownerBeforeWindow(boolean inner, boolean early) throws Exception {
        Context host = new Context();
        LiveV2Outgoing owner = LiveV2Outgoing.INSTANCE;
        owner.clear();
        long token = (inner ? 63_000_000 : 62_000_000) + (early ? 4_000_000 : 0);
        SystemClock.now = token;
        String physical = inner ? INNER : COVER;
        int w = inner ? 2448 : 1248, h = inner ? 1848 : 1972;
        Bundle response = new Bundle(), panels = new Bundle();
        panels.putBundle("d0", row(physical, w, h, 2, 2));
        panels.putBundle("d1", row(inner?COVER:INNER,inner?1248:2448,inner?1972:1848,1,1));
        panels.putString("nativeInner",INNER); panels.putString("nativeCover",COVER);
        panels.putLong("stamp",token); panels.putLong("startupSession",token); panels.putLong("startupUntil",token+350);
        LiveAngles.reply=panels;
        response.putBundle("panelIdentity", panels);
        response.putString("outgoingPhysical", physical);
        response.putLong("outgoingSession", token); response.putLong("outgoingCaptureAt", token);
        response.putLong("liveV2Session", token); response.putLong("outgoingUntil", token+350);
        response.putLong("startupUntil", token+350);
        response.putBoolean("clientInteractive", true); response.putBoolean("clientAnimation", true);
        response.putBoolean("liveV2EarlyHandoff",early);
        response.putInt("liveV2OriginSlot",inner?1:0);
        owner.update(host, response);
        GlassFrame source = new GlassFrame(physical, w, h, 0, token+1);
        SystemClock.now += 48;
        if(early)GlassFrames.acquired.invoke(source); else GlassFrames.deliver(source);
        LiveV2StartupLayer layer = owner.getPresentation();
        if(early) {
            check(layer == null && owner.ensurePresentation(host) == null && owner.getStartupFrame() == source,
                    "early route retains its raw window image without starting a second renderer or observer");
            owner.clear();
            GlassFrame late=new GlassFrame(physical,w,h,0,token+1);
            GlassFrames.deliver(late);
            check(late.getBitmap().isRecycled(),"cancelled mip delivery cannot republish the raw window image");
            return;
        }
        check(layer != null && owner.getCapturedAt() == (early?0:token) && owner.getStartupFrame() == source,
                "actual frame owner starts offscreen before any secondary window exists");
        take(HardwareBufferRenderer.draws).run();
        Runnable committed = take(SurfaceControl.commits);
        await(() -> layer.stagedSession() == token, "the binder can read the staged image directly from its owner");
        check(layer.readySession() == 0 && owner.ensurePresentation(host) == layer, "the later window adopts the same layer");
        owner.clear(); committed.run();
        if(early) {
            GlassFrame late=new GlassFrame(physical,w,h,0,token+1);
            GlassFrames.deliver(late);
            check(late.getBitmap().isRecycled(),"cancelled mip delivery cannot republish the raw startup image");
        }
        check(layer.stagedSession() == 0 && owner.getPresentation() == null && !SurfaceControl.latest.visible,
                "revocation between GPU and compositor releases the unhosted layer");
    }

    private static void earlyCommitDelay(long session,boolean closing,int capture,int off,int on) throws Exception {
        try(Stroke s=new Stroke(session,closing,capture,true)) {
            s.attach();
            Runnable parent=take(SurfaceControl.commits);
            take(HardwareBufferRenderer.draws).run();
            Runnable pixels=take(SurfaceControl.commits);
            await(()->s.layer.stagedSession()==session,"raw image GPU work completes independently");
            s.sample(off,true,1,1);
            await(()->s.child.visible,"early source is armed on its own panel before OFF commit notifications return");
            check(s.layer.readySession()==0 && s.primaryHints.get()==0,
                    "queued source pixels never claim compositor completion or native primary readiness");
            s.sample(on,true,2,2);
            parent.run(); pixels.run();
            await(()->s.layer.readySession()==session,"delayed commit callbacks remain separately measured");
            while(!Handler.ui.isEmpty())take(Handler.ui).run();
            s.sample(on+15,true,2,2).putLong("startupSession",session+1);
            await(()->s.child.released,"a new capture ticket revokes this layer even within the same fold");
            check(!s.child.visible,"reversal cannot reuse an obsolete source");
        }
    }

    private static void cancelGpuWait() throws Exception {
        try (Stroke old = new Stroke(60_000_000, true, 40)) {
            android.hardware.SyncFence stale = new android.hardware.SyncFence(false);
            HardwareBufferRenderer.nextFence = stale;
            take(HardwareBufferRenderer.draws).run();
            check(stale.waiting.await(2, TimeUnit.SECONDS), "old fence waits");
            old.layer.close();
            await(() -> stale.closed, "revocation unblocks the shared renderer without a signal");
            check(stale.largestWait <= 16_000_000 && SurfaceControl.commits.isEmpty() && old.layer.stagedSession() == 0,
                    "cancelled GPU work cannot stage or delay the next fold");
        }
    }

    public static void main(String[] args) throws Exception {
        order(false,48,50,147,false);
        order(true,63,75,364,false);
        order(true,63,75,88,true);
        replay(40710746, false,48,116,169,206);
        replay(40715681, true,63,140,167,302);
        sleepingCompositor();
        powerPreparationDeadline();
        interruptions();
        sleepingPeer(124149272, false, 48, 66);
        sleepingPeer(124145687, true, 85, 263);
        cancelGpuWait();
        ownerBeforeWindow(false,false); ownerBeforeWindow(true,false);
        ownerBeforeWindow(false,true); ownerBeforeWindow(true,true);
        earlyCommitDelay(173667155,false,25,134,187);
        earlyCommitDelay(173671208,true,31,114,182);
        earlyCommitDelay(173675102,false,20,55,108);
        earlyCommitDelay(173679036,true,40,95,147);
        if (args.length == 1) {
            Files.write(Paths.get(args[0]), shellReplay);
            Files.write(Paths.get(args[0]+".direct"), directReplay);
        }
        System.out.println("LiveV2StartupLayerTest: " + checks + " compiled startup presentation checks passed");
    }
}
