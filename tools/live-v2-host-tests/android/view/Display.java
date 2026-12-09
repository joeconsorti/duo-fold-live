package android.view;
public class Display {
 public static final int STATE_OFF=1,STATE_ON=2;
 public int width=1248,height=1972,rotation=0,state=2,id=0,committed=2;
 public String physical="local:cover";
 public int getState(){return state;} public int getRotation(){return rotation;} public int getDisplayId(){return id;}
 public void getRealSize(android.graphics.Point size){size.set(width,height);}
 public Mode getMode(){return new Mode(width,height);}
 public static class Mode {final int w,h;Mode(int w,int h){this.w=w;this.h=h;} public int getPhysicalWidth(){return w;} public int getPhysicalHeight(){return h;}}
}
