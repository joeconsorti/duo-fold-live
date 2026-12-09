package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class AppCaptureBandsTest {
 @Test public void reportedAlpha6DestinationImagesCannotBecomeTheRetainedSnapshot(){
  AppCaptureBands source=AppCaptureBands.sample(2448,1848,(x,y)->0xff4488cc);
  assertTrue(source.opaqueReference());
  // Both directions in the alpha.6 report, including the last 219/255 capture.
  for(int alpha:new int[]{206,213,219,224,230,237,243}){
   AppCaptureBands candidate=AppCaptureBands.sample(1248,1972,(x,y)->(alpha<<24)|0x4488cc);
   assertTrue("Retained fade at alpha="+alpha,candidate.fadedFromOpaque(source.opaqueReference()));
  }
 }
 @Test public void fadeRampKeepsSourceUntilAppAndBarsCanHaveMatchingOpacity(){
  B8IncomingCapturePolicy policy=new B8IncomingCapturePolicy();policy.reset(100);
  int retainedAlpha=255,accepted=0;long requested=100;
  for(int alpha:new int[]{30,73,128,170,219,243,251,253,255}){
   AppCaptureBands image=AppCaptureBands.sample(1248,1972,(x,y)->(alpha<<24)|0x4488cc);
   if(image.fadedFromOpaque(true)){
    requested=policy.nextEmptyRetryAt(false,"APP_CAPTURE_FADED",requested,requested+65);
   }else{
    assertEquals(B8IncomingCapturePolicy.ACCEPT,policy.evaluate(0,requested+65));
    retainedAlpha=alpha;accepted++;
   }
   assertEquals("App opacity must not be frozen below the opaque bars",255,retainedAlpha);
  }
  assertEquals(1,accepted);assertEquals(1,policy.attempts());
 }
 @Test public void settledDarkContentIsAllowedWithoutLiftingItsColors(){
  for(int alpha:new int[]{254,255})for(int rgb:new int[]{0,0x010203,0x808080,0xffffff}){
   AppCaptureBands image=AppCaptureBands.sample(100,100,(x,y)->(alpha<<24)|rgb);
   assertTrue(image.hasPixels);assertFalse(image.fadedFromOpaque(true));
  }
 }
 @Test public void contentWithNoOpaqueReferenceKeepsItsTransparency(){
  for(int alpha:new int[]{1,128,192,219,243,253}){
   AppCaptureBands image=AppCaptureBands.sample(100,100,(x,y)->(alpha<<24)|0x4488cc);
   assertFalse(image.fadedFromOpaque(false));
  }
 }
 @Test public void retryTimeoutCannotPromoteAFadedImageToDarkContentFallback(){
  B8IncomingCapturePolicy policy=new B8IncomingCapturePolicy();policy.reset(100);
  for(int i=0;i<20;i++){
   AppCaptureBands image=AppCaptureBands.sample(100,100,(x,y)->0xdb4488cc);
   assertTrue(image.fadedFromOpaque(true));
   long requested=100+i*200;
   policy.nextEmptyRetryAt(false,"APP_CAPTURE_FADED",requested,requested+65);
  }
  assertEquals(0,policy.attempts());
 }
 @Test public void twoRecordedYouTubeFadesRequireAnotherCapture(){
  for(int alpha:new int[]{15,49,191}){
   AppCaptureBands candidate=AppCaptureBands.sample(1248,1972,(x,y)->(alpha<<24)|0x4488cc);
   assertTrue(candidate.hasPixels);
   assertTrue(candidate.fadedFromOpaque(true));
   assertFalse(candidate.fadedFromOpaque(false));
   assertFalse(candidate.opaqueReference());
  }
  AppCaptureBands opaqueBlack=AppCaptureBands.sample(2448,1848,(x,y)->0xff000000);
  assertTrue(opaqueBlack.opaqueReference());
  assertFalse(opaqueBlack.fadedFromOpaque(true));
 }
 @Test public void aSingleTransparentRegionDoesNotRejectTheApp(){
  AppCaptureBands bars=AppCaptureBands.sample(100,100,(x,y)->y>=40&&y<60?0xff000000:0);
  assertFalse(bars.opaqueReference());
  assertFalse(bars.fadedFromOpaque(true));
 }
 @Test public void blackOpaqueContentAndTransparentInteriorStayDistinct(){
  AppCaptureBands black=AppCaptureBands.sample(100,100,(x,y)->0xff000000);
  assertTrue(black.hasPixels);
  assertTrue(black.report().contains("meanAlpha=255/255/255 visibleMeanLuma=0/0/0"));
  AppCaptureBands missing=AppCaptureBands.sample(100,100,(x,y)->y>=40&&y<60?0:0xff808080);
  assertTrue(missing.hasPixels);
  assertTrue(missing.report().contains("meanAlpha=255/0/255 visibleMeanLuma=128/-1/128"));
  assertFalse(AppCaptureBands.sample(100,100,(x,y)->0).hasPixels);
 }
}
