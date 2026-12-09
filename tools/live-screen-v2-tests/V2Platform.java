package org.duofold.live.experimental.b8;
import android.hardware.devicestate.DeviceStateManager;
import java.io.File;
import java.util.*;
/** Test substitute for the asynchronous physical brightness observer. The live power and posture owners are real. */
public final class V2Platform {
 public static final List<String> events=new ArrayList<>();
 public static boolean pending,fail,shieldCommitted,rejectShield,sourceGlassCommitted;
 public static java.util.function.LongPredicate permission;
 public static Runnable directoryHook,primeHook;
 public static java.util.function.BooleanSupplier refreshScope;
 public static boolean rejectPrime,holdLost;
 public static void reset(){events.clear();shieldCommitted=true;sourceGlassCommitted=true;rejectShield=false;android.os.IPowerManager.interactive=true;android.view.IWindowManager.locked=false;pending=fail=false;permission=null;directoryHook=primeHook=null;refreshScope=null;rejectPrime=holdLost=false;}
}
final class LiveB8Controller {
 static File createSessionDirectory(File root,String prefix){if(V2Platform.directoryHook!=null)V2Platform.directoryHook.run();return new File(System.getProperty("java.io.tmpdir"));}
}
final class LiveB8Brightness {
 static final long HANDOFF_HOLD_MS=2000;
 private boolean closed;
 private String physical="";
 private long expires;
 LiveB8Brightness(File d){}
 void allowPhysicalWrites(java.util.function.LongPredicate allowed){V2Platform.permission=allowed;}
 void prepareLiveStartup(java.util.function.BooleanSupplier scope){if(closed)throw new AssertionError();V2Platform.refreshScope=scope;V2Platform.events.add("read startup");}
 void allowRefresh(){if(!V2Platform.events.contains("refresh allowed"))V2Platform.events.add("refresh allowed");}
 void revokeRefresh(){V2Platform.events.add("revoke refresh");}
 void preparePassiveAsync(){if(closed)throw new AssertionError();V2Platform.events.add("observe");}
 String preparationStatus(){return V2Platform.pending?"pending":V2Platform.fail?"failed":"completed";}
 boolean preparing(){return V2Platform.pending;}
 void requirePrepared(){if(closed||V2Platform.fail)throw new IllegalStateException("unavailable");}
 void beginLiveSwitch(String id){if(closed)throw new AssertionError();
  if(V2Platform.rejectPrime||!V2Platform.permission.test(101)||!V2Platform.permission.test(202))throw new IllegalStateException("priming refused");
  V2Platform.events.add("hold "+id+" before "+DeviceStateManager.current);
  physical=id;expires=android.os.SystemClock.now+HANDOFF_HOLD_MS;
  if(V2Platform.primeHook!=null)V2Platform.primeHook.run();}
 boolean holdingPair(String id){return !closed&&!V2Platform.holdLost&&id.equals(physical)&&android.os.SystemClock.now<expires;}
 boolean retainPanelTail(String id,String why,long remainingMs){V2Platform.events.add("tail "+id);return !closed;}
 String flashReport(){return "simulated";}
 void close(){closed=true;V2Platform.events.add("close");}
}

final class LiveB8Bridge {
 private boolean closed;
 LiveB8Bridge(File dir){}
 void arm(String id,java.util.function.BooleanSupplier scope,java.util.function.BooleanSupplier visible){
  if(V2Platform.rejectShield||!scope.getAsBoolean()||!visible.getAsBoolean())throw new IllegalStateException("test shield unavailable");
  V2Platform.events.add("shield "+id);
 }
 boolean ready(){return !closed&&V2Platform.shieldCommitted;}
 boolean readyForExchange(){return ready();}
 void followPhysicalStacks(){}
 void close(){closed=true;V2Platform.events.add("shield closed");}
}
