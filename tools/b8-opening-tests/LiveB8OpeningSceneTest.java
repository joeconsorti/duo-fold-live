package org.duofold.live.experimental.b8;

import android.graphics.Rect;
import android.os.Bundle;
import android.view.SurfaceControl;
import java.io.File;
import java.util.Arrays;

/** The real scene with a deterministic SurfaceControl recorder. The unmasked
 * destination is modeled as the stale, cover-aspect task scaled to the inner
 * canvas. An opaque, black layer must win independently of those native pixels. */
public final class LiveB8OpeningSceneTest {
    private static int checks;

    private static void check(boolean value, String reason) {
        checks++;
        if (!value) throw new AssertionError(reason);
    }

    private static LiveB8Scene opening(LiveB8Power power) throws Exception {
        return LiveB8Scene.prepare(new File("."), power, "cover", true);
    }

    private static LiveB8Power.Info panel(String id, int stack, int rotation) {
        LiveB8Power.Info info = new LiveB8Power.Info(id, stack);
        info.rotation = rotation;
        if ((rotation & 1) == 1) {
            int w = info.logicalWidth;
            info.logicalWidth = info.logicalHeight;
            info.logicalHeight = w;
        }
        return info;
    }

    private static boolean contains(Rect crop, int x, int y) {
        return crop == null || (x >= crop.left && x < crop.right && y >= crop.top && y < crop.bottom);
    }

    private static SurfaceControl root(int stack) {
        for (SurfaceControl s : SurfaceControl.all)
            if (!s.released && s.parent == null && s.stack == stack && s.name.startsWith("DuoB8MovingRoot_"))
                return s;
        throw new AssertionError("Missing root on stack " + stack);
    }

    private static boolean blackCovers(int stack, int x, int y) {
        SurfaceControl highestRoot = null;
        for (SurfaceControl candidate : SurfaceControl.all) {
            if (candidate.parent != null || candidate.released || candidate.stack != stack ||
                !candidate.visible || candidate.alpha != 1f || !contains(candidate.crop, x, y)) continue;
            if (highestRoot == null || candidate.layer > highestRoot.layer) highestRoot = candidate;
        }
        if (highestRoot == null) return false;
        SurfaceControl top = highestRoot;
        SurfaceControl child = null;
        for (SurfaceControl s : SurfaceControl.all) {
            if (s.parent != highestRoot || s.released || !s.visible || s.alpha != 1f || !contains(s.crop, x, y)) continue;
            if (child == null || s.layer > child.layer) child = s;
        }
        if (child != null) top = child;
        return top.colorLayer && top.opaque && top.skipScreenshot && Arrays.equals(top.color, new float[]{0f, 0f, 0f});
    }

    private static void fullBlack(int stack, LiveB8Power.Info inner, String stage) {
        int w = inner.logicalWidth, h = inner.logicalHeight;
        for (int x : new int[]{0, w / 2, w - 1}) {
            for (int y : new int[]{0, h / 2, h - 1})
                check(blackCovers(stack, x, y), stage + " exposed stale source content at (" + x + "," + y + ")");
        }
    }

