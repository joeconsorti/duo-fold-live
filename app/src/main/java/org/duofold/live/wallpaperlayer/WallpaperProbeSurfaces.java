package org.duofold.live.wallpaperlayer;
import android.app.Activity;
import android.app.KeyguardManager;
import android.graphics.PixelFormat;
import android.graphics.Color;
import android.util.TypedValue;
import android.view.*;
import java.util.*;
import java.lang.ref.WeakReference;
/** Main-thread registry of our photo leaves only. Never excludes Samsung parents or anchors. */
public final class WallpaperProbeSurfaces {
 static LayerHost host;
 static SettledPhotoPanels settled;
 /** Main-looper handoff from the native V2 reader. Retain the pair for a late photo host. */
 public static void settledPanels(String activePhysical, String parkedPhysical) {
  if (settled != null && settled.matches(activePhysical, parkedPhysical)) return;
  SettledPhotoPanels next = SettledPhotoPanels.from(activePhysical, parkedPhysical);
  if (settled == null && next == null) return;
  settled = next;
  if (host != null && host.running) host.settledPanelsChanged();
 }

 private static WeakReference<Activity> settingsWindow = new WeakReference<>(null);

 public static void settingsResumed(Activity activity) {
  if (settingsWindow.get() != activity && host != null) host.settingsDeparted();
  settingsWindow = new WeakReference<>(activity);
 }

 public static void settingsPaused(Activity activity) {
  if (settingsWindow.get() != activity) return;
  settingsWindow.clear();
  if (host != null) host.settingsDeparted();
 }

 public static void settingsWindowingChanged(Activity activity) {
  if (settingsWindow.get() == activity && activity.isInMultiWindowMode() && host != null)
   host.settingsDeparted();
 }

 static final String FOCUSED_SETTINGS = "focused opaque Duo settings";
 static String settingsEvidence() {
  Activity activity = settingsWindow.get();
  if (activity == null || activity.isFinishing() || activity.isDestroyed()) return "settings inactive";
  if (activity.isInMultiWindowMode() || activity.isInPictureInPictureMode()) return "windowed settings";
  if (!activity.hasWindowFocus()) return "settings lacks focus";
  if (activity.getSystemService(KeyguardManager.class).isKeyguardLocked()) return "keyguard locked";
  Window window = activity.getWindow();
  View decor = window.peekDecorView();
  WindowManager.LayoutParams lp = window.getAttributes();
  if (decor == null || !decor.isShown() || decor.getWindowVisibility() != View.VISIBLE ||
      decor.getDisplay() == null || decor.getDisplay().getDisplayId() != Display.DEFAULT_DISPLAY)
   return "settings outside visible primary";
  if (lp.width != WindowManager.LayoutParams.MATCH_PARENT || lp.height != WindowManager.LayoutParams.MATCH_PARENT ||
      lp.alpha != 1f || (lp.flags & WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER) != 0)
   return "settings window permits backdrop";
  if (decor.getBackground() != null && decor.getBackground().getOpacity() == PixelFormat.OPAQUE) return FOCUSED_SETTINGS;
  // Decor may wrap the activity background in a system-bar inset drawable.
  // MainActivity uses its theme's solid background and never replaces it.
  TypedValue background = new TypedValue();
  if (activity.getTheme().resolveAttribute(android.R.attr.windowBackground, background, true) &&
      background.type >= TypedValue.TYPE_FIRST_COLOR_INT && background.type <= TypedValue.TYPE_LAST_COLOR_INT &&
      Color.alpha(background.data) == 255) return FOCUSED_SETTINGS;
  return "settings opacity unknown";
 }
 static void foreground(HomePhotoLayer observer,boolean opaque,long sampled){
  if(host!=null&&host.running&&host.homePhoto==observer)host.appForeground(opaque,sampled);
 }
 static void uncertainForeground(HomePhotoLayer observer,long sampled){
  if(host!=null&&host.running&&host.homePhoto==observer)host.uncertainForeground(sampled);
 }
 /** Called on the app main looper, also used by its registered photo host. */
 public static String backdropState(){
  return host!=null&&host.running?host.backdropState():"host unavailable";
 }
 public static void appHandoff(long leg,long until,boolean previewReady){
  if(host!=null&&host.running)host.appHandoff(leg,until,previewReady);
 }
 public static SurfaceControl[] captureExclusions() throws Exception {
  if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())throw new IllegalStateException("Main thread required");
  return host==null||!host.running ? new SurfaceControl[0] : snapshot();
 }
 public static SurfaceControl[] snapshot() throws Exception {
  if(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())throw new IllegalStateException("Main thread required");
  LayerHost h=host;if(h==null||!h.running)throw new IllegalStateException("Wallpaper host unavailable");
  ArrayList<SurfaceControl> out=new ArrayList<>();
  if(h.nativePhoto!=null)for(NativePhotoLayer.Entry e:h.nativePhoto.layers.values()){add(out,e.child);if(e.wake!=null)add(out,e.wake);}
  if(h.homePhoto!=null){for(HomePhotoLayer.Entry e:h.homePhoto.entries.values())if(e.photo!=null)add(out,e.photo);for(HomePhotoLayer.Entry e:h.homePhoto.bridges.values())if(e.photo!=null)add(out,e.photo);}
  for(LayerHost.Panel p:h.panels.values()){
   Object root=View.class.getDeclaredMethod("getViewRootImpl").invoke(p.view);
   SurfaceControl surface=root==null?null:(SurfaceControl)root.getClass().getMethod("getSurfaceControl").invoke(root);
   // WindowManager may destroy an invisible parked window's surface. A valid
   // retiring surface is still excluded until SurfaceFlinger releases it.
   if(h.secondaryParked&&p==h.panels.get(1)&&(surface==null||!surface.isValid()))continue;
   add(out,surface);
  }
  if(out.isEmpty()||out.size()>48)throw new IllegalStateException("Incomplete/oversized wallpaper surface set");
  return out.toArray(new SurfaceControl[0]);
 }
 private static void add(List<SurfaceControl> out,SurfaceControl s){if(s==null||!s.isValid())throw new IllegalStateException("Wallpaper surface changed");out.add(s);}
}
