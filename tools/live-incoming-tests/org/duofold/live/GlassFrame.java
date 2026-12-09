package org.duofold.live;
import android.graphics.Bitmap;import java.util.*;
public class GlassFrame {
 private final String physical;private final int width,height,rotation;private final long stamp;
 private final Bitmap bitmap=new Bitmap();
 private final List<Bitmap> levels;
 public GlassFrame(String p,int w,int h,int r,long s){this(p,w,h,r,s,false);}
 public GlassFrame(String p,int w,int h,int r,long s,boolean raw){
  physical=p;width=w;height=h;rotation=r;stamp=s;bitmap.width=w;bitmap.height=h;
  levels=raw?Collections.emptyList():Arrays.asList(new Bitmap(),new Bitmap());
 }
 public int getDisplayId(){return 0;}
 public String getPhysicalId(){return physical;}public int getWidth(){return width;}public int getHeight(){return height;}public int getRotation(){return rotation;}public long getStamp(){return stamp;}
 public Boolean same;
 public Boolean getSameAsPreviousCapture(){return same;}
 public Bitmap getBitmap(){return bitmap;}public List<Bitmap> getLevels(){return levels;}
}
