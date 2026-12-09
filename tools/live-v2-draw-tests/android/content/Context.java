package android.content;

public class Context {
    public final android.hardware.display.DisplayManager displays = new android.hardware.display.DisplayManager();
    public final android.os.PowerManager power = new android.os.PowerManager();
    public final android.app.KeyguardManager keyguard = new android.app.KeyguardManager();
    public final android.view.WindowManager.Manager windows = new android.view.WindowManager.Manager(this);
    public android.view.Display display;
    public Context getApplicationContext() { return this; }
    public Context createDisplayContext(android.view.Display selected) { display = selected; return this; }
    public Context createWindowContext(int type, android.os.Bundle options) { return this; }
    public Object getSystemService(Class<?> type) {
        if (type == android.os.PowerManager.class) return power;
        if (type == android.app.KeyguardManager.class) return keyguard;
        if (type == android.view.WindowManager.class) return windows;
        return displays;
    }
    public SharedPreferences getSharedPreferences(String name, int mode) { return (key, fallback) -> fallback; }
}
