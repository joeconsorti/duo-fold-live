package org.duofold.live

import android.content.*
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.roundToInt
import kotlinx.coroutines.*

private enum class MainTab(val label: String, val icon: Int) {
    HOME("Home", R.drawable.ic_tab_home),
    CUSTOMIZE("Customize", R.drawable.ic_tab_customize),
    ADVANCED("Settings", R.drawable.ic_tab_advanced)
}

private enum class AdvancedPage(val title: String) {
    MENU("Advanced settings"), LEGACY("Legacy animation styles"), DIAGNOSTICS("Diagnostics")
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
class MainActivity:ComponentActivity(){
 private var developerShortcut by mutableIntStateOf(0)
 fun openDeveloperSettings(){developerShortcut++}
 override fun onResume() {
  super.onResume()
  org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.settingsResumed(this)
 }
 override fun onPause() {
  org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.settingsPaused(this)
  super.onPause()
 }
 override fun onMultiWindowModeChanged(inMultiWindow:Boolean,newConfig:android.content.res.Configuration) {
  super.onMultiWindowModeChanged(inMultiWindow,newConfig)
  org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.settingsWindowingChanged(this)
 }
 private fun consumeDeveloperShortcut(intent: Intent) {
  if (intent.getBooleanExtra(DeveloperShortcut.EXTRA, false)) {
   intent.removeExtra(DeveloperShortcut.EXTRA)
   openDeveloperSettings()
  }
 }
 override fun onNewIntent(intent:Intent){super.onNewIntent(intent);setIntent(intent);consumeDeveloperShortcut(intent)}

 private val shizukuPermission=rikka.shizuku.Shizuku.OnRequestPermissionResultListener { code,result ->
  if(code==42)runOnUiThread {
   android.widget.Toast.makeText(this,if(result==0)"Shizuku authorized" else "Shizuku authorization denied. Enable Duo in Shizuku → Authorized applications.",android.widget.Toast.LENGTH_LONG).show()
  }
 }
 override fun onDestroy(){rikka.shizuku.Shizuku.removeRequestPermissionResultListener(shizukuPermission);super.onDestroy()}

 private fun copyStatusReport(){
  getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Duo Fold Live",PassiveStatus.report(this)))
  android.widget.Toast.makeText(this,"Status report copied",android.widget.Toast.LENGTH_SHORT).show()
 }
 private fun startBackground(){
  FoldBackgroundService.refresh(this)
 }
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  enableDuoEdgeToEdge()
  consumeDeveloperShortcut(intent)
  if(intent.action=="org.duofold.live.SUPPORT"){intent.action=null;SupportPrompts.open(this)}
  rikka.shizuku.Shizuku.addRequestPermissionResultListener(shizukuPermission)
  if(FirstRun.required(this)){startActivity(Intent(this,SetupActivity::class.java));finish();return}
  setContent { DuoTheme { SettingsApp() } }
 }

