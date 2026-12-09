package org.duofold.live;

import android.content.Context;
import android.graphics.Canvas;
import kotlin.jvm.internal.DefaultConstructorMarker;

class LiveAngles {
    static boolean effectAllowed=true, isFresh=true;
    static float angle;
    static boolean poseAvailable() { return isFresh; }
    static boolean fresh() { return isFresh; }
    static boolean liveV2InProgress() { return true; }
    static float currentAngle() { return angle; }
    static void handoffReady() {}
}

// Use the real window, source owner, physical mapping and smoothing. Recording
// shader calls verifies cadence and pose delivery without claiming GPU timing.
class FrostSurface extends android.view.View {
    static int draws;
    static boolean failDraw;
    static final java.util.List<Float> poses=new java.util.ArrayList<>();
    FrostSurface(Context context,boolean preview,boolean reflected,boolean standard,
                 boolean home,boolean workspace,android.graphics.RuntimeShader shader,boolean prepared,
                 int mask,DefaultConstructorMarker marker) {
        super(context);
    }
    static void configureStandardSnapshot$default(FrostSurface target,GlassFrame source,float raw,float visual,
            boolean inner,int rotation,boolean earlyClosingSource,float restAngle,int mask,Object marker) {
        // The standalone V2 window uses the ordinary curve. Only the coordinated
        // physical source can opt in to the calibrated early closing pose.
        if ((mask & 32) != 0) earlyClosingSource=false;
        if ((mask & 64) != 0) restAngle=180f;
        if (earlyClosingSource || restAngle!=180f) throw new AssertionError("standalone departure curve changed");
        poses.add(visual);
    }
    boolean drawTransferPreview(Canvas canvas,GlassFrame frame) {
        canvas.drawBitmap(frame.getBitmap(),null,new android.graphics.Rect(0,0,canvas.getWidth(),canvas.getHeight()),null);
        return !failDraw;
    }
    boolean drawOverOutgoingImage(Canvas canvas) {
        if(canvas.drawn==null)throw new AssertionError("shader requires the same-panel backdrop");
        draws++;
        return !failDraw;
    }
    static final java.util.List<Float> shades=new java.util.ArrayList<>();
    void drawOutgoingShade(Canvas canvas,float raw,float visual,boolean inner,int rotation){shades.add(visual);}
    void drawEmbedded(Canvas canvas) { throw new AssertionError("early route must avoid an offscreen layer"); }
    void releaseEmbedded() {}
}
