package android.os;
public final class IPowerManager {
 public boolean isInteractive(){return true;} public int getLastSleepReason(){return 4;}
 public static final class Stub {public static IPowerManager asInterface(IBinder b){return new IPowerManager();}}
}
