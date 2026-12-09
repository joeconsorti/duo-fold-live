package android.content;import java.util.Map;public interface SharedPreferences {boolean getBoolean(String k,boolean d);float getFloat(String k,float d);Map<String,?> getAll();}
