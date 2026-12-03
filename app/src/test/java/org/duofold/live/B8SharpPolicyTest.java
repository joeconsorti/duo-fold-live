package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;

public class B8SharpPolicyTest {
 private static final String INNER="local:111",COVER="local:222";
 @Test public void samePanelSizeAndRotationIsUsable(){
  assertTrue(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,2184,1968,0,true,5_000));
 }
 @Test public void otherPanelIsRejected(){
  assertFalse(B8SharpPolicy.usable(INNER,2184,1968,0,COVER,2184,1968,0,true,5_000));
 }
 @Test public void otherSizeOrRotationIsRejected(){
  assertFalse(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,1080,2520,0,true,5_000));
  assertFalse(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,2184,1968,1,true,5_000));
 }
 @Test public void onlyHomeImagesAreUsed(){
  assertFalse(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,2184,1968,0,false,5_000));
 }
 @Test public void tooOldIsRejected(){
  assertTrue(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,2184,1968,0,true,B8SharpPolicy.MAX_AGE_MS));
  assertFalse(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,2184,1968,0,true,B8SharpPolicy.MAX_AGE_MS+1));
  assertFalse(B8SharpPolicy.usable(INNER,2184,1968,0,INNER,2184,1968,0,true,-1));
 }
 @Test public void unknownPanelIsRejected(){
  assertFalse(B8SharpPolicy.usable("unknown",2184,1968,0,"unknown",2184,1968,0,true,1));
 }
}
