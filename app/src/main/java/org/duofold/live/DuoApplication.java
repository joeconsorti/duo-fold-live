package org.duofold.live;
import android.app.Application;
import android.content.SharedPreferences;
/** Applies the release's requested mode once; later user selections remain intact. */
public final class DuoApplication extends Application {
 @Override public void onCreate(){
  super.onCreate();
  FirstRun.initialize(this);
  FoldDiagnostics.init(this);
  PrivilegedAccess.init(this);
  registerActivityLifecycleCallbacks(new DeveloperShortcut());
  SharedPreferences prefs=getSharedPreferences("standalone",MODE_PRIVATE);
  boolean physicalTrial=BuildConfig.DEBUG && getPackageName().endsWith(".physical.test");
  FoldingModeSettings.initializePublicV2(prefs);
  FoldingModeSettings.initializeFreshTrial(prefs,physicalTrial);
  FoldAwakeDefault.persist(this);
  if(BuildConfig.IS_PLAY)getSystemService(android.app.NotificationManager.class).cancel(220);
  // Resolve the one-time Duo default before historical migrations reset route flags.
  boolean screenshotMode=FoldingModeSettings.screenshot(prefs);
  SharedPreferences.Editor edit=prefs.edit();
  // Owner-requested lightweight fold profile, once on install/upgrade.
  // Later blur/quality choices remain editable and are preserved.
  if(!prefs.getBoolean("lightweight_fold_alpha44",false))edit
   .putString("glass_render_mode","light").putBoolean("full_resolution_glass",false)
   .putFloat("blur_strength",RenderQuality.DEFAULT_BLUR)
   .putBoolean("lightweight_fold_alpha44",true);
  // Adopt the owner-confirmed neutral background and leave the solid-mask test once.
  if(!prefs.getBoolean("neutral_blur_358_alpha15",false))edit
   .putBoolean("notification_blur_adjusted",false).putBoolean("notification_blur_solid_mask",false)
   .putBoolean("neutral_blur_358_alpha15",true);
  // Owner-approved stable default: enable inner motion once, then preserve user choice.
  if(!prefs.getBoolean("inner_motion_default_358",false))edit
   .putBoolean("motion_glass",true).putBoolean("inner_motion_default_358",true);
  // Retune motion once on upgrade; preserve later user adjustments.
  if(!prefs.getBoolean("motion_defaults_357_alpha4",false))edit
   .putBoolean("motion_glass_invert",true).putFloat("motion_glass_projection_strength",1f)
   .putBoolean("motion_defaults_357_alpha4",true);
  // Alpha.6 gives each panel its own facing direction; preserve sensitivity.
  if(!prefs.getBoolean("motion_direction_357_alpha6",false))edit
   .putBoolean("motion_glass_invert",false).putBoolean("motion_direction_357_alpha6",true);
  if(!prefs.getBoolean("defaults_170_applied",false)){
   edit.putBoolean("cover_preview",true).putBoolean("dual",false)
    .putBoolean("defaults_170_applied",true);
  }
  // Owner-requested 3.5.1 upgrade: apply only these two values once.
  // Runs before activities/services read their settings; later edits persist.
  if(!prefs.getBoolean("stretch_glass_defaults_351",false)){
   edit.putFloat("end_stretch",1.25f).putFloat("intensity",RenderQuality.DEFAULT_GLASS)
    .putBoolean("stretch_glass_defaults_351",true);
  }
  // Owner-approved stable 3.5.4: select Smooth once on install/upgrade, then preserve choices.
  if(!prefs.getBoolean("smooth_default_354",false))edit
   .putFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS).putBoolean("smooth_default_354",true);
  if(prefs.contains("closing_direct_power"))edit.remove("closing_direct_power");
  AnimationModePolicy.applyBuildDefaults(prefs, edit, BuildConfig.VERSION_NAME+":"+BuildConfig.VERSION_CODE, physicalTrial || FoldingModeSettings.PUBLIC_V2);
  // Keep the selected animation style and all settings outside Advanced intact.
  if(!prefs.contains("animation_mode"))edit.putString("animation_mode",AnimationModePolicy.DEFAULT);
  if(!prefs.getBoolean("preview_default_203",false))edit.putBoolean("cover_preview",true).putBoolean("preview_default_203",true);
  // Alpha.24 mistakenly stored the transport as an animation style. Preserve its route.
  if("screenshot".equals(prefs.getString("animation_mode","")))edit.putString("animation_mode",AnimationModePolicy.DEFAULT);
  // Owner-requested default on install/upgrade, once. Subsequent mode choices persist.
  if(!prefs.getBoolean("live_screen_default_353_27",false))edit
   .putBoolean("dual",false).putBoolean("cover_preview",true)
   .putBoolean("live_screen_default_353_27",true);
  edit.apply();
  // Duo is the default once on upgrade; subsequent explicit mode choices persist.
  FoldingModeSettings.initialize(prefs,screenshotMode);
  GlassEffectSettings.initialize(prefs);
  AdaptiveResolution.start(this);
  // Retire old appearance presets while preserving direction and glass/gyro settings.
  AnimationModePolicy.initialize(prefs);
  // Endpoint cover-up experiments are parked; clear legacy values as well as gating execution.
  if(prefs.getBoolean("incoming_app_hold",true)||prefs.getBoolean("screenshot_endpoint_fade",false))
   prefs.edit().putBoolean("incoming_app_hold",false).putBoolean("screenshot_endpoint_fade",false).apply();
  new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> org.duofold.live.wallpaperlayer.WallpaperRestore.resume(this));
 }
}
