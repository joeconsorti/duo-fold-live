package org.duofold.live.wallpaperlayer;
import android.graphics.Bitmap;
import android.hardware.HardwareBuffer;
import java.util.WeakHashMap;
import java.lang.ref.WeakReference;

/** Each album asset or layer owns one lease on the same immutable pixels. */
final class PhotoBuffer implements AutoCloseable {
 private static final WeakHashMap<Bitmap,WeakReference<PhotoBuffer>> cache=new WeakHashMap<>();
 final Bitmap hardware;
 final HardwareBuffer buffer;
 private int owners;
 private PhotoBuffer(Bitmap source){
  hardware=source.copy(Bitmap.Config.HARDWARE,false);
  if(hardware==null)throw new IllegalStateException("Hardware photo conversion failed");
  buffer=hardware.getHardwareBuffer();
  if(buffer==null)throw new IllegalStateException("Hardware photo buffer unavailable");
 }
 static synchronized PhotoBuffer acquire(Bitmap source){
  WeakReference<PhotoBuffer> ref=cache.get(source);
  PhotoBuffer pixels=ref==null?null:ref.get();
  if(pixels==null||pixels.owners==0){
   pixels=new PhotoBuffer(source);
   cache.put(source,new WeakReference<>(pixels));
  }
  pixels.owners++;
  return pixels;
 }
 public void close(){
  synchronized(PhotoBuffer.class){
   if(--owners==0)buffer.close();
  }
 }
}
