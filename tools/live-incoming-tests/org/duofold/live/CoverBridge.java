package org.duofold.live;

import android.graphics.Point;
import android.view.Display;

public class CoverBridge {
    public static final CoverBridge INSTANCE = new CoverBridge();
    public void size(Display display, Point size) { display.getRealSize(size); }
}
