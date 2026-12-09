package android.os;
public class Parcel {
 private Object saved;
 public static Parcel obtain(){return new Parcel();}
 public void writeTypedObject(Object value,int flags){saved=value;}
 public void setDataPosition(int n){}
 @SuppressWarnings("unchecked") public <T> T readTypedObject(Object creator){return (T)saved;}
 public void recycle(){saved=null;}
}
