package org.duofold.live;

import android.content.SharedPreferences;

/** Public mode choice. Legacy route flags are derived here, never exposed as modes. */
final class FoldingModeSettings {
 static final String KEY="folding_mode", LIVE="live", SCREENSHOT="screenshot", LIVE_V2="live_v2", SCREENSHOT_V2="screenshot_v2";
 // Keep the on-device choice made with the alpha.29 timing switch.
 static final String EARLY_HANDOFF_KEY="live_v2_samsung_timing";
 static final String FOLLOW_NATIVE_KEY="live_v2_follow_physical_primary";
 static final String WAKE_AS_PRIMARY_KEY="live_v2_wake_as_primary";
 static final String DEFAULT_MIGRATION="duo_mode_default_alpha62";
 static final boolean PUBLIC_V2=!BuildConfig.DEBUG && !BuildConfig.IS_PLAY;
 static final boolean LIVE_V2_AVAILABLE=BuildConfig.DEBUG || !BuildConfig.IS_PLAY;
 private static final String PUBLIC_V2_MIGRATION="live_v2_default_361";
 static final String DUO_LABEL="Duo Mode", LIVE_LABEL="Live Screen Mode (Legacy)";
 static final String LIVE_V3="live_v3", LIVE_V3_LABEL="Live Screen Mode V3 (Experimental)";
 static boolean selectedLiveV3(RuntimeSettings prefs){return BuildConfig.DEBUG && LIVE_V3.equals(prefs.getString(KEY,SCREENSHOT));}
 static boolean usesFrameWindows(RuntimeSettings prefs){
  return selectedLiveV3(prefs) || (prefs.getBoolean("dual",false) && prefs.getBoolean("screenshot_camera_startup",false));
 }
 static final String LIVE_V2_LABEL="Live Screen V2";
 static final String SCREENSHOT_V2_LABEL="Screenshot Duo Mode V2 (Experimental)";
 private FoldingModeSettings(){}
 static void initializeFreshTrial(SharedPreferences prefs, boolean physicalTrial){
  // Most launches can skip copying the full preferences map.
  if(physicalTrial && !prefs.contains(DEFAULT_MIGRATION) && prefs.getAll().isEmpty()) select(prefs,LIVE_V2);
 }
 static void initializePublicV2(SharedPreferences prefs){
  if(!PUBLIC_V2 || prefs.getBoolean(PUBLIC_V2_MIGRATION,false))return;
  SharedPreferences.Editor migration=prefs.edit().putBoolean(PUBLIC_V2_MIGRATION,true);
  // In 3.6.0, "live" was an explicit choice. Its default was "screenshot".
  if(prefs.getBoolean(DEFAULT_MIGRATION,false) && LIVE.equals(prefs.getString(KEY,null)))migration.apply();
  else write(prefs,LIVE_V2,true,migration);
 }
 private static String sanitizeMode(String saved){
  if(LIVE_V2_AVAILABLE && (LIVE_V2.equals(saved) || "hybrid".equals(saved)))return LIVE_V2;
  if(BuildConfig.DEBUG && LIVE_V3.equals(saved))return LIVE_V3;
  if(BuildConfig.DEBUG && SCREENSHOT_V2.equals(saved))return SCREENSHOT_V2;
  return LIVE.equals(saved)?LIVE:SCREENSHOT;
 }
 static boolean isScreenshot(String selected){return SCREENSHOT.equals(selected)||SCREENSHOT_V2.equals(selected);}
 static boolean selectedLiveV2(RuntimeSettings prefs){return LIVE_V2_AVAILABLE&&LIVE_V2.equals(prefs.getString(KEY,SCREENSHOT));}
 static boolean coordinatedLive(RuntimeSettings prefs){
  return coordinatedLive(prefs.snapshot(),android.os.Build.VERSION.SDK_INT);
 }
 static boolean coordinatedLive(java.util.Map<String,?> saved,int sdk){
  return LIVE_V2_AVAILABLE&&sdk>=35&&LIVE_V2.equals(saved.get(KEY))&&!Boolean.TRUE.equals(saved.get("dual"))
   &&!Boolean.FALSE.equals(saved.get(EARLY_HANDOFF_KEY))&&!Boolean.FALSE.equals(saved.get("cover_preview"))
   &&!Boolean.FALSE.equals(saved.get(FOLLOW_NATIVE_KEY));
 }
 // Only this route owns the legacy D0 host and CoverHandoff. Independent layers have one owner.
 static boolean standaloneLiveV2(RuntimeSettings prefs){return selectedLiveV2(prefs)&&!coordinatedLive(prefs);}
 static boolean coordinated(RuntimeSettings prefs){return !prefs.getBoolean("dual",false)&&(prefs.getBoolean("live_b8_enabled",false)||coordinatedLive(prefs));}
 static boolean coordinatedSnapshots(RuntimeSettings prefs){return coordinated(prefs)&&(prefs.getBoolean("b8_snapshot_test",false)||coordinatedLive(prefs));}
 static boolean liveIncoming(SharedPreferences prefs){return BuildConfig.DEBUG&&prefs.getBoolean(DEFAULT_MIGRATION,false)&&SCREENSHOT_V2.equals(prefs.getString(KEY,SCREENSHOT));}
 static boolean liveIncoming(RuntimeSettings prefs){return BuildConfig.DEBUG&&prefs.getBoolean(DEFAULT_MIGRATION,false)&&SCREENSHOT_V2.equals(prefs.getString(KEY,SCREENSHOT));}
 static String selected(SharedPreferences prefs){return prefs.getBoolean(DEFAULT_MIGRATION,false)?sanitizeMode(prefs.getString(KEY,SCREENSHOT)):SCREENSHOT;}
 static boolean screenshot(SharedPreferences prefs){
  // Adopt Duo once on install/upgrade. An explicit later selection survives restarts.
  return isScreenshot(selected(prefs));
 }
 static void initialize(SharedPreferences prefs,boolean screenshot){
  String saved=selected(prefs);
  String selected=screenshot?SCREENSHOT:LIVE;
  if(isScreenshot(saved)==screenshot)selected=saved;
  write(prefs,selected,false);
 }
 static void select(SharedPreferences prefs,boolean screenshot){write(prefs,screenshot?SCREENSHOT:LIVE,true);}
 static void select(SharedPreferences prefs,String mode){write(prefs,sanitizeMode(mode),true);}
 private static void write(SharedPreferences prefs,String mode,boolean selected){
  write(prefs,mode,selected,prefs.edit());
 }
 private static void write(SharedPreferences prefs,String mode,boolean selected,SharedPreferences.Editor edit){
  boolean screenshot=isScreenshot(mode);
  edit.putString(KEY,mode)
   .putBoolean(DEFAULT_MIGRATION,true)
   .putBoolean("dual",false).putBoolean("live_b8_enabled",screenshot)
   .putBoolean("b8_snapshot_test",screenshot).putBoolean("screenshot_native_test",false)
   .putBoolean("incoming_app_hold",false).putBoolean("screenshot_endpoint_fade",false);
  if(LIVE_V2.equals(mode)||LIVE_V3.equals(mode))edit.putBoolean("screenshot_camera_startup",false);
  if(screenshot){
   edit.putBoolean("cover_preview",false).putBoolean(HandoffVisualPolicy.KEY,true)
    .putBoolean("screenshot_camera_startup",true).putBoolean("closing_app_return",true);
  }else if(!LIVE_V3.equals(mode) && (selected || "hybrid".equals(prefs.getString(KEY,""))))edit.putBoolean("cover_preview",true);
  if(selected)edit.commit(); else edit.apply();
 }
}
