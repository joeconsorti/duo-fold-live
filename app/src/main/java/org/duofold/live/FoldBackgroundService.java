package org.duofold.live;
import android.app.*;
import android.content.*;
import android.os.*;
import rikka.shizuku.Shizuku;
/** User-enabled lifetime independent of the settings Activity. */
public class FoldBackgroundService extends Service {
 private static final int NOTICE=112;
 private static final String CHANNEL="fold_live";
 private static FoldBackgroundService active;
 private boolean running,hosted,foreground;
 // Animation already has a system-bound accessibility host. Let that binding own
 // the hinge reader across Activity dismissal and Android process recreation.
 static final class Binding {
  private final Handler main=new Handler(Looper.getMainLooper());
  private final Runnable retry=this::bind;
  private Context owner;
  private ServiceConnection connection;
  private long retryMs=500;

  void sync(Context host,boolean wanted){
   if(!wanted){
    main.removeCallbacks(retry);
    if(owner!=null)unbind();
    owner=null;retryMs=500;return;
   }
   if(owner!=null)return;
   owner=host;bind();
  }
  private void bind(){
   if(owner==null||connection!=null)return;
   ServiceConnection next=new ServiceConnection(){
    public void onServiceConnected(ComponentName name,IBinder service){if(connection==this)retryMs=500;}
    public void onServiceDisconnected(ComponentName name){} // Android will reconnect a temporary disconnect.
    public void onBindingDied(ComponentName name){lost(this,"binding died");}
    public void onNullBinding(ComponentName name){lost(this,"empty binding");}
   };
   connection=next;
   try{
    if(owner.bindService(new Intent(owner,FoldBackgroundService.class),next,Context.BIND_AUTO_CREATE))return;
    lost(next,"service unavailable");
   }catch(RuntimeException e){lost(next,e.getClass().getSimpleName());}
  }
  private void lost(ServiceConnection failed,String reason){
   if(connection!=failed)return; // A callback from before a disable/enable cycle.
   unbind();
   RecoveryLog.add("Fold runtime "+reason+"; rebind in "+retryMs+"ms");
   main.postDelayed(retry,retryMs);retryMs=Math.min(30000,retryMs*2);
  }
  private void unbind(){
   ServiceConnection old=connection;connection=null;
   if(old!=null)try{owner.unbindService(old);}catch(IllegalArgumentException ignored){/* No registration after a failed bind. */}
  }
 }
 private final Binder localBinder=new Binder();
 private static boolean overlayConfigured(Context context){
  String services;
  try{
   services=android.provider.Settings.Secure.getString(context.getContentResolver(),android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
  }catch(SecurityException unavailable){
   android.view.accessibility.AccessibilityManager manager=context.getSystemService(android.view.accessibility.AccessibilityManager.class);
   for(android.accessibilityservice.AccessibilityServiceInfo info:manager.getEnabledAccessibilityServiceList(android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)){
    if(new ComponentName(context,StandaloneService.class).equals(ComponentName.unflattenFromString(info.getId())))return true;
   }
   return false;
  }
  if(services==null)return false;
  ComponentName overlay=new ComponentName(context,StandaloneService.class);
  for(String entry:services.split(":"))if(overlay.equals(ComponentName.unflattenFromString(entry)))return true;
  return false;
 }
 private static boolean independentWork(Context c){
  return RuntimeConsent.ready(c)&&(org.duofold.live.wallpaperlayer.WallpaperRestore.enabled(c)||FoldAwakeDefault.enabled(c));
 }
 public static void refresh(Context c){
  StandaloneService host=StandaloneService.Companion.getInstance();
  if(host!=null){host.syncFoldRuntime();return;}
  // Android can restore the Activity, application or boot receiver before it
  // reconnects the enabled overlay. Wait for onServiceConnected in that case.
  if(overlayConfigured(c)){
   c.getSystemService(NotificationManager.class).cancel(NOTICE);
   return;
  }
  if(independentWork(c))c.startForegroundService(new Intent(c,FoldBackgroundService.class));
  else c.stopService(new Intent(c,FoldBackgroundService.class));
 }
 private final Handler main=new Handler(Looper.getMainLooper());
 private boolean wanted(){return RuntimeControls.wanted(this);}
 private LiveAngles angles;
 private FoldAwakeGuard awakeGuard;
 private long asleepSince=-1,nextReaderAttempt;
 private boolean lastReachable=false;
 private final rikka.shizuku.Shizuku.OnBinderReceivedListener binderReady=()->main.post(()->{if(PrivilegedAccess.rootSelected())return;RecoveryLog.add("Shizuku Binder received");resetHelpers("Shizuku connection refreshed");kick();});
 private final rikka.shizuku.Shizuku.OnBinderDeadListener binderDead=()->main.post(()->{if(PrivilegedAccess.rootSelected())return;RecoveryLog.add("Shizuku Binder death notification");resetHelpers("Shizuku disconnected");kick();});
 private final BroadcastReceiver screen=new BroadcastReceiver(){public void onReceive(Context c,Intent i){if(DiagnosticWindow.active())ClosureDiagnostics.screen(i.getAction());RecoveryLog.add("Background received "+i.getAction());if(Intent.ACTION_SCREEN_OFF.equals(i.getAction()))clearEffect();else {nextReaderAttempt=0;FoldAwakeDefault.reconnect();}kick();}};
 private final android.database.ContentObserver foldSettingObserver=new android.database.ContentObserver(main){
  @Override public void onChange(boolean selfChange){FoldAwakeDefault.reconnect();kick();}
 };
 private final Shizuku.OnRequestPermissionResultListener permissionResult=(requestCode,grantResult)->main.post(()->{if(PrivilegedAccess.rootSelected())return;FoldAwakeDefault.reconnect();kick();});
 private void resetHelpers(String reason){
  clearEffect();
  if(angles!=null){angles.stop();angles=null;}
  HelperBinding.reset(reason);nextReaderAttempt=0;
  org.duofold.live.wallpaperlayer.WallpaperRestore.reconnect();
  FoldAwakeDefault.reconnect();InnerDecorRecovery.reconnect();
 }
 private void clearEffect(){StandaloneService service=StandaloneService.Companion.getInstance();if(service!=null)service.clearUnavailableEffect();}
 private void kick(){if(!running)return;main.removeCallbacks(supervise);main.post(supervise);}
 public static void reconnectHelpers(Context c){
  if(active!=null){active.resetHelpers("Manual helper reconnect");active.kick();}
  refresh(c);
 }
 public static String connectionReport(){
  if(PrivilegedAccess.rootSelected())return PrivilegedAccess.report()+"\n"+HelperBinding.report();
  try{return "Shizuku binder: "+(Shizuku.getBinder()==null?"absent":("alive="+Shizuku.getBinder().isBinderAlive()+", ping="+PrivilegedAccess.pingBinder()))+"; permission="+(PrivilegedAccess.pingBinder()?PrivilegedAccess.checkSelfPermission():"unavailable")+"; server="+Shizuku.getVersion()+"; UID="+Shizuku.getUid()+"\n"+HelperBinding.report();}
  catch(Exception e){return "Shizuku check: "+e.getClass().getSimpleName();}
 }
 public IBinder onBind(Intent intent){attachHost();return localBinder;}
 public void onRebind(Intent intent){attachHost();}
 public boolean onUnbind(Intent intent){hosted=false;return true;}
 private void attachHost(){
  hosted=true;
  // Transfer a running standalone wallpaper/keep-awake service to the overlay
  // without stopping its reader. A started+bound service survives stopSelf().
  if(foreground){stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;stopSelf();}
  getSystemService(NotificationManager.class).cancel(NOTICE);
  activate();
 }
 private void activate(){if(!running&&wanted()){running=true;main.post(supervise);}}
 public void onCreate(){super.onCreate();active=this;RecoveryLog.add("Background service created, PID "+android.os.Process.myPid());
  FoldAwakeDefault.persist(this);awakeGuard=new FoldAwakeGuard(this);awakeGuard.start();
  Shizuku.addBinderReceivedListenerSticky(binderReady);Shizuku.addBinderDeadListener(binderDead);Shizuku.addRequestPermissionResultListener(permissionResult);
  try{getContentResolver().registerContentObserver(android.provider.Settings.System.getUriFor("fold_lock_behavior"),false,foldSettingObserver);}catch(Exception e){RecoveryLog.add("Fold setting observer unavailable; periodic verification active");}
  IntentFilter filter=new IntentFilter();filter.addAction(Intent.ACTION_SCREEN_ON);filter.addAction(Intent.ACTION_SCREEN_OFF);filter.addAction(Intent.ACTION_USER_PRESENT);registerReceiver(screen,filter,Context.RECEIVER_NOT_EXPORTED);
 }
 private static void createNotificationChannel(Context context){
  NotificationChannel channel=new NotificationChannel(CHANNEL,"Standalone background controls",NotificationManager.IMPORTANCE_LOW);
  channel.setDescription("Wallpaper and keep-awake supervision when the accessibility overlay is turned off.");
  context.getSystemService(NotificationManager.class).createNotificationChannel(channel);
 }
 private Notification notification(){
  PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
  PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,FoldBackgroundService.class).setAction("STOP"),PendingIntent.FLAG_IMMUTABLE);
  return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_menu_compass).setContentTitle("Duo Fold Live background controls").setContentText("Standalone wallpaper or keep-awake is active").setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true).addAction(new Notification.Action.Builder(null,"Stop all",stop).build()).build();
 }
 public int onStartCommand(Intent i,int flags,int id){
  if(i!=null&&"STOP".equals(i.getAction())){
   RuntimeControls.stopAll(this);stopSelfResult(id);return START_NOT_STICKY;
  }
  boolean independent=!hosted&&!overlayConfigured(this)&&independentWork(this);
  // A real startForegroundService request has a promotion deadline, even
  // if an overlay bind or opt-out raced that request. Sticky restarts do not.
  if(independent||i!=null){
   createNotificationChannel(this);startForeground(NOTICE,notification());foreground=true;
  }
  if(!independent){
   // Android may replay an old sticky start after replacing the package.
   stopForeground(STOP_FOREGROUND_REMOVE);foreground=false;
   getSystemService(NotificationManager.class).cancel(NOTICE);
   stopSelfResult(id);return START_NOT_STICKY;
  }
  activate();
  return START_STICKY;
 }
 private final Runnable supervise=new Runnable(){public void run(){
  if(!running)return;
  if(!wanted()){refresh(FoldBackgroundService.this);stopSelf();return;}
  boolean interactive=getSystemService(PowerManager.class).isInteractive();
  long now=SystemClock.elapsedRealtime();
  if(interactive)asleepSince=-1;else if(asleepSince<0)asleepSince=now;
  if(DiagnosticWindow.active())HealthTrace.sample(FoldBackgroundService.this);
  org.duofold.live.wallpaperlayer.WallpaperRestore.tick(FoldBackgroundService.this);
  // Ignore transient screen-off during a panel handoff; suspend sustained sleep.
  if(!interactive&&now-asleepSince>=3000){
   if(angles!=null){angles.stop();angles=null;RecoveryLog.add("Reader suspended for screen-off");}
   LiveAngles.status="Screen asleep — reader suspended";
   main.postDelayed(this,30000);return;
  }
  if(RotationMigration.needed(FoldBackgroundService.this)){
   if(angles!=null){angles.stop();angles=null;}
   clearEffect();nextReaderAttempt=0;
   if(interactive&&!getSystemService(KeyguardManager.class).isKeyguardLocked())RotationMigration.tick(FoldBackgroundService.this);
   LiveAngles.status=RotationMigration.status;
   main.postDelayed(this,2000);return;
  }
  boolean foldEnabled=getSharedPreferences("standalone",0).getBoolean("enabled",false);
  try{
   if(!foldEnabled){if(angles!=null){angles.stop();angles=null;}LiveAngles.status="Fold animation disabled";}else{
   boolean reachable=PrivilegedAccess.pingBinder();
   if(reachable!=lastReachable){lastReachable=reachable;RecoveryLog.add("Privileged connection reachability="+reachable);}
   if(!reachable){
    clearEffect();
    if(angles!=null){angles.stop();angles=null;}
    LiveAngles.status=PrivilegedAccess.rootSelected()?"Root unavailable — check root authorization in Connection & setup":"Shizuku connection unavailable — check whether Shizuku says Running";
   }else if(PrivilegedAccess.checkSelfPermission()!=0){
    if(angles!=null){angles.stop();angles=null;}
    LiveAngles.status="Connection authorization needed — check Connection & setup";
   }else if(now>=nextReaderAttempt&&(angles==null||!angles.isRunning()||angles.stalled())){
    nextReaderAttempt=now+30000;
    if(angles!=null)angles.stop();
    angles=new LiveAngles(FoldBackgroundService.this);angles.start();
   }
   }
  }catch(Exception e){LiveAngles.status="Waiting for privileged access: "+e.getClass().getSimpleName();}
  FoldAwakeDefault.tick(FoldBackgroundService.this);
  InnerDecorRecovery.tick(FoldBackgroundService.this);
  SupportPrompts.tick(FoldBackgroundService.this);
  main.postDelayed(this,2000);
 }};
 public void onTaskRemoved(Intent intent){RecoveryLog.add("Settings task dismissed; background service remains running");super.onTaskRemoved(intent);}
 public void onDestroy(){active=null;if(awakeGuard!=null)awakeGuard.close();RecoveryLog.add("Background service destroyed");Shizuku.removeBinderReceivedListener(binderReady);Shizuku.removeBinderDeadListener(binderDead);Shizuku.removeRequestPermissionResultListener(permissionResult);getContentResolver().unregisterContentObserver(foldSettingObserver);try{unregisterReceiver(screen);}catch(Exception ignored){}running=false;main.removeCallbacksAndMessages(null);if(angles!=null){angles.stop();angles=null;}if(foreground)stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}
