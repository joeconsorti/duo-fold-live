package org.duofold.live.wallpaperlayer;
import org.junit.Test;
import static org.junit.Assert.*;
public class HomePhotoPolicyTest {
 @Test public void resolvedHomeAndAliasQualifyButRecentsInTheLauncherDoesNot(){
  String pkg="com.sec.android.app.launcher";
  assertTrue(HomePhotoPolicy.homeActivity(pkg,".Home",".Launcher",pkg,pkg+".Home"));
  assertTrue(HomePhotoPolicy.homeActivity(pkg,".Home",".Launcher",pkg,pkg+".Launcher"));
  assertFalse(HomePhotoPolicy.homeActivity(pkg,".Home",".Launcher",pkg,pkg+".Recents"));
  assertFalse(HomePhotoPolicy.homeActivity(pkg,".Home",".Launcher","other",pkg+".Home"));
  assertFalse(HomePhotoPolicy.homeActivity(pkg,".Home",null,pkg,null));
 }
 @Test public void rejectsBackOffFromHalfASecondToTwoSeconds(){
  assertEquals(500,HomePhotoPolicy.reattachDelay(1));assertEquals(1000,HomePhotoPolicy.reattachDelay(2));
  assertEquals(2000,HomePhotoPolicy.reattachDelay(3));assertEquals(2000,HomePhotoPolicy.reattachDelay(80));
 }
 @Test public void acceptsHomeWithSystemBarInsetsOnBothPanels(){assertTrue(HomePhotoPolicy.accepts(1248,1780,1248,1972));assertTrue(HomePhotoPolicy.accepts(2448,1710,2448,1848));}
 @Test public void rejectsPopupsAndPartialWindows(){assertFalse(HomePhotoPolicy.accepts(800,700,1248,1972));assertFalse(HomePhotoPolicy.accepts(1248,900,1248,1972));}
 @Test public void rejectsStaleGeometryAfterPanelRemap(){assertFalse(HomePhotoPolicy.accepts(2448,1848,1248,1972));assertFalse(HomePhotoPolicy.accepts(1248,1972,2448,1848));}
 @Test public void rejectsMissingOrInvalidDimensions(){assertFalse(HomePhotoPolicy.accepts(0,0,1248,1972));assertFalse(HomePhotoPolicy.accepts(1248,1972,0,0));}
}
