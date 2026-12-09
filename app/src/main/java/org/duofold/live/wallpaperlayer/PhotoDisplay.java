package org.duofold.live.wallpaperlayer;

import android.view.Display;
import java.lang.reflect.Method;

/** Reuse the framework accessors across geometry polls and album lookups. */
final class PhotoDisplay {
    private static volatile Method physicalId, layerStack;

    static String physical(Display display) throws ReflectiveOperationException {
        Method method = physicalId;
        if (method == null) physicalId = method = Display.class.getMethod("getUniqueId");
        return (String) method.invoke(display);
    }

    static int stack(Display display) throws ReflectiveOperationException {
        Method method = layerStack;
        if (method == null) layerStack = method = Display.class.getMethod("getLayerStack");
        return (Integer) method.invoke(display);
    }
}
