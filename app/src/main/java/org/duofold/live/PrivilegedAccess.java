package org.duofold.live;

import android.content.*;
import android.os.*;
import com.topjohnwu.superuser.Shell;
import com.topjohnwu.superuser.ipc.RootService;
import java.util.*;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import kotlinx.coroutines.flow.MutableStateFlow;
import kotlinx.coroutines.flow.StateFlow;
import kotlinx.coroutines.flow.StateFlowKt;
import rikka.shizuku.Shizuku;

/** Opt-in root transport. Existing installs keep Shizuku until root is explicitly granted. */
public final class PrivilegedAccess {
 private static Context context;
 private static final Handler main=new Handler(Looper.getMainLooper());
 private static final java.util.concurrent.ExecutorService worker=Executors.newSingleThreadExecutor();
 private static volatile boolean granted;
 public static final class AccessState {
  public final boolean root,busy;
  public final String message;
  private AccessState(boolean root,boolean busy,String message){
   this.root=root;this.busy=busy;this.message=message;
  }
 }
 private static final MutableStateFlow<AccessState> access=StateFlowKt.MutableStateFlow(new AccessState(false,false,"Shizuku selected"));
 public static StateFlow<AccessState> state(){return access;}
 private static final Map<ServiceConnection,Intent> rootConnections=new IdentityHashMap<>();
 private static final Set<ServiceConnection> retiredRoot=Collections.newSetFromMap(new WeakHashMap<>());
 public static void init(Context c){
  context=c.getApplicationContext();
  if(context.getSharedPreferences("standalone",0).getBoolean("use_root_access",false)){
   access.setValue(new AccessState(true,false,"Checking root access"));
   requestRoot(null);
  }
 }
 public static boolean rootSelected(){return access.getValue().root;}
 public static boolean requesting(){return access.getValue().busy;}
 public static boolean pingBinder(){return rootSelected()?granted:Shizuku.pingBinder();}
 public static int checkSelfPermission(){return rootSelected()?(granted?0:-1):Shizuku.checkSelfPermission();}
 public static int getUid(){return rootSelected()?(granted?0:-1):Shizuku.getUid();}
 public static void requestRoot(Consumer<String> result){
  AccessState before=access.getValue();
  if(before.busy){if(result!=null)result.accept("Root authorization already in progress");return;}
  AccessState pending=new AccessState(before.root,true,"Waiting for your root manager’s authorization");
  access.setValue(pending);
  worker.execute(()->{
   boolean ok=false;String message;
   try{
    Shell cached=Shell.getCachedShell();if(cached!=null&&!cached.isRoot())cached.close();
    Shell shell=Shell.getShell();ok=shell.isRoot();
    message=ok?"Root authorized — Shizuku is not required":"Root access unavailable or denied; current connection choice retained";
   }catch(Exception e){message="Root authorization failed: "+e.getClass().getSimpleName();}
   final boolean accepted=ok;final String note=message;
   main.post(()->{
    if(access.getValue()!=pending){if(result!=null)result.accept(access.getValue().message);return;}
    granted=accepted;
    access.setValue(new AccessState(accepted||before.root,false,note));
    if(accepted){context.getSharedPreferences("standalone",0).edit().putBoolean("use_root_access",true).apply();reconnect();}
    if(result!=null)result.accept(note);
   });
  });
 }
 public static void useShizuku(){
  access.setValue(new AccessState(false,false,"Shizuku selected"));
  context.getSharedPreferences("standalone",0).edit().putBoolean("use_root_access",false).apply();
  reconnect();
 }
 private static void reconnect(){try{FoldBackgroundService.reconnectHelpers(context);}catch(Exception e){RecoveryLog.add("Connection choice saved; reopen Duo to reconnect");}}
 public static String report(){AccessState current=access.getValue();return "Privilege backend: "+(current.root?"Root (no Shizuku required)":"Shizuku")+"; "+current.message;}

 public static final class UserServiceArgs {
  final ComponentName component;
  final Shizuku.UserServiceArgs shizuku;
  boolean daemon;
  public UserServiceArgs(ComponentName component){this.component=component;shizuku=new Shizuku.UserServiceArgs(component);}
  public UserServiceArgs daemon(boolean value){daemon=value;shizuku.daemon(value);return this;}
  public UserServiceArgs processNameSuffix(String value){shizuku.processNameSuffix(value);return this;}
  public UserServiceArgs version(int value){shizuku.version(value);return this;}
 }
 public static void bindUserService(UserServiceArgs args,ServiceConnection callback){
  if(!rootSelected()){retiredRoot.remove(callback);Shizuku.bindUserService(args.shizuku,callback);return;}
  if(!granted)throw new IllegalStateException("Grant existing root access in Connection & setup");
  Intent intent=new Intent(context,RootHelpers.serviceFor(args.component.getClassName()));
  if(args.daemon)intent.addCategory(RootService.CATEGORY_DAEMON_MODE);
  retiredRoot.remove(callback);rootConnections.put(callback,intent);
  try{RootService.bind(intent,callback);}catch(RuntimeException e){rootConnections.remove(callback);retiredRoot.add(callback);throw e;}
 }
 public static void unbindUserService(UserServiceArgs args,ServiceConnection callback,boolean remove){
  Intent intent=rootConnections.remove(callback);
  if(intent!=null){retiredRoot.add(callback);RootService.unbind(callback);if(remove&&args.daemon)RootService.stop(intent);return;}
  // HelperBinding deliberately detaches then removes. Never send the second root
  // detach to Shizuku, even if the user changed backends during the connection.
  if(retiredRoot.contains(callback))return;
  Shizuku.unbindUserService(args.shizuku,callback,remove);
 }
 private PrivilegedAccess(){}
}
