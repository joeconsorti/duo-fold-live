package android.os;import java.util.*;public class Bundle {
 public final Map<String,Object> values=new HashMap<>();
 public void putInt(String k,int v){values.put(k,v);}public int getInt(String k){return getInt(k,0);}public int getInt(String k,int d){return (int)values.getOrDefault(k,d);}
 public void putLong(String k,long v){values.put(k,v);}public long getLong(String k){return getLong(k,0L);}
 public long getLong(String k,long fallback){return (long)values.getOrDefault(k,fallback);}
 public void putFloat(String k,float v){values.put(k,v);}public float getFloat(String k){return getFloat(k,0);}public float getFloat(String k,float d){return (float)values.getOrDefault(k,d);}
 public void putBoolean(String k,boolean v){values.put(k,v);}public boolean getBoolean(String k){return getBoolean(k,false);}public boolean getBoolean(String k,boolean d){return (boolean)values.getOrDefault(k,d);}
 public void putString(String k,String v){values.put(k,v);}public String getString(String k){return (String)values.get(k);}public String getString(String k,String d){return (String)values.getOrDefault(k,d);}
 public void putBundle(String k,Bundle v){values.put(k,v);}public Bundle getBundle(String k){return (Bundle)values.get(k);}
 public void putIntArray(String k,int[] v){values.put(k,v);}public int[] getIntArray(String k){return (int[])values.get(k);}
}
