package android.content;
public interface SharedPreferences {
    int getInt(String key, int fallback);
    default float getFloat(String key, float fallback) { return fallback; }
}
