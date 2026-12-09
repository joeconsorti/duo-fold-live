package org.duofold.live.experimental.b8;

import android.graphics.Rect;
import android.view.SurfaceControl;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Sample the commands emitted by the real idle cover over an independently visible
 * wallpaper, a task, and system bars. These tiny odd-sized panels allow exhaustive sampling. */
final class IdlePanelPixels {
 private static final int BLACK=0xff000000, WALLPAPER_Z=1, TASK_Z=5000, BAR_Z=200000;
 private static int samples;

 static void checkBoth(int blackPanel,String stage) {
  for(int physical=1;physical<=2;physical++){
   int slot=physical==LiveB8Power.panel?0:1;
   LiveB8Power.Info info=(LiveB8Power.Info)new LiveB8Power().info(slot);
   int stack=LiveB8Power.number(info,"layerStack");
   List<SurfaceControl> surfaces=new ArrayList<>();
   for(SurfaceControl layer:SurfaceControl.all)
    if(layer.parent==null&&layer.visible&&!layer.released&&layer.stack==stack&&layer.colorLayer)
     surfaces.add(layer);
   surfaces.sort(Comparator.comparingInt(s->s.layer));
   for(int row=0;row<info.h;row++)for(int x=0;x<info.w;x++){
    int y=(row+1)%info.h;
    boolean bar=y==0||y==info.h-1;
    boolean task=x>info.w/3&&x<info.w*2/3&&y>info.h/3&&y<info.h*2/3;
    int nativeZ=bar?BAR_Z:task?TASK_Z:WALLPAPER_Z;
    int nativeColor=bar?0xffeeeeee:task?0xff3399cc:(x+y+physical)%2==0?0xffba55ab:0xff35aa7c;
    int color=nativeColor;
    for(SurfaceControl layer:surfaces){
     Rect crop=layer.crop;
     if(layer.layer<nativeZ||layer.color==null||layer.alpha<=0||
         crop!=null&&(x<crop.left||x>=crop.right||y<crop.top||y>=crop.bottom))continue;
     color=0xff000000
        |blend(color>>16,layer.color[0],layer.alpha)<<16
        |blend(color>>8,layer.color[1],layer.alpha)<<8
        |blend(color,layer.color[2],layer.alpha);
    }
    int expected=blackPanel==physical?BLACK:nativeColor;
    samples++;
    if(color!=expected)
     throw new AssertionError(stage+" physical="+physical+" slot="+slot+" pixel=("+x+","+y+
         ") expected="+Integer.toHexString(expected)+" actual="+Integer.toHexString(color));
   }
  }
 }

 static int samples(){return samples;}

 private static int blend(int nativeChannel,float overlay,float alpha){
  return Math.round((nativeChannel&255)*(1-alpha)+255*overlay*alpha);
 }
 private IdlePanelPixels(){}
}
