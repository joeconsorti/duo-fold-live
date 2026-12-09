package org.duofold.live;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.SystemClock;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

/** Compare opaque outgoing app pixels near the mechanical endpoints on SDK 35 native Skia. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class EndpointSourcePixelsTest {
    private static class ShaderCanvas extends Canvas {
        ShaderCanvas(Bitmap output) { super(output); }
        @Override public boolean isHardwareAccelerated() { return true; }
    }

    @Test public void sourceMovesBeforeOrdinaryHandoffAndRejoinsTheSamePixels() throws Exception {
        Application app = RuntimeEnvironment.getApplication();
        Field raw = LiveAngles.class.getDeclaredField("angle");
        Field last = LiveAngles.class.getDeclaredField("last");
        raw.setAccessible(true);
        last.setAccessible(true);
        float savedRaw = raw.getFloat(null);
        long savedLast = last.getLong(null);
        try {
            for (boolean inner : new boolean[]{true, false}) {
                for (int rotation = 0; rotation < 4; rotation++) {
                    int shortSide = inner ? 521 : 269;
                    int width = rotation % 2 == 0 ? shortSide : 457;
                    int height = rotation % 2 == 0 ? 457 : shortSide;
                    int[] pattern = new int[width * height];
                    for (int i = 0; i < pattern.length; i++) {
                        int x = i % width, y = i / width;
                        pattern[i] = Color.rgb((13*x + 2*y + 31) % 256, (3*y + 17*x) % 256,
                                (x/9 + y/11) % 2 == 0 ? 51 : 237);
                    }
                    Bitmap image = Bitmap.createBitmap(pattern, width, height, Bitmap.Config.ARGB_8888);
                    Bitmap output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    FrostSurface painter = new FrostSurface(app, false, false, true, false, false, null, false);
                    painter.layout(0, 0, width, height);
                    GlassFrame frame = new GlassFrame(image, width, height, SystemClock.elapsedRealtime(),
                            Collections.emptyList(), "local:12345", 0, rotation, "", -1, null,
                            null, Collections.emptyList(), 0, false, 1f);
                    try {
                        float rest = inner ? 180 : 0;
                        int[] endpoint = pixels(painter, frame, output, rest, inner, rotation, false, raw, last);
                        if (inner) {
                            // A renderer still using the ordinary 172-degree curve looks stationary here.
                            assertArrayEquals(endpoint, pixels(painter, frame, output, 178, true, rotation, false, raw, last));
                        }
                        int[] first = pixels(painter, frame, output, inner ? 178 : 2, inner, rotation, inner, raw, last);
                        assertFalse("unchanged first outgoing image, inner=" + inner + " rotation=" + rotation,
                                Arrays.equals(endpoint, first));
                        int[] next = pixels(painter, frame, output, inner ? 176 : 4, inner, rotation, inner, raw, last);
                        assertFalse(Arrays.equals(first, next));
                        for (float shared : inner ? new float[]{164, 140, 100} : new float[]{10, 40}) {
                            assertArrayEquals(pixels(painter, frame, output, shared, inner, rotation, false, raw, last),
                                    pixels(painter, frame, output, shared, inner, rotation, inner, raw, last));
                        }
                        assertArrayEquals(endpoint, pixels(painter, frame, output, rest, inner, rotation, inner, raw, last));
                        if (inner) {
                            assertArrayEquals(endpoint, pixels(painter, frame, output, 178, true, rotation, true, raw, last, 178));
                            assertFalse(Arrays.equals(endpoint, pixels(painter, frame, output, 176, true, rotation, true, raw, last, 178)));
                            assertArrayEquals(pixels(painter, frame, output, 166, true, rotation, false, raw, last),
                                    pixels(painter, frame, output, 166, true, rotation, true, raw, last, 178));
                        }
                    } finally {
                        painter.releaseEmbedded();
                        output.recycle();
                        image.recycle();
                    }
                }
            }
        } finally {
            raw.setFloat(null, savedRaw);
            last.setLong(null, savedLast);
        }
    }

    private static int[] pixels(FrostSurface painter, GlassFrame frame, Bitmap output, float degrees,
                                boolean inner, int rotation, boolean earlyClose, Field raw, Field last) throws Exception {
        return pixels(painter, frame, output, degrees, inner, rotation, earlyClose, raw, last, 180);
    }

    private static int[] pixels(FrostSurface painter, GlassFrame frame, Bitmap output, float degrees,
                                boolean inner, int rotation, boolean earlyClose, Field raw, Field last, float departure) throws Exception {
        raw.setFloat(null, degrees);
        last.setLong(null, SystemClock.elapsedRealtime());
        painter.configureStandardSnapshot(frame, degrees, degrees, inner, rotation, earlyClose, departure);
        output.eraseColor(Color.TRANSPARENT);
        assertTrue(painter.drawComposite(new ShaderCanvas(output), frame, FoldFrameStyle.STANDARD, false, false));
        int w = output.getWidth(), h = output.getHeight();
        int[] result = new int[w * h];
        output.getPixels(result, 0, w, 0, 0, w, h);
        return result;
    }
}
