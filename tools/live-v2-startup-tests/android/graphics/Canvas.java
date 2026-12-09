package android.graphics;

public class Canvas {
    private final int width, height;
    public Bitmap drawn;
    public Rect placement;
    public Canvas() { this(0,0); }
    public Canvas(int width, int height) { this.width = width; this.height = height; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public void drawColor(int color, PorterDuff.Mode mode) {
        if (mode == PorterDuff.Mode.CLEAR) { drawn = null; placement = null; }
    }
    public void drawBitmap(Bitmap image, Rect source, Rect dest, Paint paint) { drawn = image; placement = dest; }
}
