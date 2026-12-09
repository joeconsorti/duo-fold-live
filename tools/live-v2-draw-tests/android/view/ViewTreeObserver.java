package android.view;
public class ViewTreeObserver {
    public final java.util.List<Runnable> commits=new java.util.ArrayList<>();
    public void registerFrameCommitCallback(Runnable callback) { commits.add(callback); }
    public void commit() {
        java.util.List<Runnable> delivered=new java.util.ArrayList<>(commits);
        commits.clear();
        delivered.forEach(Runnable::run);
    }
}
