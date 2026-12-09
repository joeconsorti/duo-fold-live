package android.graphics;

public class RenderNode {
    final RecordingCanvas canvas = new RecordingCanvas();
    public RenderNode(String name) {}
    public boolean setPosition(int a, int b, int c, int d) { return true; }
    public RecordingCanvas beginRecording() { return canvas; }
    public void endRecording() {}
    public void discardDisplayList() {}
}
