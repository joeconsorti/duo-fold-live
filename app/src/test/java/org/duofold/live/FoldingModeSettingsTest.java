package org.duofold.live;

import android.content.SharedPreferences;
import java.lang.reflect.Proxy;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class FoldingModeSettingsTest {
 private final Map<String,Object> values=new HashMap<>();
 private final SharedPreferences prefs=(SharedPreferences)Proxy.newProxyInstance(
  SharedPreferences.class.getClassLoader(),new Class<?>[]{SharedPreferences.class},(proxy,method,args)->{
   switch(method.getName()){
    case "contains":return values.containsKey(args[0]);
    case "getAll":return new HashMap<>(values);
    case "getString":case "getBoolean":case "getFloat":case "getInt":return values.getOrDefault(args[0],args[1]);
    case "edit":return editor();
    default:throw new AssertionError(method.getName());
   }
  });
 private SharedPreferences.Editor editor(){
  Map<String,Object> pending=new HashMap<>();
  return (SharedPreferences.Editor)Proxy.newProxyInstance(SharedPreferences.Editor.class.getClassLoader(),new Class<?>[]{SharedPreferences.Editor.class},(proxy,method,args)->{
   if(method.getName().startsWith("put")){pending.put((String)args[0],args[1]);return proxy;}
   if(method.getName().equals("remove")){pending.put((String)args[0],null);return proxy;}
   if(method.getName().equals("commit") || method.getName().equals("apply")){pending.forEach((k,v)->{if(v==null)values.remove(k);else values.put(k,v);});return true;}
   throw new AssertionError(method.getName());
  });
 }
 @Test public void physicalTrialUpgradeKeepsMatchedAnimationSettings() {
  values.put("advanced_animation_defaults_build","3.6.1-alpha.61-reconstructed-local:1427");
  values.put("handoff_angle",88f);
  values.put("open_threshold",169f);
  values.put("closed_threshold",3f);
  values.put("antialias_strength",.45f);
  values.put("content_fps",60);
  values.put("inner_early_stretch",1.7f);
  values.put("frosted_reflection",false);
  Map<String,Object> expected=new HashMap<>(values);
  expected.put("advanced_animation_defaults_build","next-candidate");
  SharedPreferences.Editor edit=prefs.edit();
  AnimationModePolicy.applyBuildDefaults(prefs,edit,"next-candidate",true);
  edit.apply();
  assertEquals(expected,values);
 }
 @Test public void savedV3UsesTheLegacyRendererAndSurvivesRestart(){
  values.put("cover_preview",false);values.put("handoff_angle",99f);
  FoldingModeSettings.select(prefs,FoldingModeSettings.LIVE_V3);restart();
  if(!BuildConfig.DEBUG){
   assertRoute(true);assertEquals(99f,prefs.getFloat("handoff_angle",0f),0f);return;
  }
  assertEquals("live_v3",FoldingModeSettings.selected(prefs));
  assertFalse(FoldingModeSettings.screenshot(prefs));
  assertFalse(prefs.getBoolean("dual",true));assertFalse(prefs.getBoolean("live_b8_enabled",true));
  assertFalse(prefs.getBoolean("cover_preview",true));assertEquals(99f,prefs.getFloat("handoff_angle",0f),0f);
 }
 private void restart(){boolean selected=FoldingModeSettings.screenshot(prefs);FoldingModeSettings.initialize(prefs,selected);}
 private void assertRoute(boolean screenshot){
  assertEquals(screenshot,FoldingModeSettings.screenshot(prefs));
  assertFalse(prefs.getBoolean("dual",true));
  assertEquals(screenshot,prefs.getBoolean("live_b8_enabled",!screenshot));
  assertEquals(screenshot,prefs.getBoolean("b8_snapshot_test",!screenshot));
  assertFalse(prefs.getBoolean("screenshot_native_test",true));
  if(screenshot){assertFalse(prefs.getBoolean("cover_preview",true));assertTrue(prefs.getBoolean(HandoffVisualPolicy.KEY,false));}
 }
 @Test public void publicInstallAndPreviousDuoDefaultSelectLiveV2Once(){
  for(boolean upgrade:new boolean[]{false,true}){
   values.clear();
   if(upgrade){
    values.put(FoldingModeSettings.DEFAULT_MIGRATION,true);
    values.put(FoldingModeSettings.KEY,FoldingModeSettings.SCREENSHOT);
    values.put("cover_preview",false);values.put("screenshot_camera_startup",true);
    values.put("enabled",false);values.put("content_fps",90);
   }
   FoldingModeSettings.initializePublicV2(prefs);restart();
   boolean publicRelease=!BuildConfig.DEBUG&&!BuildConfig.IS_PLAY;
   assertEquals(publicRelease?FoldingModeSettings.LIVE_V2:FoldingModeSettings.SCREENSHOT,FoldingModeSettings.selected(prefs));
   assertEquals(publicRelease,FoldingModeSettings.coordinatedLive(values,37));
   if(upgrade){assertFalse(prefs.getBoolean("enabled",true));assertEquals(90,prefs.getInt("content_fps",0));}
   FoldingModeSettings.select(prefs,FoldingModeSettings.SCREENSHOT);
   FoldingModeSettings.initializePublicV2(prefs);restart();assertRoute(true);
  }
 }
 @Test public void previousExplicitLegacyLiveSurvivesPublicUpgrade(){
  values.put(FoldingModeSettings.DEFAULT_MIGRATION,true);
  values.put(FoldingModeSettings.KEY,FoldingModeSettings.LIVE);
  values.put("cover_preview",false);
  FoldingModeSettings.initializePublicV2(prefs);restart();
  assertEquals(FoldingModeSettings.LIVE,FoldingModeSettings.selected(prefs));
  assertFalse(prefs.getBoolean("cover_preview",true));
  FoldingModeSettings.select(prefs,FoldingModeSettings.SCREENSHOT);
  FoldingModeSettings.initializePublicV2(prefs);restart();assertRoute(true);
 }
 @Test public void onlyEmptyPhysicalTrialStartsInV2(){
  FoldingModeSettings.initializeFreshTrial(prefs,false);assertTrue(values.isEmpty());
  FoldingModeSettings.initializeFreshTrial(prefs,true);restart();
  if(!BuildConfig.DEBUG && BuildConfig.IS_PLAY){assertRoute(true);return;}
  assertEquals(FoldingModeSettings.LIVE_V2,FoldingModeSettings.selected(prefs));assertRoute(false);
  assertTrue(prefs.getBoolean("cover_preview",false));
  for(String mode:new String[]{FoldingModeSettings.LIVE,FoldingModeSettings.SCREENSHOT,FoldingModeSettings.SCREENSHOT_V2,FoldingModeSettings.LIVE_V3}){
   FoldingModeSettings.select(prefs,mode);values.put("intensity",.8f);
   FoldingModeSettings.initializeFreshTrial(prefs,true);restart();
   boolean labMode=FoldingModeSettings.SCREENSHOT_V2.equals(mode)||FoldingModeSettings.LIVE_V3.equals(mode);
   assertEquals(labMode&&!BuildConfig.DEBUG?FoldingModeSettings.SCREENSHOT:mode,FoldingModeSettings.selected(prefs));assertEquals(.8f,prefs.getFloat("intensity",0f),0f);
  }
 }
 @Test public void existingTrialWithoutStyleIsNotTreatedAsNew(){
  values.put("enabled",true);FoldingModeSettings.initializeFreshTrial(prefs,true);
  assertFalse(values.containsKey(FoldingModeSettings.KEY));restart();assertRoute(true);
 }
 @Test public void newInstallUsesDuoDefault(){restart();assertRoute(true);}
 @Test public void upgradeAdoptsDuoOnceThenPreservesUserChoice(){
  values.put(FoldingModeSettings.KEY,FoldingModeSettings.LIVE);
  values.put("live_screen_default_353_27",true);
  restart();assertRoute(true);
  FoldingModeSettings.select(prefs,false);restart();assertRoute(false);
  restart();assertRoute(false);
 }
 @Test public void oldPublicScreenshotMigratesWithoutUnlockGesture(){
  values.put("dual",true);values.put("screenshot_native_test",true);restart();assertRoute(true);
 }
 @Test public void privateCoordinatedPlainOrGlassBothAdoptTestedGlass(){
  for(boolean oldGlass:new boolean[]{false,true}){
   values.clear();values.put("live_b8_enabled",true);values.put("b8_snapshot_test",true);
   values.put(HandoffVisualPolicy.KEY,oldGlass);restart();assertRoute(true);
  }
 }
 @Test public void modeIsCapturedBeforeOldUpgradeDefaultsRun(){
  values.put("dual",true);boolean selected=FoldingModeSettings.screenshot(prefs);
  values.put("dual",false);values.put("cover_preview",true);
  FoldingModeSettings.initialize(prefs,selected);assertRoute(true);
 }
 @Test public void switchingBothDirectionsSurvivesRestartAndClearsOldRoutes(){
  FoldingModeSettings.select(prefs,true);restart();assertRoute(true);
  FoldingModeSettings.select(prefs,false);restart();assertRoute(false);
  assertTrue(prefs.getBoolean("cover_preview",false));
  FoldingModeSettings.select(prefs,true);restart();assertRoute(true);
 }
 @Test public void savedLiveWinsOverStalePrivateFlags(){
  values.put(FoldingModeSettings.DEFAULT_MIGRATION,true);
  values.put(FoldingModeSettings.KEY,FoldingModeSettings.LIVE);
  values.put("dual",true);values.put("live_b8_enabled",true);restart();assertRoute(false);
 }

 @Test public void sharedDefaultsMatchApprovedDuoProfileAndRetireFullResolutionFlag(){
  // The old lightweight screenshot renderer used 25% even with this flag set.
  values.put("full_resolution_glass",true);
  values.put("motion_glass_invert",true);
  GlassEffectSettings.initialize(prefs);restart();assertRoute(true);
  assertEquals(100,GlassEffectSettings.resolution(prefs));
  assertEquals(.5f,prefs.getFloat("intensity",0),0);
  assertEquals(.75f,prefs.getFloat("blur_strength",0),0);
  assertFalse(prefs.contains("full_resolution_glass"));
  assertFalse(prefs.contains("motion_glass_invert"));
  assertEquals(2448,GlassEffectSettings.bufferDimension(prefs,2448));
  FoldingModeSettings.select(prefs,false);GlassEffectSettings.initialize(prefs);restart();assertRoute(false);
  assertEquals(100,GlassEffectSettings.resolution(prefs));
  assertEquals(.5f,prefs.getFloat("intensity",0),0);assertEquals(.75f,prefs.getFloat("blur_strength",0),0);
 }
 @Test public void resolutionAndGlassEditsCarryAcrossModesAndRestarts(){
  for(int resolution:new int[]{25,50,75,100})for(boolean shot:new boolean[]{true,false}){
   values.put(GlassEffectSettings.RESOLUTION_KEY,resolution);
   values.put("intensity",.65f);values.put("blur_strength",2.25f);
   values.put("glass_render_mode","light");
   FoldingModeSettings.select(prefs,shot);GlassEffectSettings.initialize(prefs);restart();assertRoute(shot);
   assertEquals(resolution,GlassEffectSettings.resolution(prefs));
   assertEquals(.65f,prefs.getFloat("intensity",0),0);assertEquals(2.25f,prefs.getFloat("blur_strength",0),0);
   assertEquals(2448*resolution/100,GlassEffectSettings.bufferDimension(prefs,2448));
  }
 }
 @Test public void adaptationDefaultsOnAndPreservesExplicitOptOutAcrossRestart(){
  GlassEffectSettings.initialize(prefs);assertTrue(prefs.getBoolean(AdaptiveResolution.ENABLED_KEY,false));
  values.put(AdaptiveResolution.ENABLED_KEY,false);values.put(GlassEffectSettings.RESOLUTION_KEY,25);
  GlassEffectSettings.initialize(prefs);restart();GlassEffectSettings.initialize(prefs);
  assertFalse(prefs.getBoolean(AdaptiveResolution.ENABLED_KEY,true));assertEquals(25,GlassEffectSettings.resolution(prefs));
 }
 @Test public void malformedQualityFallsBackWithoutChangingSavedGlassTuning(){
  values.put(GlassEffectSettings.RESOLUTION_KEY,999);values.put("intensity",.75f);values.put("blur_strength",.9f);
  GlassEffectSettings.initialize(prefs);
  assertEquals(100,prefs.getInt(GlassEffectSettings.RESOLUTION_KEY,0));
  assertEquals(.75f,prefs.getFloat("intensity",0),0);assertEquals(.9f,prefs.getFloat("blur_strength",0),0);
 }
 @Test public void disabledAnimationAndSavedAppearanceArePreserved(){
  values.put("enabled",false);values.put("intensity",.4f);values.put("blur_strength",1.5f);
  values.put("animation_mode","duo_classic");values.put("closed_hinge_jitter_protection",false);
  FoldingModeSettings.select(prefs,true);restart();assertRoute(true);
  assertFalse(prefs.getBoolean("enabled",true));assertEquals(.4f,prefs.getFloat("intensity",0),0);
  assertEquals(1.5f,prefs.getFloat("blur_strength",0),0);assertEquals("duo_classic",prefs.getString("animation_mode",null));
  assertFalse(prefs.getBoolean("closed_hinge_jitter_protection",true));
 }
 @Test public void restartPreservesLivePreviewPreference(){
  FoldingModeSettings.select(prefs,false);values.put("cover_preview",false);restart();assertRoute(false);
  assertFalse(prefs.getBoolean("cover_preview",true));
 }
 @Test public void appearanceUpgradePreservesTransportDirectionAndGyroTuning(){
  for(boolean shot:new boolean[]{false,true})for(String old:new String[]{"plain_fade","duo_classic","fold_only","unfold_only"}){
   values.clear();FoldingModeSettings.select(prefs,shot);
   values.put("animation_mode",old);values.put("animation_style","classic");values.put("debug_mode",true);
   values.put("motion_glass",false);values.put("motion_glass_invert",true);values.put("motion_glass_inner_strength",1.7f);
   values.put("motion_glass_smoothing",130f);values.put("blur_strength",1.5f);values.put("intensity",.4f);
   AnimationModePolicy.initialize(prefs);restart();AnimationModePolicy.initialize(prefs);
   assertRoute(shot);assertEquals("windowed",prefs.getString("animation_mode",null));assertEquals("duo",prefs.getString("animation_style",null));
   assertFalse(prefs.getBoolean("debug_mode",true));assertEquals(AnimationModePolicy.behavior(old),prefs.getString("animation_behavior",null));
   assertFalse(prefs.getBoolean("motion_glass",true));assertTrue(prefs.getBoolean("motion_glass_invert",false));
   assertEquals(1.7f,prefs.getFloat("motion_glass_inner_strength",0),0);assertEquals(130f,prefs.getFloat("motion_glass_smoothing",0),0);
   assertEquals(1.5f,prefs.getFloat("blur_strength",0),0);assertEquals(.4f,prefs.getFloat("intensity",0),0);
  }
 }

 @Test public void liveV2UsesLiveRouteAndPreservesPreviewPreferenceAfterRestart(){
  FoldingModeSettings.select(prefs,FoldingModeSettings.LIVE_V2);restart();
  if(!BuildConfig.DEBUG&&BuildConfig.IS_PLAY){assertRoute(true);return;}
  assertRoute(false);assertEquals(FoldingModeSettings.LIVE_V2,FoldingModeSettings.selected(prefs));
  assertTrue(prefs.getBoolean("cover_preview",false));
  values.put("cover_preview",false);restart();assertRoute(false);assertFalse(prefs.getBoolean("cover_preview",true));
  FoldingModeSettings.select(prefs,true);restart();assertRoute(true);
  FoldingModeSettings.select(prefs,false);restart();assertRoute(false);assertEquals(FoldingModeSettings.LIVE,FoldingModeSettings.selected(prefs));
 }
 @Test public void savedHybridMigratesToLiveV2WithoutCarryingDuoSettings(){
  values.put(FoldingModeSettings.KEY,"hybrid");values.put(FoldingModeSettings.DEFAULT_MIGRATION,true);
  values.put("live_b8_enabled",true);values.put("b8_snapshot_test",true);values.put("cover_preview",false);
  restart();if(!BuildConfig.DEBUG&&BuildConfig.IS_PLAY){assertRoute(true);return;}
  assertRoute(false);assertEquals(FoldingModeSettings.LIVE_V2,prefs.getString(FoldingModeSettings.KEY,""));
  assertTrue(prefs.getBoolean("cover_preview",false));assertFalse(FoldingModeSettings.liveIncoming(prefs));
 }
 @Test public void unknownThirdModeFallsBackToDuo(){
  FoldingModeSettings.select(prefs,"invalid");restart();assertRoute(true);assertEquals(FoldingModeSettings.SCREENSHOT,FoldingModeSettings.selected(prefs));
 }

 @Test public void screenshotV2RemainsSeparateAfterRestart(){
  FoldingModeSettings.select(prefs,FoldingModeSettings.SCREENSHOT_V2);restart();assertRoute(true);
  if(!BuildConfig.DEBUG){
   assertEquals(FoldingModeSettings.SCREENSHOT,FoldingModeSettings.selected(prefs));assertFalse(FoldingModeSettings.liveIncoming(prefs));return;
  }
  assertTrue(FoldingModeSettings.liveIncoming(prefs));assertFalse(FoldingModeSettings.LIVE_V2.equals(FoldingModeSettings.selected(prefs)));
  assertEquals(FoldingModeSettings.SCREENSHOT_V2,FoldingModeSettings.selected(prefs));
  for(String mode:new String[]{FoldingModeSettings.LIVE_V2,FoldingModeSettings.SCREENSHOT,FoldingModeSettings.LIVE}){
   FoldingModeSettings.select(prefs,mode);restart();
   assertEquals(mode,FoldingModeSettings.selected(prefs));assertFalse(FoldingModeSettings.liveIncoming(prefs));
   FoldingModeSettings.select(prefs,FoldingModeSettings.SCREENSHOT_V2);restart();assertTrue(FoldingModeSettings.liveIncoming(prefs));
  }
 }
 @Test public void screenshotV2PreservesExistingAppearanceAndPauseControls(){
  values.put("smoothing_ms",45f);values.put("blur_strength",1.4f);values.put("intensity",.6f);
  values.put(GlassEffectSettings.RESOLUTION_KEY,75);values.put("animation_behavior","fold_only");
  values.put(HingePausePolicy.HOLD_KEY,1500);values.put("enabled",false);
  FoldingModeSettings.select(prefs,FoldingModeSettings.SCREENSHOT_V2);restart();
  assertEquals(45f,prefs.getFloat("smoothing_ms",0),0);assertEquals(1.4f,prefs.getFloat("blur_strength",0),0);
  assertEquals(.6f,prefs.getFloat("intensity",0),0);assertEquals(75,prefs.getInt(GlassEffectSettings.RESOLUTION_KEY,0));
  assertEquals("fold_only",prefs.getString("animation_behavior",null));assertEquals(1500,prefs.getInt(HingePausePolicy.HOLD_KEY,0));
  assertFalse(prefs.getBoolean("enabled",true));
 }


 @Test public void alpha45SavedLiveModeUsesTheDuoHandoffWithoutReselecting(){
  values.put(FoldingModeSettings.DEFAULT_MIGRATION,true);
  values.put(FoldingModeSettings.KEY,FoldingModeSettings.LIVE_V2);
  values.put("live_b8_enabled",false);values.put("b8_snapshot_test",false);
  assertEquals(BuildConfig.DEBUG || !BuildConfig.IS_PLAY,FoldingModeSettings.coordinatedLive(values,37));
  for(String toggle:new String[]{FoldingModeSettings.EARLY_HANDOFF_KEY,"cover_preview",FoldingModeSettings.FOLLOW_NATIVE_KEY}){
   values.put(toggle,false);assertFalse(FoldingModeSettings.coordinatedLive(values,37));values.remove(toggle);
  }
  assertFalse(FoldingModeSettings.coordinatedLive(values,34));
  values.put("dual",true);assertFalse(FoldingModeSettings.coordinatedLive(values,37));
  values.remove("dual");
  for(String other:new String[]{FoldingModeSettings.LIVE,FoldingModeSettings.SCREENSHOT,FoldingModeSettings.SCREENSHOT_V2}){
   values.put(FoldingModeSettings.KEY,other);assertFalse(FoldingModeSettings.coordinatedLive(values,37));
  }
 }
}
