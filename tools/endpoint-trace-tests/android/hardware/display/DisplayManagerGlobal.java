package android.hardware.display;
public final class DisplayManagerGlobal {
 public static final class Info {
  public String uniqueId;public int state=2,logicalWidth,logicalHeight;
  Info(String id,int w,int h){uniqueId=id;logicalWidth=w;logicalHeight=h;}
 }
 public static final DisplayManagerGlobal instance=new DisplayManagerGlobal();
 public static Info[] panels; public static Runnable duringRead;
 public static void reset(){panels=new Info[]{new Info("inner",2448,1848),new Info("cover",1248,1972)};duringRead=null;}
 public static DisplayManagerGlobal getInstance(){return instance;}
 public Object getDisplayInfo(int id){if(duringRead!=null){Runnable r=duringRead;duringRead=null;r.run();}return panels[id];}
 public static void remap(){Info p=panels[0];panels[0]=panels[1];panels[1]=p;}
}
