package android.view;
import android.content.Context;
public interface WindowManager {
    void addView(View view,ViewGroup.LayoutParams params);
    void removeViewImmediate(View view);
    void updateViewLayout(View view,ViewGroup.LayoutParams params);
    class Manager implements WindowManager,ViewParent {
        private final Context context;
        public View view;
        public Manager(Context context) { this.context=context; }
        public void addView(View view, ViewGroup.LayoutParams params) {
            this.view=view; this.requested=params;
            view.attach();
            view.layout(0,0,context.display.width,context.display.height);
        }
        public ViewGroup.LayoutParams requested;
        public void updateViewLayout(View view,ViewGroup.LayoutParams params) { requested=params; }
        public void removeViewImmediate(View view) { view.detach(); }
    }
    class LayoutParams extends ViewGroup.LayoutParams {
        public static final int TYPE_ACCESSIBILITY_OVERLAY=2032, FLAG_SECURE=8192,
            FLAG_NOT_TOUCHABLE=16, FLAG_NOT_FOCUSABLE=8, FLAG_LAYOUT_IN_SCREEN=256,
            FLAG_HARDWARE_ACCELERATED=16777216, LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS=3;
        public int flags,gravity,windowAnimations,layoutInDisplayCutoutMode;
        public float dimAmount,preferredRefreshRate;
        public LayoutParams(int w,int h,int type,int flags,int format) { super(w,h); this.flags=flags; }
        public void setFitInsetsTypes(int types) {}
        public void setTitle(CharSequence title) {}
    }
}
