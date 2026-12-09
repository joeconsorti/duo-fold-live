package org.duofold.live;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.provider.Settings;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ServiceController;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class RunningNoticeTest {
 private Application app;

 @Before public void configure() {
  app=RuntimeEnvironment.getApplication();
  RuntimeConsent.accept(app,"accessibility");
  RuntimeConsent.accept(app,"screen");
  app.getSharedPreferences("standalone",0).edit().putBoolean("enabled",true)
      .putBoolean("custom_wallpaper_enabled",true).commit();
 }
 private void enableSystemOverlay(boolean enabled) {
  Settings.Secure.putString(app.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
      enabled?new ComponentName(app,StandaloneService.class).flattenToShortString():"");
 }
 private static final class Requests extends ContextWrapper {
  int starts,binds,unbinds;
  boolean accepts=true;
  ServiceConnection last;
  Requests(Context c){super(c);}
  @Override public ComponentName startForegroundService(Intent intent){starts++;return intent.getComponent();}
  @Override public boolean bindService(Intent intent,ServiceConnection connection,int flags){
   assertEquals(Context.BIND_AUTO_CREATE,flags);last=connection;binds++;return accepts;
  }
  @Override public void unbindService(ServiceConnection connection){unbinds++;}
 }
 @Test public void systemRebindAfterUpdateOrBootWaitsWithoutAnOngoingNotification() {
  Requests context=new Requests(app);
  enableSystemOverlay(true);
  NotificationManager nm=app.getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("fold_live","Prior status",NotificationManager.IMPORTANCE_LOW));
  nm.notify(112,new Notification.Builder(app,"fold_live").setSmallIcon(android.R.drawable.ic_dialog_info).build());
  FoldBackgroundService.refresh(context);
  assertNull(shadowOf(nm).getNotification(112));
  assertEquals(0,context.starts);
  FoldBackgroundService.Binding binding=new FoldBackgroundService.Binding();
  binding.sync(context,true);
  binding.sync(context,true);
  assertEquals(1,context.binds);
  assertEquals(0,context.starts);
  binding.sync(context,false);
  binding.sync(context,false);
  assertEquals(1,context.unbinds);
 }
 @Test public void failedBindRecoversAndRapidRetoggleRejectsTheOldCallback(){
  Requests context=new Requests(app);
  FoldBackgroundService.Binding binding=new FoldBackgroundService.Binding();
  context.accepts=false;
  binding.sync(context,true);
  assertEquals(1,context.binds);
  context.accepts=true;
  shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(500));
  assertEquals(2,context.binds);
  ServiceConnection prior=context.last;
  ComponentName service=new ComponentName(app,FoldBackgroundService.class);
  prior.onServiceConnected(service,new android.os.Binder());
  prior.onBindingDied(service);
  binding.sync(context,false);
  binding.sync(context,true);
  assertEquals(3,context.binds);
  prior.onBindingDied(service);
  shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(2));
  assertEquals(3,context.binds);
  assertEquals(0,context.starts);
  binding.sync(context,false);
 }
 @Test public void bindingClearsPriorStatusAndLeavesOtherNotificationsAlone() {
  enableSystemOverlay(true);
  NotificationManager nm=app.getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("fold_live","Old status",NotificationManager.IMPORTANCE_LOW));
  Notification old=new Notification.Builder(app,"fold_live").setContentTitle("Old status").setSmallIcon(android.R.drawable.ic_dialog_info).build();
  nm.notify(112,old);
  nm.notify(220,old);
  ServiceController<FoldBackgroundService> controller=Robolectric.buildService(FoldBackgroundService.class).create();
  try {
   FoldBackgroundService service=controller.get();
   assertNotNull(service.onBind(new Intent(app,FoldBackgroundService.class)));
   service.onTaskRemoved(new Intent(app,MainActivity.class));
   assertTrue(org.robolectric.util.ReflectionHelpers.<Boolean>getField(service,"running"));
   assertNull(shadowOf(service).getLastForegroundNotification());
   assertNull(shadowOf(nm).getNotification(112));
   assertNotNull(shadowOf(nm).getNotification(220));
   assertEquals(Service.START_NOT_STICKY,service.onStartCommand(null,0,1));
   assertNull(shadowOf(service).getLastForegroundNotification());
  } finally {controller.destroy();}
 }
 @Test public void independentWallpaperPromotesAndHandsOffToTheReconnectedOverlay() {
  enableSystemOverlay(false);
  Requests context=new Requests(app);
  FoldBackgroundService.refresh(context);
  assertEquals(1,context.starts);
  ServiceController<FoldBackgroundService> controller=Robolectric.buildService(FoldBackgroundService.class).create();
  try {
   FoldBackgroundService service=controller.get();
   Intent intent=new Intent(app,FoldBackgroundService.class);
   assertEquals(Service.START_STICKY,service.onStartCommand(intent,0,1));
   assertTrue(shadowOf(service).isLastForegroundNotificationAttached());
   enableSystemOverlay(true);
   service.onBind(intent);
   assertTrue(shadowOf(service).isForegroundStopped());
   assertNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(112));
   assertTrue(service.onUnbind(intent));
   service.onRebind(intent);
   assertNull(shadowOf(app.getSystemService(NotificationManager.class)).getNotification(112));
  } finally {controller.destroy();}
 }
}
