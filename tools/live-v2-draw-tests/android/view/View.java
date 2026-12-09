package android.view;

import android.content.Context;
import android.graphics.Canvas;

public class View {
    public static final int IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS = 4;
    private final Context context;
    public boolean attached, dirty, nextFrame;
    public int width, height;
    private int measuredWidth, measuredHeight;
    private float alpha=1f;
    public float getAlpha(){return alpha;}
    public void setAlpha(float value){alpha=value;}
    public int getMeasuredWidth(){return measuredWidth;}
    public int getMeasuredHeight(){return measuredHeight;}
    public int layoutRequests;
    public void requestLayout(){layoutRequests++;}
    protected void setMeasuredDimension(int w,int h){measuredWidth=w;measuredHeight=h;}
    public void measure(int w,int h){onMeasure(w,h);}
    protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),MeasureSpec.getSize(h));}
    protected void onLayout(boolean changed,int l,int t,int r,int b){}
    public static class MeasureSpec {
        public static final int EXACTLY=0x40000000;
        public static int makeMeasureSpec(int size,int mode){return size|mode;}
        public static int getSize(int spec){return spec&0x3fffffff;}
    }
    private final ViewTreeObserver observer = new ViewTreeObserver();
    public View(Context context) { this.context=context; }
    public Context getContext() { return context; }
    public Display getDisplay() { return context.display; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public boolean isAttachedToWindow() { return attached; }
    public boolean isHardwareAccelerated() { return true; }
    public ViewParent getParent() { return attached ? context.windows : null; }
    public ViewTreeObserver getViewTreeObserver() { return observer; }
    public AttachedSurfaceControl getRootSurfaceControl() { return null; }
    public void setImportantForAccessibility(int value) {}
    public void invalidate() { dirty=true; }
    public void postInvalidateOnAnimation() { nextFrame=true; }
    protected void onAttachedToWindow() {}
    protected void onDetachedFromWindow() {}
    protected void onSizeChanged(int w,int h,int oldW,int oldH) {}
    protected void onDraw(Canvas canvas) {}
    public void attach() { attached=true; onAttachedToWindow(); dirty=true; }
    public void detach() { attached=false; onDetachedFromWindow(); dirty=nextFrame=false; }
    public void layout(int l,int t,int r,int b) {
        int oldW=width, oldH=height;
        width=r-l; height=b-t;
        onSizeChanged(width,height,oldW,oldH);
        onLayout(oldW!=width||oldH!=height,l,t,r,b);
    }
    // An explicit display vsync drives the production onDraw. Angle delivery
    // cannot create extra frames or run a skipped UI traversal in this double.
    public Canvas vsync() {
        if (!attached || (!dirty && !nextFrame)) return null;
        dirty=nextFrame=false;
        Canvas canvas=new Canvas(width,height);
        onDraw(canvas);
        return canvas;
    }
}
