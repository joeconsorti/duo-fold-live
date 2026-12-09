package org.duofold.live;
import android.graphics.Point;
import android.view.Display;
public class PanelIdentity {
 public static String identity(Display d){return d.physical;}
 static String identity(Display d,Point size){return identity(d);}
 public static boolean committedOn(Display d){return d.committed==2;}
}
