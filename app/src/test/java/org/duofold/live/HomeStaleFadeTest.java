package org.duofold.live;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;

/** Home-only handling of faded windows in the Home task.
 * Real case: after lock/unlock GoogleDiscoverWindow (a Google overlay, not an activity) stayed on screen at
 * mShownAlpha=0.0, so every Home capture was rejected and the transitions waited or never ran.
 * 1) A fully transparent non-activity overlay is ignored at once: it adds nothing to the screenshot.
 * 2) Any other faded window (an activity window, a partial alpha) is still rejected as a possible transition,
 *    and is treated as stale only after the same window has stayed faded for STALE_FADE_MS.
 * Apps keep their existing strict checks. */
public class HomeStaleFadeTest {
 private static final String READY="READY; HAS_DRAWN";
 private static final String LAUNCHER="Window{aaa u0 com.sec.android.app.launcher/com.honeyspace.ui.honeypots.homescreen.HomeScreenActivity}";
 private static final String DISCOVER="Window{7d33d46 u0 GoogleDiscoverWindow}";
 private static final String OTHER_ACTIVITY="Window{bbb u0 com.google.android.googlequicksearchbox/com.google.android.apps.search.SearchActivity}";
 @Before public void clean(){HomeWindowEvidence.resetFade();}

 private String win(int n,String token,int uid,String extra){
  return "Window #"+n+" "+token+":\n mDisplayId=0 taskId=42 mOwnerUid="+uid+"\n mHasSurface=true isReadyForDisplay()=true\n isOnScreen=true mDrawState=HAS_DRAWN\n "+extra+"\n";
 }
 private String home(String extra){return win(1,"Window{home u0 launcher/Launcher}",10100,extra);}
 private String guard(String dump,long t){return HomeWindowEvidence.guard(EndpointWindowState.blocks(dump),42,0,t);}
 /** The real failure: healthy launcher plus the Google overlay stuck at alpha 0. */
 private String stuckDiscover(){return win(1,LAUNCHER,10100,"mAlpha=1.0 mLastAlpha=1.0 mShownAlpha=1.0")+win(2,DISCOVER,10200,"mAlpha=1.0 mLastAlpha=1.0 mShownAlpha=0.0");}
 /** A faded window that must NOT be ignored at once: a second activity window of another app. */
 private String fadedActivity(){return win(1,LAUNCHER,10100,"mShownAlpha=1.0")+win(2,OTHER_ACTIVITY,10200,"mShownAlpha=0.0");}

 // ---- fully transparent overlays are ignored immediately
 @Test public void transparentGoogleOverlayDoesNotBlockHomeCapture(){
  String dump=stuckDiscover();
  assertEquals(READY,guard(dump,0));
  assertFalse(HomeWindowEvidence.staleFade(42));
 }
 @Test public void homeIdentityIgnoresTheTransparentOverlayAtOnce(){
  String[] w=EndpointWindowState.blocks(stuckDiscover());
  AppCaptureIdentity id=AppCaptureIdentity.readGuardedHome(w,42,0);
  assertEquals(10100,id.uid); // the Google-owned overlay does not make the owner ambiguous
  assertFalse(id.windows,id.windows.contains("7d33d46"));
  id.requireSame(AppCaptureIdentity.readGuardedHome(w,42,0));
 }
 @Test public void appIdentityStaysStrictAboutTheSameOverlay(){
  try{AppCaptureIdentity.readGuarded(EndpointWindowState.blocks(stuckDiscover()),42,0);fail();}
  catch(IllegalStateException e){assertEquals("APP_WINDOW_INVISIBLE",e.getMessage());}
 }
 @Test public void overlayThatIsOnlyPartlyFadedIsStillRejected(){
  String dump=win(1,LAUNCHER,10100,"mShownAlpha=1.0")+win(2,DISCOVER,10200,"mShownAlpha=0.3");
  assertTrue(guard(dump,0).startsWith("HOME_WINDOW_FADED"));
 }
 @Test public void transparentActivityWindowIsNeverIgnored(){
  String g=guard(fadedActivity(),0);
  assertTrue(g,g.startsWith("HOME_WINDOW_FADED mShownAlpha=0.0"));
  assertTrue(g,g.contains("window="+OTHER_ACTIVITY));
  assertFalse(HomeWindowEvidence.invisibleOverlay(win(1,LAUNCHER,10100,"mShownAlpha=0.0")));
 }
 @Test public void overlayRuleNeedsAMeasuredAlpha(){
  assertTrue(HomeWindowEvidence.invisibleOverlay(win(1,DISCOVER,10200,"mShownAlpha=0.0")));
  assertFalse(HomeWindowEvidence.invisibleOverlay(win(1,DISCOVER,10200,"mAlpha=0.0"))); // no mShownAlpha
  assertFalse(HomeWindowEvidence.invisibleOverlay(win(1,DISCOVER,10200,"mShownAlpha=1.0")));
  assertFalse(HomeWindowEvidence.invisibleOverlay(win(1,DISCOVER,10200,"mShownAlpha=NaN")));
 }

