package android.view;

import android.content.Context;
import android.os.IBinder;

public class SurfaceControlViewHost {
    public static SurfaceControlViewHost last;
    public View view;
    public final Display clockDisplay;
    public boolean released;
    public final SurfacePackage pkg=new SurfacePackage();
    public SurfaceControlViewHost(Context context,Display display,IBinder token) { last=this; clockDisplay=display; }
    public void setView(View view,int width,int height) { this.view=view; view.attach(); view.layout(0,0,width,height); }
    public SurfacePackage getSurfacePackage() { return pkg; }
    public void release() { released=true; view.detach(); }
    public static final class SurfacePackage {
        public final SurfaceControl layer=new SurfaceControl();
        public boolean released;
        public SurfaceControl getSurfaceControl() { return layer; }
        public void release() { released=true; }
    }
}
