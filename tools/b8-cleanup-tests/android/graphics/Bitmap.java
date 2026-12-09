package android.graphics;
import android.hardware.HardwareBuffer;
public class Bitmap {
 public enum Config { ARGB_8888 }
 public static int pixel=0xff667788;
 public static Bitmap wrapHardwareBuffer(HardwareBuffer buffer,ColorSpace space){return new Bitmap();}
 public static Bitmap createScaledBitmap(Bitmap bitmap,int w,int h,boolean filter){return new Bitmap();}
 public Bitmap copy(Config format,boolean mutable){return new Bitmap();}
 public void getPixels(int[] dest,int offset,int stride,int x,int y,int w,int h){java.util.Arrays.fill(dest,pixel);}
 public void recycle(){}
}