 // ---- other faded windows: rejected until the same window has stayed faded for STALE_FADE_MS
 @Test public void fadedWindowIsRejectedUntilItHasPersistedLongEnough(){
  String dump=fadedActivity();
  for(long t:new long[]{0,250,500,750,999})assertTrue("t="+t,guard(dump,t).startsWith("HOME_WINDOW_FADED"));
  assertEquals(READY,guard(dump,1000));
  assertEquals(READY,guard(dump,1050));
 }
 @Test public void staleStateSurvivesBetweenFoldSessions(){
  String dump=fadedActivity();
  assertTrue(guard(dump,0).startsWith("HOME_WINDOW_FADED"));
  assertTrue(guard(dump,500).startsWith("HOME_WINDOW_FADED"));
  assertEquals(READY,guard(dump,30_000));
  assertEquals(READY,guard(dump,90_000));
 }
 @Test public void aDifferentFadedWindowRestartsTheClock(){
  String a=fadedActivity(),b=win(1,LAUNCHER,10100,"mShownAlpha=1.0")+win(2,"Window{ccc u0 com.other/com.other.Main}",10300,"mShownAlpha=0.0");
  guard(a,0);guard(a,500);
  assertTrue(guard(b,600).startsWith("HOME_WINDOW_FADED"));
  assertTrue(guard(b,1500).startsWith("HOME_WINDOW_FADED"));
  assertEquals(READY,guard(b,1600));
 }
 @Test public void anyHealthyObservationResetsTheClock(){
  String faded=fadedActivity(),opaque=home("mShownAlpha=1.0");
  guard(faded,0);guard(faded,500);
  assertEquals(READY,guard(opaque,600));
  assertTrue(guard(faded,700).startsWith("HOME_WINDOW_FADED"));
  assertTrue(guard(faded,1699).startsWith("HOME_WINDOW_FADED"));
  assertEquals(READY,guard(faded,1700));
 }
 @Test public void transitionNeverBecomesStale(){
  String dump=home("mEnteringAnimation=true");
  for(long t=0;t<=6000;t+=250)assertEquals("HOME_TRANSITION_ACTIVE",guard(dump,t));
 }
 @Test public void otherTaskDoesNotInheritStaleness(){
  String dump=fadedActivity();
  guard(dump,0);assertEquals(READY,guard(dump,1000));
  assertFalse(HomeWindowEvidence.staleFade(43));
  assertNull(HomeWindowEvidence.staleWindow(43));
  assertEquals(OTHER_ACTIVITY,HomeWindowEvidence.staleWindow(42));
 }
 @Test public void homeIdentityIgnoresAStaleWindowOnlyAfterPersistence(){
  String dump=fadedActivity();String[] w=EndpointWindowState.blocks(dump);
  guard(dump,0);
  try{AppCaptureIdentity.readGuardedHome(w,42,0);fail();}catch(IllegalStateException e){assertEquals("APP_WINDOW_INVISIBLE",e.getMessage());}
  guard(dump,1000);
  AppCaptureIdentity id=AppCaptureIdentity.readGuardedHome(w,42,0);
  assertEquals(10100,id.uid);
  assertFalse(id.windows,id.windows.contains("bbb"));
 }
 @Test public void appIdentityStaysStrictEvenWhenHomeIsStale(){
  String dump=fadedActivity();String[] w=EndpointWindowState.blocks(dump);
  guard(dump,0);guard(dump,1000);
  assertTrue(HomeWindowEvidence.staleFade(42));
  try{AppCaptureIdentity.readGuarded(w,42,0);fail();}catch(IllegalStateException e){assertEquals("APP_WINDOW_INVISIBLE",e.getMessage());}
 }
 @Test public void healthyHomeIsUnaffected(){
  String dump=home("mShownAlpha=1.0 mAlpha=1.0 mLastAlpha=1.0");
  for(long t=0;t<=5000;t+=500)assertEquals(READY,guard(dump,t));
  assertFalse(HomeWindowEvidence.staleFade(42));
  assertNull(HomeWindowEvidence.staleWindow(42));
  assertEquals(10100,AppCaptureIdentity.readGuardedHome(EndpointWindowState.blocks(dump),42,0).uid);
 }
}
