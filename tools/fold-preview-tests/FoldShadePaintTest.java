package org.duofold.live;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import java.util.List;

/** Exercise the primary fallback painter without providing any captured image. */
public final class FoldShadePaintTest {
    private static int checks;
    private static void check(boolean ok,String message) {
        checks++;
        if(!ok)throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Canvas canvas=new Canvas(new Bitmap(10,10));
        Paint paint=new Paint();
        int width=1248,height=1972;
        for (boolean inner:new boolean[]{false,true}) {
            for (int rotation=0;rotation<4;rotation++) {
                Canvas.draws.clear();
                boolean drawn=FoldShadePaintKt.drawFoldShade(canvas,paint,width,height,inner,rotation,.5f,.5f);
                check(drawn && Canvas.draws.equals(List.of("tint")),"submit a shade without drawing a screenshot");
                LinearGradient gradient=(LinearGradient)paint.getShader();
                boolean vertical=(rotation%2)==1;
                check(gradient.endX==(vertical?0:width) && gradient.endY==(vertical?height:0),"native shade rotates with the panel");
                boolean reverse=rotation==1 || rotation==2;
                int shaded=inner!=reverse?0:64;
                check(Color.alpha(gradient.stops[shaded])==127 && gradient.stops[64-shaded]==0,
                      "shade uses the selected intensity and leaves the opposite edge clear");
                check((Color.alpha(gradient.stops[32])==0)==inner,"inner shade leaves its clean half visible");
            }
        }
        for(float progress:new float[]{0f,.001f,Float.NaN}) {
            Canvas.draws.clear();
            check(!FoldShadePaintKt.drawFoldShade(canvas,paint,width,height,false,0,progress,.5f)
                  && Canvas.draws.isEmpty(),"a clear or unavailable pose produces no startup shade");
        }
        System.out.println("FoldShadePaintTest: "+checks+" native fold shade submissions, rotations, clear edges and zero-alpha checks passed");
    }
}
