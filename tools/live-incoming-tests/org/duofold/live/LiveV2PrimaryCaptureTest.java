package org.duofold.live;

import android.os.SystemClock;
import android.view.Display;

/** Exercise the compiled predicate used for adopting the first destination capture. */
public class LiveV2PrimaryCaptureTest {
    private static int checks;

    private static void expect(boolean allowed, GlassFrame frame, Display target, String condition) {
        checks++;
        if (GlassFramesKt.matchesLivePrimary(frame, target, 0L) != allowed) throw new AssertionError(condition);
    }

    public static void main(String[] args) {
        Display panel = new Display();
        panel.physical = "local:101";
        panel.width = 2448;
        panel.height = 1848;
        SystemClock.now = 33729238;
        GlassFrame current = new GlassFrame(panel.physical, panel.width, panel.height, 0, 33729196);
        expect(true, current, panel, "inner capture received before display callback");
        long session=33728925L;
        RemappedPrimaryCapture pending=new RemappedPrimaryCapture(panel,"local:101",0,session,session);
        require(pending.accepts(current,session),"in-flight capture of the incoming physical D0 is reusable");
        require(!pending.accepts(null,session),"empty in-flight capture must be retried");
        require(!pending.accepts(current,session+1),"new fold discards the late capture");
        require(!new RemappedPrimaryCapture(panel,"local:202",0,session,session).accepts(current,session),
                "new mapping cannot admit the departing panel even if the Display object was remapped again");
        require(!new RemappedPrimaryCapture(panel,"local:101",2,session,session).accepts(current,session),
                "a rotated return cannot adopt a previous orientation");
        require(!new RemappedPrimaryCapture(panel,"local:101",0,session,current.getStamp()+1).accepts(current,session),
                "a pre-return image of the same physical panel must be discarded");
        checks++;
        if (GlassFramesKt.matchesLivePrimary(current, panel, current.getStamp() + 1))
            throw new AssertionError("a still-fresh frame from before this stroke or the previous remap");
        expect(false, current, null, "unknown primary");
        panel.id = 1;
        expect(false, current, panel, "D1");
        panel.id = 0;
        panel.state = 1;
        expect(false, current, panel, "sampled OFF");
        panel.state = 2;
        panel.committed = 1;
        expect(false, current, panel, "uncommitted ON");
        panel.committed = 2;
        panel.physical = "local:202";
        expect(false, current, panel, "new physical ID with old geometry");
        panel.physical = "local:101";
        panel.width = 1248;
        expect(false, current, panel, "same ID with wrong geometry");
        panel.width = 2448;
        panel.rotation = 2;
        expect(false, current, panel, "rotation changed without size change");
        panel.rotation = 0;
        SystemClock.now = current.getStamp() + 351;
        expect(false, current, panel, "expired capture");
        SystemClock.now = current.getStamp() + 15;
        current.getBitmap().recycle();
        expect(false, current, panel, "recycled during teardown");
        System.out.println("LiveV2PrimaryCaptureTest: " + checks + " compiled destination capture checks passed");
    }
    private static void require(boolean result,String condition){
        checks++;
        if(!result)throw new AssertionError(condition);
    }
}