 private val prefs: SharedPreferences by lazy { getSharedPreferences("standalone", MODE_PRIVATE) }
 private fun restart() { startBackground(); StandaloneService.instance?.restart() }
 private fun booleanSetting(key: String, value: Boolean) {
  prefs.edit().putBoolean(key, value).apply()
  restart()
 }
 private fun repairSetup() {
  startActivity(Intent(this, SetupActivity::class.java).putExtra("repair", true))
 }
 private val accessibilityConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
  if (result.resultCode == RESULT_OK && RuntimeConsent.ready(this)) {
   startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
  }
 }
 private fun enableAccessibility() {
  if (RuntimeConsent.ready(this)) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
  else accessibilityConsent.launch(Intent(this, PrivacyActivity::class.java).putExtra(PrivacyActivity.EXTRA_SETUP_CONSENT, true))
 }

 @Composable private fun SettingsApp() {
  var tab by rememberSaveable { mutableStateOf(MainTab.HOME) }
  var page by rememberSaveable { mutableStateOf(AdvancedPage.MENU) }
  var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
  var foldingMode by remember { mutableStateOf(FoldingModeSettings.selected(prefs)) }
  // Only observe the keys that can change this screen from outside its composition.
  DisposableEffect(prefs) {
   val listener = SharedPreferences.OnSharedPreferenceChangeListener { store, changed ->
    if (changed == null || changed == "enabled") enabled = store.getBoolean("enabled", false)
    if (changed == null || changed == FoldingModeSettings.KEY) foldingMode = FoldingModeSettings.selected(store)
   }
   prefs.registerOnSharedPreferenceChangeListener(listener)
   onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
  }
  val selectStyle: (String) -> Unit = { mode ->
   if (mode != foldingMode) { FoldingModeSettings.select(prefs, mode); restart() }
  }
  LaunchedEffect(developerShortcut) {
   if (developerShortcut > 0) { tab = MainTab.ADVANCED; page = AdvancedPage.DIAGNOSTICS }
  }
  BackHandler(enabled = tab != MainTab.HOME) {
   if (tab == MainTab.ADVANCED && page != AdvancedPage.MENU) page = AdvancedPage.MENU
   else tab = MainTab.HOME
  }
  val holder = rememberSaveableStateHolder()
  val visibleTab = tab
  val visiblePage = page
  val destination = if (visibleTab == MainTab.ADVANCED) visiblePage.name else visibleTab.name
  val horizontalPadding = maxOf(16, (LocalConfiguration.current.screenWidthDp - 720) / 2).dp
  Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
   Column(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxWidth().weight(1f)
     .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))) {
     // A new destination owns its scroll gesture, even when a fling is still running on the old one.
     key(destination) {
      holder.SaveableStateProvider(destination) {
       Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = horizontalPadding, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (visibleTab == MainTab.ADVANCED && visiblePage != AdvancedPage.MENU)
         TextButton(onClick = { page = AdvancedPage.MENU }) { Text("Back to advanced settings") }
        if (visibleTab != MainTab.HOME) {
         Text(if (visibleTab == MainTab.ADVANCED) visiblePage.title else visibleTab.label,
          style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
        }
        when (visibleTab) {
         MainTab.HOME -> Home(enabled, foldingMode)
         MainTab.CUSTOMIZE -> Customize(foldingMode, selectStyle)
         MainTab.ADVANCED -> when (visiblePage) {
          AdvancedPage.MENU -> Advanced(enabled) { page = it }
          AdvancedPage.LEGACY -> LegacyStyles(enabled, foldingMode, selectStyle)
          AdvancedPage.DIAGNOSTICS -> Diagnostics(foldingMode)
         }
        }
       }
      }
     }
    }
    NavigationBar(
     containerColor = MaterialTheme.colorScheme.surface,
     tonalElevation = 0.dp,
     windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    ) {
     MainTab.values().forEach { item ->
      NavigationBarItem(selected = tab == item, onClick = {
       if (tab == MainTab.ADVANCED && item == tab) page = AdvancedPage.MENU
       tab = item
      }, icon = { Icon(painterResource(item.icon), contentDescription = null) },
       label = { Text(item.label) },
       colors = NavigationBarItemDefaults.colors(
        indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
        selectedIconColor = MaterialTheme.colorScheme.secondary,
        selectedTextColor = MaterialTheme.colorScheme.onSurface,
        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
       ))
     }
    }
   }
  }
 }

 @Composable private fun Home(enabled: Boolean, foldingMode: String) {
  DuoServiceWarning()
  var status by remember { mutableStateOf(LiveAngles.status) }
  var supportBanner by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(enabled) {
   lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
    if (!supportBanner && SupportPrompts.inAppDue(this@MainActivity)) {
     supportBanner = true
     SupportPrompts.seenInApp(this@MainActivity)
    }
    if (!enabled) return@repeatOnLifecycle
    while (true) {
     status = LiveAngles.status + "\n" + LiveAngles.handoffStatus
     delay(1000)
    }
   }
  }
  DuoHomeHeader {
   Toggle("Enable animation",enabled){
    if (it && (!RuntimeConsent.ready(this@MainActivity) || !Settings.canDrawOverlays(this@MainActivity) ||
        StandaloneService.instance == null)) {
     startActivity(Intent(this@MainActivity, SetupActivity::class.java))
    } else booleanSetting("enabled", it)
   }
   Text(if (enabled && LiveAngles.fresh()) "Ready to fold · " + styleLabel(foldingMode)
    else if (enabled) LiveAngles.status else styleLabel(foldingMode),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  }
  if(enabled && status.startsWith("Waiting for fresh wallpaper angles")){
   SettingsCard("No live hinge angles yet","Shizuku is connected, but Samsung’s wallpaper has not supplied fresh angles."){
    Text("Move the hinge with the phone unlocked. If this remains, repair the required wallpaper setup. A custom photo alone does not provide angles.")
    Button(onClick={repairSetup()}){Text("Repair wallpaper & check permissions")}
    OutlinedButton(onClick={ShizukuAccess.show(this@MainActivity,ShizukuAccess.report(this@MainActivity))}){Text("Connection report")}
   }
  }
  if(enabled && (status.contains("helper",ignoreCase=true)||status.contains("timed out",ignoreCase=true)) && !LiveAngles.fresh()){
   SettingsCard("Animation is waiting for a helper","Shizuku can be running while Duo’s helper is still disconnected."){
    Button(onClick={FoldBackgroundService.reconnectHelpers(this@MainActivity)}){Text("Reconnect helpers")}
    Text("Allow up to 35 seconds. If the helpers still time out, stop and start Shizuku, then return here.",style=MaterialTheme.typography.bodySmall)
   }
  }
  DeviceProfileChoice{repairSetup()}
  if(supportBanner){
   SettingsCard("Enjoying Duo Fold Live?","Your support helps fund more updates. Always optional."){
    Button(onClick={SupportPrompts.open(this@MainActivity);supportBanner=false}){Text("Yes, support on Ko-fi")}
    TextButton(onClick={supportBanner=false}){Text("Not today")}
    TextButton(onClick={SupportPrompts.snooze(this@MainActivity);supportBanner=false}){Text("Snooze for 7 days")}
    TextButton(onClick={supportBanner=false;SupportPrompts.stop(this@MainActivity)}){Text("I already supported")}
    TextButton(onClick={supportBanner=false;SupportPrompts.stop(this@MainActivity)}){Text("Don’t ask again")}
   }
  }
  var setup by rememberSaveable { mutableStateOf(!enabled) }
  SettingsCard("Connection & setup","Shizuku or existing root access and accessibility keep the effect running."){
   TextButton(onClick={setup=!setup}){Text(if(setup)"Hide setup" else "Show setup")}
   if(setup){
    RootAccessControls()
    ShizukuOnly { ShizukuPlusDownload() }
    OutlinedButton(onClick=::repairSetup){Text("Repair required wallpaper setup")}
    ShizukuOnly { Button(onClick={val result=ShizukuAccess.request(this@MainActivity,42); if(result.startsWith("Permission requested"))android.widget.Toast.makeText(this@MainActivity,result,android.widget.Toast.LENGTH_LONG).show() else ShizukuAccess.show(this@MainActivity,result)}){Text("Authorize Shizuku")} }
    OutlinedButton(onClick={ShizukuAccess.show(this@MainActivity,ShizukuAccess.report(this@MainActivity))}){Text("Connection report")}
    OutlinedButton(onClick={startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:$packageName")))}){Text("Allow overlays")}
    OutlinedButton(onClick=::enableAccessibility){Text("Enable accessibility")}
    OutlinedButton(onClick={FoldBackgroundService.reconnectHelpers(this@MainActivity);StandaloneService.instance?.restart()}){Text("Reconnect helpers")}
    Text("Keep Samsung’s interactive wallpaper on both screens. Stop any older fold helper. If accessibility is blocked: App info → ⋮ → Allow restricted settings.",style=MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick={startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:$packageName")))}){Text("App & battery settings")}
   }
  }
  SettingsCard("Privacy & controls","Review access, choose keep-awake, or stop background work."){
   Button(onClick={startActivity(Intent(this@MainActivity,PrivacyActivity::class.java))}){Text("Privacy & controls")}
   OutlinedButton(onClick={RuntimeControls.stopAll(this@MainActivity)}){Text("Stop all")}
  }
  if (setup) ShizukuHelp()
 }

 @Composable private fun Customize(foldingMode: String, selectStyle: (String) -> Unit) {
  if (FoldingModeSettings.LIVE_V2_AVAILABLE) {
   val active = foldingMode == FoldingModeSettings.LIVE_V2
   SettingsCard("Live Screen V2", if (active) "Selected" else "Current style: " + styleLabel(foldingMode)) {
    if (!active) Button(onClick = { selectStyle(FoldingModeSettings.LIVE_V2) }) { Text("Use Live Screen V2") }
    if (active) V2Handoff()
   }
  }
  SettingsCard("Home wallpaper", "Choose and crop a photo for each display.") {
   OutlinedButton(onClick = { startActivity(Intent(this@MainActivity, WallpaperStudioActivity::class.java)) }) {
    Text("Customize wallpaper")
   }
  }
  MotionAndGlass()
  Rendering()
  ExpandableSettings("Panel geometry") { Geometry() }
  ExpandableSettings("Hinge and direction") { HingeAndDirection() }
 }

 @Composable private fun V2Handoff() {
  var liveMirror by remember { mutableStateOf(prefs.getBoolean("cover_preview", true)) }
  var earlyHandoff by remember{mutableStateOf(prefs.getBoolean(FoldingModeSettings.EARLY_HANDOFF_KEY,true))}
  var followNative by remember{mutableStateOf(prefs.getBoolean(FoldingModeSettings.FOLLOW_NATIVE_KEY,true))}
  var wakeAsPrimary by remember{mutableStateOf(prefs.getBoolean(FoldingModeSettings.WAKE_AS_PRIMARY_KEY,true))}
  Toggle("Start both screens during motion",earlyHandoff){earlyHandoff=it;booleanSetting(FoldingModeSettings.EARLY_HANDOFF_KEY,it)}
  Text(if(earlyHandoff && liveMirror && followNative && android.os.Build.VERSION.SDK_INT>=35)"Duo prepares both panels and their brightness, then switches the live app to the incoming screen’s native layout." else if(earlyHandoff)"Duo requests the incoming screen’s native app layout during each fold." else "Use the previous handoff with outgoing frame and brightness preparation.",style=MaterialTheme.typography.bodySmall)
  if(earlyHandoff && liveMirror && android.os.Build.VERSION.SDK_INT>=35)Toggle("Hand off between lit screens",followNative,
      help="Use Duo’s coordinated handoff when both panels are ready. The outgoing frame stays on its original physical screen."){
      followNative=it;prefs.edit().putBoolean(FoldingModeSettings.FOLLOW_NATIVE_KEY,it).apply()
  }
  if(earlyHandoff && liveMirror && (!followNative || android.os.Build.VERSION.SDK_INT<35))Toggle("Wake incoming screen as primary",wakeAsPrimary,
      help="When the incoming screen is asleep, switch directly to its native layout. Turn off to compare the alpha.39 wake order on the next fold."){
      wakeAsPrimary=it;prefs.edit().putBoolean(FoldingModeSettings.WAKE_AS_PRIMARY_KEY,it).apply()
  }
  Toggle("Animate the outgoing screen", liveMirror) { liveMirror = it; booleanSetting("cover_preview", it) }
  if (earlyHandoff && liveMirror && followNative && android.os.Build.VERSION.SDK_INT >= 35) {
   Text("Hold still for 1.1 seconds to settle. Below 90° returns to the cover. Above 90° returns to the inner screen. At 90° the active screen stays in use. Move 20° to resume.", style = MaterialTheme.typography.bodySmall)
  } else {
   PauseControls()
   if (!liveMirror) HandoffAngle()
  }
 }

 @Composable private fun MotionAndGlass() {
  ExpandableSettings("Glass and motion", initiallyOpen = true) {
   var smoothing by remember{mutableFloatStateOf(FrameSmoothing.sanitize(prefs.getFloat("smoothing_ms",FrameSmoothing.DEFAULT_MS)))}
   InfoLabel("Motion smoothness · ${smoothing.roundToInt()} ms","Higher values smooth hinge motion but add delay. This does not increase FPS. Default: Smooth (120 ms).")
   Slider(value=smoothing,onValueChange={smoothing=it},valueRange=12f..120f,onValueChangeFinished={prefs.edit().putFloat("smoothing_ms",smoothing).apply();restart()})

   Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    for ((name, value) in listOf("Smooth" to FrameSmoothing.SMOOTH_MS, "Fast" to FrameSmoothing.FAST_MS)) {
     TextButton(onClick = { smoothing = value; prefs.edit().putFloat("smoothing_ms", value).apply(); restart() }) { Text(name) }
    }
   }
   PercentageSlider("blur_strength", "Blur amount", RenderQuality.DEFAULT_BLUR, 0f..3f)
   PercentageSlider("intensity", "Glass strength", RenderQuality.DEFAULT_GLASS, .3f..1.5f)
  }
  ExpandableSettings("Tilt response") {
   var inner by remember { mutableStateOf(prefs.getBoolean("motion_glass", true)) }
   var cover by remember { mutableStateOf(prefs.getBoolean("motion_glass_cover_enabled", false)) }
   val migratedStrength = remember {
    MotionGlassMath.safe(prefs.getFloat("motion_glass_projection_strength", 1f), 1f, 0f, 2f)
   }
   for (isInner in listOf(true, false)) key(isInner) {
    val panel = if (isInner) "Inner" else "Cover"
    val active = if (isInner) inner else cover
    Toggle("$panel motion glass", active) { on ->
     if (isInner) inner = on else cover = on
     prefs.edit().putBoolean(if (isInner) "motion_glass" else "motion_glass_cover_enabled", on).apply()
     if (!inner && !cover) MotionGlass.stop()
    }
    if (active) {
     val strengthKey = if (isInner) "motion_glass_inner_strength" else "motion_glass_cover_strength"
     var strength by remember { mutableFloatStateOf(MotionGlassMath.safe(prefs.getFloat(strengthKey, migratedStrength), 1f, 0f, 2f)) }
     Text("$panel sensitivity · ${(strength * 100).roundToInt()}%")
     Slider(value = strength, onValueChange = { strength = it }, valueRange = 0f..2f,
      modifier = Modifier.semantics { contentDescription = "$panel sensitivity" },
      onValueChangeFinished = { prefs.edit().putFloat(strengthKey, strength).apply() })
     TextButton(onClick = { strength = 1f; prefs.edit().putFloat(strengthKey, strength).apply() }) { Text("Reset sensitivity") }
    }
   }
   if (inner || cover) {
    var smoothing by remember { mutableFloatStateOf(MotionGlassMath.safe(prefs.getFloat("motion_glass_smoothing", 90f), 90f, 0f, 300f)) }
    Text("Tilt smoothing · ${smoothing.roundToInt()} ms")
    Slider(value = smoothing, onValueChange = { smoothing = it }, valueRange = 0f..300f,
     modifier = Modifier.semantics { contentDescription = "Tilt smoothing" },
     onValueChangeFinished = { prefs.edit().putFloat("motion_glass_smoothing", smoothing).apply() })
    TextButton(onClick = { smoothing = 90f; prefs.edit().putFloat("motion_glass_smoothing", smoothing).apply() }) { Text("Reset smoothing") }
    OutlinedButton(onClick = { MotionGlass.recenter() }) { Text("Recenter motion glass") }
   }
  }
 }

 @Composable private fun Rendering() {
  ExpandableSettings("Rendering") {
   var adaptiveResolution by remember{mutableStateOf(prefs.getBoolean(AdaptiveResolution.ENABLED_KEY,true))}
   var effectResolution by remember{mutableIntStateOf(GlassEffectSettings.resolution(prefs))}
   var antialias by remember{mutableStateOf(prefs.getBoolean("antialias_enabled",true))}
   var antialiasMode by remember{mutableIntStateOf(RenderQuality.aaMode(prefs.getInt("antialias_method_v2",0)))}
   var contentFps by remember{mutableIntStateOf(RenderQuality.fps(prefs.getInt("content_fps",120)))}
   InfoLabel("Glass / effect resolution · $effectResolution%","Sets the effect resolution ceiling. Coordinated Live Screen V2 limits the base raster to 50% per axis. Supersampling doubles the chosen dimensions.")
   Slider(value=effectResolution.toFloat(),onValueChange={effectResolution=((it/25f).roundToInt()*25).coerceIn(25,100)},valueRange=25f..100f,steps=2,onValueChangeFinished={prefs.edit().putInt(GlassEffectSettings.RESOLUTION_KEY,effectResolution).apply();restart()})
   Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){listOf(25,50,75,100).forEach{Text("$it%",style=MaterialTheme.typography.bodySmall)}}
   Toggle("Adaptive resolution",adaptiveResolution,help="On by default. Reduces animation resolution to 25% when the device reports thermal pressure. Returns to 50% when thermal status clears, then to your selected maximum after 10 uninterrupted minutes clear. Never exceeds the slider. Changes apply on the next animation."){adaptiveResolution=it;prefs.edit().putBoolean(AdaptiveResolution.ENABLED_KEY,it).apply()}
   TextButton(onClick={effectResolution=RenderQuality.DEFAULT_RESOLUTION;prefs.edit().putInt(GlassEffectSettings.RESOLUTION_KEY,effectResolution).apply();restart()}){Text("Reset resolution")}
   Toggle("Anti-aliasing",antialias,help="Lightweight is the default. Edge-Adaptive smooths the rendered image; 4× Supersampling doubles buffer width and height. Experimental options use more GPU power."){antialias=it;booleanSetting("antialias_enabled",it)}
   if(antialias){
    for((id,label) in listOf(0 to "Lightweight Texture Filtering",1 to "Edge-Adaptive Smoothing · experimental",2 to "4× Supersampling · experimental"))TextButton(onClick={antialiasMode=id;prefs.edit().putInt("antialias_method_v2",id).apply();restart()}){Text((if(antialiasMode==id)"✓ " else "")+label)}

    PercentageSlider("antialias_strength", "Anti-aliasing strength", .35f, .2f..0.5f)
   }

   if(FoldingModeSettings.coordinatedLive(RuntimeSettings.get(this@MainActivity))){
    InfoLabel("Live Screen V2 · 120 Hz","Both panels request 120 Hz while animating. Actual refresh depends on the device.")
   }else{
   InfoLabel("Live app image capture limit","Limits how often Duo samples live app content. Actual glass-layer presentation and display refresh are measured separately in Diagnostics.")
   for(rate in listOf(12,60,120))TextButton(onClick={contentFps=rate;prefs.edit().putInt("content_fps",rate).apply();restart()}){Text((if(contentFps==rate)"✓ " else "")+when(rate){12->"12 images/s";120->"120 images/s";else->"60 images/s"})}
   }
  }
 }

 @Composable private fun Geometry() {
  var reveal by remember { mutableStateOf(prefs.getBoolean("window_reveal_v2", true)) }
  Toggle("Window Reveal", reveal, help = "Stretch earlier during the transition. Turn off for original screen placement.") {
   reveal = it
   booleanSetting("window_reveal_v2", it)
  }
  if (reveal) {
   var inner by rememberSaveable { mutableStateOf(false) }
   Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    FilterChip(selected = !inner, onClick = { inner = false }, label = { Text("Cover") })
    FilterChip(selected = inner, onClick = { inner = true }, label = { Text("Inner") })
   }
   key(inner) {
    val prefix = if (inner) "inner_" else ""
    PercentageSlider(if (inner) "inner_vertical_compression" else "cover_vertical_compression",
     "Vertical compression", if (inner) .4f else .9f, 0f..2f)
    val easingKey = prefix + "startup_easing"
    var easing by remember { mutableStateOf(prefs.getBoolean(easingKey, true)) }
    Toggle("Startup easing", easing) { easing = it; booleanSetting(easingKey, it) }
    // The existing shader stores 0–3. The owner-facing scale is 0–100%.
    PercentageSlider(prefix + "early_stretch", "Early stretch", if (inner) .9f else 2.7f, 0f..3f, 100f / 3f)
    val stretchKey = prefix + "enhanced_end_stretch"
    var enhance by remember { mutableStateOf(prefs.getBoolean(stretchKey, true)) }
    Toggle("Enhanced end stretch", enhance) { enhance = it; booleanSetting(stretchKey, it) }
    if (enhance) PercentageSlider(prefix + "end_stretch", "End stretch",
     if (inner) .6f else 1.25f, (if (inner) 0f else .8f)..1.5f)
   }
  }
  PercentageSlider("seam_offset", "Center-edge blur offset", .07f, 0f..0.15f)
 }

 @Composable private fun PercentageSlider(
  preferenceKey: String, title: String, fallback: Float,
  range: ClosedFloatingPointRange<Float>, percentScale: Float = 100f
 ) {
  var value by remember(preferenceKey) {
   val saved = prefs.getFloat(preferenceKey, fallback)
   mutableFloatStateOf(if (saved.isFinite()) saved.coerceIn(range) else fallback)
  }
  fun save(next: Float) { prefs.edit().putFloat(preferenceKey, next).apply(); restart() }
  Text("$title · ${(value * percentScale).roundToInt()}%")
  Slider(value = value, onValueChange = { value = it }, valueRange = range,
   modifier = Modifier.semantics { contentDescription = title }, onValueChangeFinished = { save(value) })
  TextButton(onClick = { value = fallback; save(fallback) }) { Text("Reset ${title.lowercase()}") }
 }

 @Composable private fun HingeAndDirection() {
  var behavior by remember{mutableStateOf(AnimationModePolicy.behavior(prefs.getString("animation_behavior",AnimationModePolicy.BOTH)))}
  fun selectBehavior(value:String){
   behavior=value;prefs.edit().putString("animation_behavior",value).apply();restart()
  }
  var jitterProtection by remember{mutableStateOf(prefs.getBoolean("closed_hinge_jitter_protection",true))}
  var closedThreshold by remember{mutableFloatStateOf(FoldThreshold.sanitizeClosed(prefs.getFloat("closed_threshold",2f)))}
  var threshold by remember{mutableFloatStateOf(FoldThreshold.sanitize(prefs.getFloat("open_threshold",172f)))}
  listOf(AnimationModePolicy.BOTH,"fold_only","unfold_only").forEach{id->
   Surface(onClick={selectBehavior(id)},shape=RoundedCornerShape(20.dp),color=if(behavior==id)MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,modifier=Modifier.fillMaxWidth()){
    Row(Modifier.padding(14.dp),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
     RadioButton(selected=behavior==id,onClick=null)
     Text(AnimationModePolicy.behaviorLabel(id),modifier=Modifier.weight(1f).padding(start=8.dp),style=MaterialTheme.typography.titleMedium)
    }
   }
  }
  InfoLabel("Fully-open threshold · ${threshold.roundToInt()}°","The inner effect clears at this angle. Closing starts below it. Default: 172°.")
  Slider(value=threshold,onValueChange={threshold=it.roundToInt().toFloat()},valueRange=165f..179f,steps=13,onValueChangeFinished={prefs.edit().putFloat("open_threshold",threshold).apply();restart()})

  TextButton(onClick={threshold=172f;prefs.edit().putFloat("open_threshold",172f).apply();restart()}){Text("Reset to 172°")}
  InfoLabel("Fully-closed threshold · ${closedThreshold.roundToInt()}°","Clears the cover effect at or below this angle. Default: 2°.")
  Slider(value=closedThreshold,onValueChange={closedThreshold=it.roundToInt().toFloat()},valueRange=1f..10f,steps=8,onValueChangeFinished={prefs.edit().putFloat("closed_threshold",closedThreshold).apply();restart()})

  TextButton(onClick={closedThreshold=2f;prefs.edit().putFloat("closed_threshold",2f).apply();restart()}){Text("Reset to 2°")}
  Toggle("Hinge jitter protection",jitterProtection){jitterProtection=it;booleanSetting("closed_hinge_jitter_protection",it)}
  Text("Protects both closed and fully open positions. Opening starts at ${(ClosedHingeGate.startAngle(closedThreshold)).roundToInt()}°; closing from fully open starts at ${(OpenHingeGate.startAngle(threshold)).roundToInt()}°. Once moving, follows the hinge until it returns to ${closedThreshold.roundToInt()}° or ${threshold.roundToInt()}°. No added timer. Turn off to restore the original threshold behavior.",style=MaterialTheme.typography.bodySmall)
 }

 @Composable private fun HandoffAngle() {
  var handoffAngle by remember{mutableFloatStateOf(HandoffSettings.angle(prefs.getFloat("handoff_angle",HandoffSettings.DEFAULT)))}
  Text("Handoff angle · ${handoffAngle.roundToInt()}°")
  Slider(value=handoffAngle,onValueChange={handoffAngle=it.roundToInt().toFloat()},valueRange=75f..115f,steps=39,onValueChangeFinished={prefs.edit().putFloat("handoff_angle",handoffAngle).apply();restart()})
  TextButton(onClick={handoffAngle=HandoffSettings.DEFAULT;prefs.edit().putFloat("handoff_angle",handoffAngle).apply();restart()}){Text("Reset handoff angle")}
 }

 @Composable private fun PauseControls() {
  var resumePauseMovement by remember{mutableStateOf(prefs.getBoolean(HingePausePolicy.RESUME_MOVEMENT_KEY,false))}
  var holdToSettleMs by remember{mutableIntStateOf(HingePausePolicy.holdDuration(prefs.getInt(HingePausePolicy.HOLD_KEY,HingePausePolicy.DEFAULT_HOLD_MS)))}
  InfoLabel("Hold delay · ${"%.1f".format(holdToSettleMs/1000f)} seconds","Hold the hinge still for this long: below 90° selects the cover, above 90° selects the inner screen, and exactly 90° keeps the active screen. Small hinge jitter is ignored. Default: 0.7 seconds.")
  Slider(value=holdToSettleMs.toFloat(),onValueChange={holdToSettleMs=HingePausePolicy.holdDuration((it/100f).roundToInt()*100)},valueRange=HingePausePolicy.MIN_HOLD_MS.toFloat()..HingePausePolicy.MAX_HOLD_MS.toFloat(),steps=44,onValueChangeFinished={prefs.edit().putInt(HingePausePolicy.HOLD_KEY,holdToSettleMs).apply()})
  TextButton(onClick={holdToSettleMs=HingePausePolicy.DEFAULT_HOLD_MS;prefs.edit().putInt(HingePausePolicy.HOLD_KEY,holdToSettleMs).apply()}){Text("Reset hold delay")}
  Toggle("Resume paused animation after angle movement",resumePauseMovement,help="Off by default. After settling in Duo Mode, crossing 90° changes only the native screen; animation resumes on the next fold or unfold. Legacy modes resume animation across 90°. Turn on to resume after 5° of movement instead."){resumePauseMovement=it;booleanSetting(HingePausePolicy.RESUME_MOVEMENT_KEY,it)}
 }

 @Composable private fun Advanced(enabled: Boolean, open: (AdvancedPage) -> Unit) {
  SettingsCard("Animation styles", "") {
   OutlinedButton(onClick = { open(AdvancedPage.LEGACY) }) { Text("Legacy animation styles") }
  }
  SettingsCard("Diagnostics", "") {
   Button(onClick = { open(AdvancedPage.DIAGNOSTICS) }) { Text("Open diagnostics") }
  }
  var rotationRepair by remember{mutableStateOf("")}
  var repairingRotation by remember{mutableStateOf(false)}
  SettingsCard("Auto-rotate recovery","Screen stuck in portrait or landscape?"){
    Text("Turn off Enable animation on Home, then tap Repair auto-rotate. This enables auto-rotate on both screens. Requires authorized Shizuku or root.",style=MaterialTheme.typography.bodySmall)
    OutlinedButton(enabled=!enabled && !repairingRotation,onClick={
     repairingRotation=true;rotationRepair="Releasing rotation overrides…"
     FoldSettingsClient.request(this@MainActivity,"rotation_repair",null){result->
      repairingRotation=false
      rotationRepair=if(result.getBoolean("ok"))result.getString("value") ?: "Auto-rotate repaired" else result.getString("error") ?: "Repair not verified; retry with animation off"
      RecoveryLog.add(rotationRepair)
     }
    }){Text("Repair auto-rotate")}
    if(rotationRepair.isNotEmpty())Text(rotationRepair,style=MaterialTheme.typography.bodySmall)
  }
  SettingsCard("Notifications","Manage optional reminders and standalone background controls."){
   OutlinedButton(onClick={startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,packageName))}){Text("Android notification settings")}
  }
  ExpandableSettings("About Duo Fold Live") {
   if(!BuildConfig.IS_PLAY)SettingsCard("Support Duo Fold Live","Free, independent, and built with care for your Fold."){
    Text("Donations support development. All features remain free.")
    Button(onClick={SupportPrompts.open(this@MainActivity)}){Text("Support on Ko-fi")}
    InfoLabel("Support reminders","First shown after 3 days of successful use, then 7 days later, 14 days later, and every 30 days. You can snooze or stop reminders.")
   }
   Text("Duo Fold Live ${BuildConfig.VERSION_NAME} · Glass reference: chuspeeism/iphone-duo (MIT).",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
   Text("Duo Fold Live is an open-source project, provided “as is” without warranties. Use it at your own risk. To the extent permitted by applicable law, the authors and contributors are not liable for device damage, data loss, malfunctions, or other harm arising from its use. Not affiliated with or endorsed by Samsung.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
  }
 }
 @Composable private fun LegacyStyles(enabled: Boolean, foldingMode: String, selectStyle: (String) -> Unit) {
  SettingsCard("Animation style", "Change styles while fully folded or fully open. Shared glass controls are in Customize.") {
   val styles = listOf(FoldingModeSettings.LIVE, FoldingModeSettings.SCREENSHOT) +
    if (BuildConfig.DEBUG) listOf(FoldingModeSettings.LIVE_V3, FoldingModeSettings.SCREENSHOT_V2) else emptyList()
   Column(Modifier.selectableGroup()) {
    styles.forEach { mode ->
     Row(Modifier.fillMaxWidth().selectable(foldingMode == mode, role = Role.RadioButton, onClick = { selectStyle(mode) })
      .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
      RadioButton(selected = foldingMode == mode, onClick = null)
      Column(Modifier.weight(1f).padding(start = 12.dp)) {
       Text(styleLabel(mode), style = MaterialTheme.typography.titleMedium)
       Text(when (mode) {
        FoldingModeSettings.LIVE_V3 -> "Requests both panels during motion and moves the live app to the incoming screen after 30° of travel and a frame from the departing screen."
        FoldingModeSettings.SCREENSHOT_V2 -> "Animates the outgoing screenshot and live glass over the incoming app."
        FoldingModeSettings.SCREENSHOT -> "Animates app snapshots with Windowed Glass, then reveals the app on the selected screen."
        else -> "Animates live content as you fold between screens."
       }, style = MaterialTheme.typography.bodySmall)
      }
     }
    }
   }
  }
  if (foldingMode == FoldingModeSettings.LIVE_V2) return
  key(foldingMode) {
   var liveMirror by remember { mutableStateOf(prefs.getBoolean("cover_preview", true)) }
   ExpandableSettings("Settle and handoff") {
    PauseControls()
    if (foldingMode != FoldingModeSettings.LIVE_V3) HandoffAngle()
   }
   if (foldingMode == FoldingModeSettings.LIVE) {
    ExpandableSettings("Cover preview and reflection") {
     Toggle("Cover preview on inner screen", liveMirror) { liveMirror = it; booleanSetting("cover_preview", it) }
     var frostedReflection by remember{mutableStateOf(prefs.getBoolean("frosted_reflection",true))}
     InfoLabel("Left preview appearance","Animated Reflection mirrors the cover animation. Frosted Reflection uses a blurred mirror with less rendering work. Both keep the clean right preview and center blend.")
     for(frosted in listOf(true,false))TextButton(onClick={frostedReflection=frosted;booleanSetting("frosted_reflection",frosted)}){Text((if(frostedReflection==frosted)"✓ " else "")+if(frosted)"Frosted Reflection" else "Animated Reflection")}
    }
    ExpandableSettings("Legacy glass rendering experiments") {
     var renderOption by remember { mutableStateOf(GlassRenderOptions.mode(this@MainActivity)) }
     GlassRenderOptions.ids.forEachIndexed { index,id ->
      OutlinedButton(onClick={renderOption=id;prefs.edit().putString("glass_render_mode",id).apply();restart()}){Text((if(renderOption==id)"✓ " else "")+GlassRenderOptions.labels[index])}
     }
     var systemRadius by remember { mutableFloatStateOf(CompositorBlurRegions.radius(prefs.getFloat("notification_blur_radius",250f))) }
     InfoLabel("Notification blur radius · ${systemRadius.roundToInt()} px","For both Samsung experiments. Default 250 screen pixels, matching the captured notification background. Neutral background by default; optional Samsung adjustment is available below. Excludes notification-card color curves. Glass strength scales the radius.")
     Slider(value=systemRadius,onValueChange={systemRadius=it;prefs.edit().putFloat("notification_blur_radius",it).apply()},valueRange=0f..500f)
     TextButton(onClick={systemRadius=250f;prefs.edit().putFloat("notification_blur_radius",250f).apply()}){Text("Reset notification blur radius")}
     var blurAdjusted by remember { mutableStateOf(prefs.getBoolean("notification_blur_adjusted",false)) }
     var blurSolid by remember { mutableStateOf(prefs.getBoolean("notification_blur_solid_mask",false)) }
     Toggle("Samsung background adjustment · A/B test",blurAdjusted){blurAdjusted=it;prefs.edit().putBoolean("notification_blur_adjusted",it).apply()}
     Text("Turn off to test neutral blacks. On reproduces alpha.13. This changes only the Samsung blur experiment.",style=MaterialTheme.typography.bodySmall)
     Toggle("Solid blur mask · diagnostic",blurSolid){blurSolid=it;prefs.edit().putBoolean("notification_blur_solid_mask",it).apply()}
     Text("Off: broad, smooth feathering. On: same coverage and radius with full opacity, isolating edge mixing from the blur itself. A hard edge is expected in this test.",style=MaterialTheme.typography.bodySmall)
     var blurMeter by remember { mutableStateOf(GlassRenderOptions.blurMeters()) }
     OutlinedButton(onClick={blurMeter=GlassRenderOptions.blurMeters()}){Text("Refresh retained blur meters")}
     Text(blurMeter,style=MaterialTheme.typography.bodySmall)
     OutlinedButton(onClick={val report=GlassRenderOptions.report(this@MainActivity)+"\nSelected BG adjustment=$blurAdjusted; solid mask=$blurSolid; radius=$systemRadius screen px";getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Blur diagnostics",report))}){Text("Copy blur diagnostics")}
     Text("Live Screen Mode (Legacy) only. Normal remains the default. Both Samsung options use a wider moving sweep with a soft feathered edge: cover right edge across the screen; inner left edge toward the midpoint, keeping the right half clear. Notification blur + stretch retains projection. Android may suppress blur. These are visual experiments, not a proven speed improvement.",style=MaterialTheme.typography.bodySmall)
    }
   }
   if (foldingMode != FoldingModeSettings.LIVE_V3) ExpandableSettings("Black fade") {
    var fadeSmoothing by remember{mutableFloatStateOf(FadeSettings.smoothing(prefs.getFloat("fade_smoothing_ms",FadeSettings.DEFAULT_SMOOTHING)))}
    var fadeGradualness by remember{mutableFloatStateOf(FadeSettings.gradualness(prefs.getFloat("fade_gradualness",FadeSettings.DEFAULT_GRADUALNESS)))}
    InfoLabel("Black fade smoothing · ${fadeSmoothing.roundToInt()} ms","Smooths the black fade as the hinge moves. Higher values add more smoothing.")
    Slider(value=fadeSmoothing,onValueChange={fadeSmoothing=it},valueRange=0f..120f,onValueChangeFinished={prefs.edit().putFloat("fade_smoothing_ms",fadeSmoothing).apply()})

    InfoLabel("Black fade gradualness · ${(fadeGradualness*100).roundToInt()}%","0% gives a sharp fade. Higher values fade earlier and reveal the new screen more slowly.")
    Slider(value=fadeGradualness,onValueChange={fadeGradualness=it},valueRange=0f..1f,onValueChangeFinished={prefs.edit().putFloat("fade_gradualness",fadeGradualness).apply()})

    TextButton(onClick={fadeSmoothing=FadeSettings.DEFAULT_SMOOTHING;fadeGradualness=FadeSettings.DEFAULT_GRADUALNESS;prefs.edit().putFloat("fade_smoothing_ms",fadeSmoothing).putFloat("fade_gradualness",fadeGradualness).apply()}){Text("Reset black fade")}
   }
   if (FoldingModeSettings.isScreenshot(foldingMode)) ExpandableSettings("System bars") {
    var systemBarExperiment by remember{mutableIntStateOf(SystemBarExperimentPolicy.mode(prefs.getInt(SystemBarExperimentPolicy.KEY,0)))}
    InfoLabel("System bars · experimental","Choose one method at a time. Changes apply to the next fold animation. Turn all three off for normal behavior. A missing native bar may still appear only after the fold.")
    listOf(
     Triple(1,"Native system bars","Exposes the real bars when Android reports them ready on the primary screen. No copied bar images. Bars may remain missing until the screen becomes primary."),
     Triple(2,"Destination-only snapshots","Blends the incoming screen's own bars and taskbar into the animation, including glass and motion effects. Images refresh while Android prepares that screen; missing bars wait for Android. These images are not interactive."),
     Triple(3,"Per-screen cached snapshots","Remembers each screen's own bars for up to 5 minutes while this process runs. Fold and unfold once to populate both. Time, notifications and taskbar images can be stale; these images are not interactive.")
    ).forEach{(id,label,help)->Toggle(label,systemBarExperiment==id,help=help){on->systemBarExperiment=if(on)id else 0;prefs.edit().putInt(SystemBarExperimentPolicy.KEY,systemBarExperiment).apply();B8SystemBars.clearCache()}}
    TextButton(onClick={B8SystemBars.clearCache()}){Text("Clear cached system bars")}
   }
   ExpandableSettings("Legacy diagnostic tools") {
    OutlinedButton(onClick={startActivity(Intent(this@MainActivity,CameraContinuityActivity::class.java))}){Text("Camera-style continuity test")}
    OutlinedButton(onClick={val report=StandaloneService.instance?.screenshotReport()?:"Accessibility disconnected";getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Screenshot mode test",report));android.widget.Toast.makeText(this@MainActivity,"Screenshot report copied",android.widget.Toast.LENGTH_SHORT).show()}){Text("Copy screenshot mode test report")}
    if (FoldingModeSettings.isScreenshot(foldingMode)) {
    CompositionRecorder(false)
    Text("Incoming ghosting diagnostic",style=MaterialTheme.typography.titleMedium)
    Text("Duo Mode only. Choose a test, then fold/unfold in a fullscreen app. Raw capture shows the captured image without distortion. Solid magenta covers the animated region; text should not show through it. Return to Normal animation afterward. Resets when the app process restarts.",style=MaterialTheme.typography.bodySmall)
    IncomingGhostDiagnostic.labels.forEachIndexed { index,label ->
     OutlinedButton(onClick={IncomingGhostDiagnostic.select(index)}){Text((if(IncomingGhostDiagnostic.mode==index)"✓ " else "")+label)}
    }
    }
    if (foldingMode == FoldingModeSettings.LIVE) {
    Text("Screen continuity test",style=MaterialTheme.typography.titleMedium)
    Text("Arm, return to Home or the app you want to test, fully close, then unfold within 30 seconds. During the 20-second hold, opening past 98° tries moving real content to the inner display. The inner animation uses the transferred app. Check that content stays visible, with full-size layout, touch and navigation. Folding below 94° returns content; only one transfer per test. Temporarily requests system navigation on the inner display; restores the prior display policy after the test. Samsung may reject Home routing. Exit may still flash. Copy the connection report afterward.",style=MaterialTheme.typography.bodySmall)
    OutlinedButton(enabled=enabled&&liveMirror&&foldingMode==FoldingModeSettings.LIVE,onClick={LiveAngles.startContinuityProbe()}){Text("Arm 20-second continuity test")}
    TextButton(onClick={LiveAngles.cancelContinuityProbe()}){Text("Stop continuity test")}
    Text(LiveAngles.continuityStatus,style=MaterialTheme.typography.bodySmall)
    }
   }
  }
 }

 @Composable private fun CompositionRecorder(v2Recording: Boolean) {
  val scope = rememberCoroutineScope()
  var exporting by remember { mutableStateOf(false) }
  val flashBusy by FlashCapture.running.collectAsState()
  Text(if(v2Recording)"Record one unfold and one fold with the app you want to test in front. The recorder samples the destination during startup, then alternates panels. The ZIP includes screen images and gaps where capture was unavailable. A camera is needed to measure light from the physical screen. Arming expires after 10 minutes."
   else "Arm the next six coordinated folds to capture both panels, then leave the phone in its final position for 10 seconds. The target is four images per panel per second during motion. Extract the ZIP and open review.html in a fold folder. Images contain screen content. Arming expires after 10 minutes.",style=MaterialTheme.typography.bodySmall)
  OutlinedButton(enabled=!flashBusy,onClick={CompositionDiagnostic.arm(this@MainActivity,v2Recording);android.widget.Toast.makeText(this@MainActivity,if(v2Recording)"Recording the next two Live V2 transitions" else "Image diagnostic armed for six folds",android.widget.Toast.LENGTH_SHORT).show()}){Text(if(v2Recording)"Record next 2 Live V2 transitions" else "Arm next 6 folds")}
  OutlinedButton(enabled=!exporting,onClick={scope.launch{exporting=true;try{
   val saved=withContext(Dispatchers.IO){DiagnosticDownloads.save(this@MainActivity,CompositionDiagnostic.archive(this@MainActivity))}
   android.widget.Toast.makeText(this@MainActivity,"Saved to Downloads/DuoFoldLive: $saved",android.widget.Toast.LENGTH_LONG).show()
  }catch(e:Exception){android.widget.Toast.makeText(this@MainActivity,"ZIP not saved: ${e.message}",android.widget.Toast.LENGTH_LONG).show()}finally{exporting=false}}}){Text("Save ZIP to Downloads")}
  OutlinedButton(enabled=!exporting,onClick={scope.launch{exporting=true;try{val intent=withContext(Dispatchers.IO){CompositionDiagnostic.export(this@MainActivity)};startActivity(intent)}catch(e:Exception){android.widget.Toast.makeText(this@MainActivity,e.message,android.widget.Toast.LENGTH_LONG).show()}finally{exporting=false}}}){Text("Share composition images")}
  TextButton(enabled=!flashBusy,onClick={CompositionDiagnostic.clear(this@MainActivity)}){Text("Clear composition images")}
 }

 @Composable private fun Diagnostics(foldingMode: String) {
  val baseViewConfiguration = LocalViewConfiguration.current
  val earlyHandoff = prefs.getBoolean(FoldingModeSettings.EARLY_HANDOFF_KEY, true)
  val followNative = prefs.getBoolean(FoldingModeSettings.FOLLOW_NATIVE_KEY, true)
  val liveMirror = prefs.getBoolean("cover_preview", true)
  SettingsCard("Fold report","After a glitch, copy the recent fold history. Each mode has its own timeline."){
   Button(onClick={copyStatusReport()}){Text("Copy status report")}
   var options by remember { mutableStateOf(false) }
   TextButton(onClick={options=!options}){ Text(if(options) "Report sections ▴" else "Report sections ▾") }
   if(options) FoldReportHistory.Section.values().forEach { section ->
    var included by remember(section){mutableStateOf(prefs.getBoolean(section.key,section.initial))}
    Toggle(section.label,included){included=it;prefs.edit().putBoolean(section.key,it).apply()}
   }
   if(options) Text("Detailed hinge movement is recorded while selected.",style=MaterialTheme.typography.bodySmall)
  }
  if (foldingMode == FoldingModeSettings.LIVE_V2 || foldingMode == FoldingModeSettings.LIVE) {
   SettingsCard("Frame pacing and flash capture", "") {
    key(foldingMode) { androidx.compose.ui.viewinterop.AndroidView(factory = { FlashCapturePanel(it, true) }, modifier = Modifier.fillMaxWidth()) }
    if (foldingMode == FoldingModeSettings.LIVE_V2 && earlyHandoff &&
     (android.os.Build.VERSION.SDK_INT < 35 || !liveMirror || !followNative)) CompositionRecorder(true)
   }
  }
  ExpandableSettings("Sensors and wallpaper tools") {
   Text(GlassFrames.status,style=MaterialTheme.typography.bodySmall)
   Text(HandoffFrames.status,style=MaterialTheme.typography.bodySmall)
   OutlinedButton(onClick={startActivity(Intent(this@MainActivity,WallpaperTestActivity::class.java))}){Text("Photo wallpaper hinge test")}
   OutlinedButton(onClick={startActivity(Intent(this@MainActivity,FoldProbeActivity::class.java))}){Text("Sensor & display diagnostics")}
     Text(FoldAwakeDefault.status,style=MaterialTheme.typography.bodySmall)
   Text(LiveAngles.rotationHold,style=MaterialTheme.typography.bodySmall)
   OutlinedButton(onClick={startActivity(Intent(this@MainActivity,org.duofold.live.wallpaperlayer.WallpaperActivity::class.java).putExtra("developer",true))}){Text("Wallpaper developer settings")}
   if(!BuildConfig.IS_PLAY)OutlinedButton(onClick={val sent=SupportPrompts.notify(this@MainActivity);android.widget.Toast.makeText(this@MainActivity,if(sent)"Preview notification sent; reminder schedule unchanged" else "Allow support notifications in Android settings",android.widget.Toast.LENGTH_LONG).show()}){Text("Preview support notification")}
  }
  ExpandableSettings("Wallpaper before unlock") {
   androidx.compose.ui.viewinterop.AndroidView(factory = { FlashCapturePanel(it, false) }, modifier = Modifier.fillMaxWidth())
   var wakePhotoTest by remember { mutableStateOf(org.duofold.live.wallpaperlayer.WakePreparationTest.enabled(this@MainActivity)) }
   val wakeViewConfiguration=remember(baseViewConfiguration){object:ViewConfiguration by baseViewConfiguration{override val longPressTimeoutMillis=3000L}}
   CompositionLocalProvider(LocalViewConfiguration provides wakeViewConfiguration){
    Row(Modifier.fillMaxWidth().combinedClickable(
     onClick={if(!wakePhotoTest){wakePhotoTest=true;prefs.edit().putBoolean(org.duofold.live.wallpaperlayer.WakePreparationTest.KEY,true).apply()}else android.widget.Toast.makeText(this@MainActivity,"Hold for 3 seconds to turn off",android.widget.Toast.LENGTH_SHORT).show()},
     onLongClick=if(wakePhotoTest){{wakePhotoTest=false;prefs.edit().putBoolean(org.duofold.live.wallpaperlayer.WakePreparationTest.KEY,false).apply()}}else null,
     onLongClickLabel="Turn off wallpaper wake preparation",
     role=androidx.compose.ui.semantics.Role.Switch
    ).semantics{stateDescription=if(wakePhotoTest)"On" else "Off"},verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
     Text("Prepare custom wallpaper before unlock",Modifier.weight(1f))
     Switch(checked=wakePhotoTest,onCheckedChange=null)
    }
   }
   Text("On by default when custom wallpaper is enabled. Keeps your photo ready beneath the lock-screen interface for unlocking. Developer override: hold the toggle for 3 seconds to turn off; tap to turn it back on. Saved lock-screen wallpaper is unchanged.",style=MaterialTheme.typography.bodySmall)
   OutlinedButton(onClick={val report=org.duofold.live.wallpaperlayer.WakePreparationTest.report(this@MainActivity);(getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Wallpaper wake test",report));android.widget.Toast.makeText(this@MainActivity,"Wallpaper wake report copied",android.widget.Toast.LENGTH_SHORT).show()}){Text("Copy wallpaper wake test report")}
  }
 }
}

private fun styleLabel(mode: String): String = when (mode) {
 FoldingModeSettings.LIVE_V2 -> FoldingModeSettings.LIVE_V2_LABEL
 FoldingModeSettings.LIVE_V3 -> FoldingModeSettings.LIVE_V3_LABEL
 FoldingModeSettings.SCREENSHOT_V2 -> FoldingModeSettings.SCREENSHOT_V2_LABEL
 FoldingModeSettings.LIVE -> FoldingModeSettings.LIVE_LABEL
 else -> FoldingModeSettings.DUO_LABEL
}

@Composable private fun ExpandableSettings(title: String, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
 var open by rememberSaveable { mutableStateOf(initiallyOpen) }
 Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
  TextButton(modifier = Modifier.fillMaxWidth().semantics { stateDescription = if (open) "Expanded" else "Collapsed" },
   onClick = { open = !open }) {
   Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
    Text(if (open) "−" else "+", modifier = Modifier.clearAndSetSemantics {})
   }
  }
  if (open) Column(Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
   verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
 }
}
@Composable internal fun SettingsCard(title:String,subtitle:String,content:@Composable ColumnScope.()->Unit){
 Card(shape=RoundedCornerShape(28.dp),colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surface),border=androidx.compose.foundation.BorderStroke(1.dp,MaterialTheme.colorScheme.outlineVariant.copy(alpha=.5f)),modifier=Modifier.fillMaxWidth()){
  Column(Modifier.padding(22.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
   Text(title,style=MaterialTheme.typography.titleLarge);if(subtitle.isNotEmpty())Text(subtitle,style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant);content()
  }
 }
}
@Composable private fun InfoLabel(label:String,help:String,modifier:Modifier=Modifier){
 var show by remember{mutableStateOf(false)}
 Row(modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.Top){
  Text(label,Modifier.weight(1f).padding(top=12.dp))
  TextButton(onClick={show=true},modifier=Modifier.semantics{contentDescription="More information: $label"}){Text("ⓘ")}
 }
 if(show)AlertDialog(onDismissRequest={show=false},title={Text(label)},text={Column(Modifier.verticalScroll(rememberScrollState())){Text(help)}},confirmButton={TextButton(onClick={show=false}){Text("Done")}})
}
@Composable private fun Toggle(label: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) {
 Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
  .heightIn(min = 48.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
  verticalAlignment = Alignment.CenterVertically) {
  if (help == null) Text(label, Modifier.weight(1f))
  else InfoLabel(label, help, Modifier.weight(1f))
  Switch(checked = checked, onCheckedChange = null)
 }
}
