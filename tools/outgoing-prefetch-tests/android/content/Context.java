package android.content;import java.util.*;
public class Context {
 public static final Prefs prefs=new Prefs();public static final android.os.PowerManager power=new android.os.PowerManager();public static final android.app.KeyguardManager keyguard=new android.app.KeyguardManager();public static final android.hardware.display.DisplayManager displays=new android.hardware.display.DisplayManager();
 public Context getApplicationContext(){return this;}public SharedPreferences getSharedPreferences(String name,int mode){return prefs;}
 public Object getSystemService(Class<?> c){if(c==android.os.PowerManager.class)return power;if(c==android.app.KeyguardManager.class)return keyguard;return displays;}
 public static class Prefs implements SharedPreferences {public final Map<String,Object> data=new HashMap<>();public boolean getBoolean(String k,boolean d){return (boolean)data.getOrDefault(k,d);}public float getFloat(String k,float d){return (float)data.getOrDefault(k,d);}public Map<String,?> getAll(){return new HashMap<>(data);}}
}
