package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;
public class LiveV2SourcePolicyTest {
 @Test public void frameCanOnlyReturnToTheSamePhysicalScreenInItsCaptureGeometry(){
  assertTrue(LiveV2SourcePolicy.samePanel("local:42","local:42",2448,1848,0,2448,1848,0));
  assertFalse(LiveV2SourcePolicy.samePanel("local:43","local:42",2448,1848,0,2448,1848,0));
  assertFalse(LiveV2SourcePolicy.samePanel("unknown","unknown",2448,1848,0,2448,1848,0));
  assertFalse(LiveV2SourcePolicy.samePanel("local:","local:",2448,1848,0,2448,1848,0));
  assertFalse(LiveV2SourcePolicy.samePanel("local:x1","local:x1",2448,1848,0,2448,1848,0));
  assertFalse(LiveV2SourcePolicy.samePanel("local:42","local:42",2448,1848,0,1248,1972,0));
  assertFalse(LiveV2SourcePolicy.samePanel("local:43","local:43",1248,1972,0,1248,1972,2));
  assertTrue(LiveV2SourcePolicy.samePanel("local:43","local:43",1972,1248,3,1972,1248,3));
 }
 @Test public void onlyAPromptImageFromThisMovementIsAdmitted(){
  assertFalse(LiveV2SourcePolicy.freshCapture(0,1020,1030));
  assertFalse(LiveV2SourcePolicy.freshCapture(1000,999,1030));
  assertFalse(LiveV2SourcePolicy.freshCapture(1000,1040,1030));
  assertFalse(LiveV2SourcePolicy.freshCapture(1000,1030,1351));
  assertTrue(LiveV2SourcePolicy.freshCapture(1000,1040,1262));
 }
 @Test public void onlyTheFirstFreshIncomingPrimaryCanPassTheDisplayQueue(){
  for(int source:new int[]{0,1}){
   int target=1-source;
   assertTrue(LiveV2SourcePolicy.firstDestinationCapture(1000,900,1040,1060,1800,0,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,1000,1040,1060,1800,0,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1040,1060,1800,0,source,source));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1040,1060,1800,1,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,999,1060,1800,0,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1040,1030,1800,0,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1040,1391,1800,0,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1580,1800,1800,0,source,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1040,1060,1800,0,-1,target));
   assertFalse(LiveV2SourcePolicy.firstDestinationCapture(1000,0,1040,1060,1800,0,source,-1));
  }
 }
 @Test public void nativeRolesCannotBeReversedByStaleLogicalGeometry(){
  String cover="local:43",inner="local:42";
  for(String[] roles:new String[][]{{cover,inner},{cover,""},{"",inner}}){
   assertTrue(LiveV2SourcePolicy.matchesNativePanels(cover,inner,roles[0],roles[1]));
   assertFalse(LiveV2SourcePolicy.matchesNativePanels(inner,cover,roles[0],roles[1]));
   assertFalse(LiveV2SourcePolicy.matchesNativePanels(cover,cover,roles[0],roles[1]));
  }
  assertFalse(LiveV2SourcePolicy.matchesNativePanels(cover,inner,"",""));
  assertFalse(LiveV2SourcePolicy.matchesNativePanels(null,inner,"",inner));
  assertFalse(LiveV2SourcePolicy.matchesNativePanels(cover,"unknown",cover,""));
 }
 @Test public void legacyCoverPreviewAndReflectionMeetAtTheSameSeam(){
  float[] right=LiveMirrorLayout.coverOnInner(1248,1972,0,2448,1848,0,false);
  float[] left=LiveMirrorLayout.coverOnInner(1248,1972,0,2448,1848,0,true);
  assertEquals(right[4],left[4],.001f);
  assertEquals(2448,right[4]+1248*right[0],.01f);
  assertEquals(0,left[4]+1248*left[0],.01f);
  for(int sr=0;sr<4;sr++)for(int dr=0;dr<4;dr++)if(sr!=0||dr!=0){
   for(boolean reflected:new boolean[]{false,true})assertArrayEquals(LandscapePreviewLayout.transform(1972,1248,sr,1848,2448,dr,reflected),LiveMirrorLayout.coverOnInner(1972,1248,sr,1848,2448,dr,reflected),.01f);
  }
 }
}
