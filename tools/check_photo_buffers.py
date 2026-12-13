"""Replay retained photo lifetimes with counted fake hardware handles."""
from pathlib import Path
import subprocess,tempfile

source=Path(__file__).resolve().parents[1]/'app/src/main/java/org/duofold/live/wallpaperlayer/PhotoBuffer.java'
with tempfile.TemporaryDirectory() as tmp:
    root=Path(tmp)
    (root/'HardwareBuffer.java').write_text("""
package android.hardware;
public class HardwareBuffer {
    public boolean closed;
    public void close(){if(closed) throw new AssertionError("double release"); closed=true;}
}
""")
    (root/'Bitmap.java').write_text("""
package android.graphics;
import android.hardware.HardwareBuffer;
public class Bitmap {
    public enum Config { HARDWARE }
    public static int copies;
    public Bitmap copy(Config c,boolean mutable){copies++;return new Bitmap();}
    public HardwareBuffer getHardwareBuffer(){return new HardwareBuffer();}
}
""")
    (root/'PhotoTest.java').write_text("""
package org.duofold.live.wallpaperlayer;
import android.graphics.Bitmap;
public final class PhotoTest {
 public static void main(String[] args){
  for(int n=0;n<100;n++){
   Bitmap original=new Bitmap();
   PhotoBuffer nativeLayer=PhotoBuffer.acquire(original);
   PhotoBuffer home=PhotoBuffer.acquire(original);
   PhotoBuffer album=PhotoBuffer.acquire(original);
   assert nativeLayer==home&&home==album&&Bitmap.copies==3*n+1;
   PhotoBuffer inner=PhotoBuffer.acquire(new Bitmap());
   assert inner!=album;
   home.close();album.close();
   assert !nativeLayer.buffer.closed;
   nativeLayer.close();
   assert nativeLayer.buffer.closed&&!inner.buffer.closed;
   PhotoBuffer reattach=PhotoBuffer.acquire(original);
   assert reattach!=nativeLayer&&!reattach.buffer.closed;
   reattach.close();inner.close();
   assert inner.buffer.closed&&reattach.buffer.closed;
  }
  System.out.println("100 photo buffer sharing, replacement and complete release cycles passed (fake hardware).");
 }
}
""")
    subprocess.run(['javac','-d',tmp,str(source),*map(str,root.glob('*.java'))],check=True)
    subprocess.run(['java','-ea','-cp',tmp,'org.duofold.live.wallpaperlayer.PhotoTest'],check=True)
