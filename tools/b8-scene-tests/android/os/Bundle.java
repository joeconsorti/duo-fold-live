package android.os;
import java.util.HashMap;
import java.util.Map;
public class Bundle {
 private final Map<String,Object> entries=new HashMap<>();
 public void putString(String k,String v){entries.put(k,v);}
 public void putInt(String k,int v){entries.put(k,v);}
 public void putParcelable(String k,Object v){entries.put(k,v);}
 public void putBundle(String k,Bundle v){entries.put(k,v);}
 public Bundle getBundle(String k){return (Bundle)entries.get(k);}
 public Object get(String k){return entries.get(k);}
}