    private static void guardSequence(int rotation, boolean closing) throws Exception {
        LiveB8Power power = new LiveB8Power();
        LiveB8Power.Info from = panel(closing?"inner":"cover", 7, rotation), to = panel(closing?"cover":"inner", 13, rotation);
        power.rows[0] = from;
        power.rows[1] = to;
        LiveB8Scene scene = LiveB8Scene.prepare(new File("."),power,closing?"inner":"cover",true);
        check(scene != null, "coherent source-to-destination layout can prepare");
        try {
            check(!scene.mapped() && !scene.openingRouteVerified(), "completion must precede power/wake and recovery eligibility");
            SurfaceControl.finish();
            check(scene.mapped(), "completed scene is eligible");
            fullBlack(13, to, "cold arrival before renderer attach");
            check(!root(7).visible, "outgoing panel remains untouched at startup");
            Bundle handles = (Bundle)scene.handles();
            check(handles.getBundle("p0").get("openingGuard") == null, "outgoing panel receives no reveal authority");
            SurfaceControl guard = (SurfaceControl)handles.getBundle("p1").get("openingGuard");
            check(guard != null && guard.visible && guard.stack == 13, "only destination gets a handle to its own guard");

            // Adversarial renderer input deliberately projects a source task
            // across the entire destination canvas. It cannot punch through the guard.
            SurfaceControl stale = new SurfaceControl.Builder().setName("ScaledSourceAtDestinationSize")
                .setParent(root(13)).build();
            new SurfaceControl.Transaction().setVisibility(root(13), true).setLayer(stale, 1).setVisibility(stale, true)
                .setCrop(stale, new Rect(0, 0, to.logicalWidth, to.logicalHeight)).apply();
            fullBlack(13, to, "stale source buffer");
            scene.opacity(.25f);
            new SurfaceControl.Transaction().setCrop(root(13), new Rect(30, 80,
                to.logicalWidth - 40, to.logicalHeight - 20)).apply();
            fullBlack(13, to, "partial dissolve and exposed native bar crop");
            int count = SurfaceControl.transactions;
            for (int i = 0; i < 12; i++) scene.refresh(power);
            fullBlack(13, to, "awaiting app window and GPU frame");
            check(count == SurfaceControl.transactions, "unchanged waits issue no duplicate layer writes");

            power.rows[1] = null;
            scene.refresh(power);
            check(!scene.mapped() && !scene.openingRouteVerified(), "unavailable destination identity invalidates readiness");
            fullBlack(13, to, "missing inner metadata");
            power.rows[0] = to;
            power.rows[1] = null;
            to.layerStack = 31;
            scene.refresh(power);
            check(!scene.openingRouteVerified(), "new sole-panel stack is not verified before its compositor callback");
            SurfaceControl.finish();
            check(!scene.mapped() && scene.openingRouteVerified(),
                "sole native destination permits bounded endpoint wait, while two-panel render is not ready");
            fullBlack(31, to, "single native destination after fast fold or unfold");
            power.rows[1] = from;
            to.layerStack = 7;
            from.layerStack = 13;
            scene.refresh(power);
            check(!scene.mapped(), "a newly submitted remap is still pending");
            SurfaceControl.finish();
            fullBlack(7, to, "destination became primary");
            check(!root(13).visible, "guard did not migrate to physical source");
            new SurfaceControl.Transaction().setVisibility(guard, false).apply();
            to.layerStack = 13;
            from.layerStack = 7;
            power.rows[0] = from;
            power.rows[1] = to;
            scene.refresh(power);
            SurfaceControl.finish();
            check(!guard.visible && guard.stack == 13, "a remap after native reveal never resurrects the incoming guard");
        } finally {
            scene.close();
            SurfaceControl.finish();
            check(scene.closed(), "cancel closes guarded scene");
            for (SurfaceControl s : SurfaceControl.all) {
                if (s.colorLayer) check(s.released && !s.visible, "all owned guards released on cancellation");
            }
        }
    }

    private static void rejectAmbiguousStartup() throws Exception {
        LiveB8Power power = new LiveB8Power();
        int initial = SurfaceControl.all.size();
        power.rows[0] = panel("cover", 7, 0);
        power.rows[1] = null;
        check(opening(power) == null, "wait when Android has not enumerated the destination");
        power.rows[1] = panel("inner", 13, 0);
        power.rows[1].logicalWidth = power.rows[0].logicalWidth;
        power.rows[1].logicalHeight = power.rows[0].logicalHeight;
        check(opening(power) == null, "inner identity carrying old cover geometry cannot establish native mapping");
        power.rows[0] = panel("inner", 7, 0);
        power.rows[1] = panel("cover", 13, 0);
        check(opening(power) == null, "stale opening event with inner already primary cannot black out the cover");
        power.rows[1] = panel("inner", 13, 0);
        check(LiveB8Scene.prepare(new File("."), power, "inner", true) == null,
            "duplicate inner geometry cannot authorize a cover guard");
        power.rows[1] = panel("cover", 13, 0);
        check(initial == SurfaceControl.all.size(), "ambiguous startup allocates no surfaces");
        LiveB8Scene closing = LiveB8Scene.prepare(new File("."), power, "inner", false);
        try {
            SurfaceControl.finish();
            Bundle handles = (Bundle)closing.handles();
            check(handles.getBundle("p0").get("openingGuard") == null && handles.getBundle("p1").get("openingGuard") == null,
                "reverse leg receives no opening guard");
            check(!blackCovers(13, power.rows[1].logicalWidth / 2, power.rows[1].logicalHeight / 2),
                "legacy unguarded closing transition does not insert the opening blackout");
        } finally { closing.close(); SurfaceControl.finish(); }
    }

    public static void main(String[] args) throws Exception {
        for (int rotation = 0; rotation < 4; rotation++) { guardSequence(rotation,false); guardSequence(rotation,true); }
        rejectAmbiguousStartup();
        System.out.println("LiveB8OpeningSceneTest: " + checks + " guarded fold/unfold routing checks passed (transaction model)");
    }
}
