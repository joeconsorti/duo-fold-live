package org.duofold.live;
import android.content.Context;
import android.view.*;
import kotlin.jvm.internal.DefaultConstructorMarker;
class CoverBridge {
 public static final CoverBridge INSTANCE=new CoverBridge();
 public String identity(Display display){return PanelIdentity.identity(display);}
 public void size(Display display,android.graphics.Point size){display.getRealSize(size);}
}
class HandoffStartupTrace {
 public static final HandoffStartupTrace INSTANCE=new HandoffStartupTrace();
 public static void event$default(HandoffStartupTrace self,String name,String detail,boolean throttle,int id,int mask,Object marker){}
}
class FrostSurface extends View {
 boolean standby,inner;int configurations,hides;GlassFrame frame;
 FrostSurface(Context context,boolean preview,boolean reflected,boolean standard,boolean home,boolean workspace,
              android.graphics.RuntimeShader shader,boolean prepared,int mask,DefaultConstructorMarker marker){super(context);}
 public void setPreparedStandby(boolean value){standby=value;}
 public SurfaceHolder getHolder(){return ()->new Surface();}
 public void hidePreparedGlass(){hides++;setAlpha(0);}
 public static void configure$default(FrostSurface self,GlassFrame frame,float amount,float intensity,boolean inner,int rotation,
                                      boolean frozen,float angle,boolean opaque,int diagnostic,int mask,Object marker){
  self.configurations++;self.inner=inner;self.frame=frame;
 }
}
class DuoShadeCurve {public static final DuoShadeCurve INSTANCE=new DuoShadeCurve();public float progress(float angle,boolean inner,float threshold){return .5f;}}
class LivePanelGeometry {public static int[] resolve(int w,int h,int r,int x,int y){return new int[]{w,h};}}
