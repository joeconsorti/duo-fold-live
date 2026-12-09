package android.hardware.display;
import android.view.Display;
public class DisplayManager {
 public final Display display=new Display(),peer=new Display();
 public DisplayManager(){peer.id=1;peer.width=2448;peer.height=1848;}
 public Display getDisplay(int id){return id==0?display:peer;}
 public Display[] getDisplays(){return new Display[]{display,peer};}
 public interface DisplayListener {void onDisplayAdded(int id);void onDisplayRemoved(int id);void onDisplayChanged(int id);}
 public void registerDisplayListener(DisplayListener listener,android.os.Handler handler){}
 public void unregisterDisplayListener(DisplayListener listener){}
}
