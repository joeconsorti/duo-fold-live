package android.content;
public class Context {
 public Context getApplicationContext(){return this;}
 public final android.hardware.display.DisplayManager displays=new android.hardware.display.DisplayManager();
 public final android.os.PowerManager power=new android.os.PowerManager();
 public final android.app.KeyguardManager keyguard=new android.app.KeyguardManager();
 public Object getSystemService(Class<?> type){return type==android.os.PowerManager.class?power:type==android.app.KeyguardManager.class?keyguard:displays;}
 public int contentRate=120;
 public SharedPreferences getSharedPreferences(String name,int mode){return (key,fallback)->"content_fps".equals(key)?contentRate:fallback;}
}
