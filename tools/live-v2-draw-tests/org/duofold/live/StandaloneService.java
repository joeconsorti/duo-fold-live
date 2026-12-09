package org.duofold.live;

import android.content.Context;
import android.view.SurfaceControl;

public class StandaloneService extends Context {
    public static final Companion Companion=new Companion();
    public static class Companion {
        public StandaloneService instance=new StandaloneService();
        public StandaloneService getInstance() { return instance; }
    }
    long stroke;
    boolean normalWindowReady;
    long returnStroke,returnLeg,deadline;
    boolean returnInner;
    int attachedDisplay = -1;
    int attachCalls;
    final SurfaceControl[] displayParents = new SurfaceControl[2];
    public boolean acceptsLiveV2PreviewReturn$app_githubDebug(long stroke,long leg,boolean inner) {
        return stroke==returnStroke&&leg==returnLeg&&inner==returnInner&&power.interactive&&!keyguard.locked
                &&android.os.SystemClock.now<deadline;
    }
    public long previewReturnDeadline$app_githubDebug(){return deadline;}
    SurfaceControl attached;
    public boolean acceptsLiveV2Capture$app_githubDebug(long ticket) {
        return ticket>0 && ticket==stroke && power.interactive && !keyguard.locked && RuntimeSettings.enabled;
    }
    public boolean departingWindowReady$app_githubDebug(long ticket) { return normalWindowReady; }
    public void attachAccessibilityOverlayToDisplay(int display,SurfaceControl layer) {
        boolean emptyHiddenParent = !layer.visible && layer.width==0 && layer.height==0 && layer.posted==null;
        if ((display!=1 && display!=0) || (attached!=layer && layer.alpha!=0f && !emptyHiddenParent))
            throw new AssertionError("new layer must attach hidden on a built-in display");
        if (emptyHiddenParent) displayParents[display]=layer;
        attachCalls++;
        attachedDisplay=display;
        attached=layer;
    }
}
