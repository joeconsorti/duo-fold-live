package org.duofold.live.wallpaperlayer;
import org.junit.Test;
import static org.junit.Assert.*;
public class WakeHomeHandoffPolicyTest {
 @Test public void preparationCannotReleaseTheBridgeOnUnlock(){
  WakeHomeHandoffPolicy.Attachment window=new WakeHomeHandoffPolicy.Attachment();
  window.attached(4,true);window.committed(4,true);
  assertTrue(window.ready(4,true));assertFalse(window.ready(4,false));
  window.committed(4,false);assertFalse(window.ready(4,false));
  window.attached(4,false);assertFalse(window.ready(4,false));
  window.committed(4,false);assertTrue(window.ready(4,false));
  assertFalse(window.ready(5,true));assertFalse(window.ready(5,false));
  window.attached(5,true);window.committed(4,true);
  assertFalse(window.ready(5,true));
 }
 @Test public void samePhysicalWindowMustBeEligibleWhileLocked(){
  for(boolean prepare:new boolean[]{false,true})for(boolean eligible:new boolean[]{false,true})
   for(boolean match:new boolean[]{false,true}){
    assertEquals(match&&prepare&&eligible,WakeHomeHandoffPolicy.canAttach(true,prepare,eligible,match));
    assertEquals(match,WakeHomeHandoffPolicy.canAttach(false,prepare,eligible,match));
   }
 }
 @Test public void requiresBothCommitAndRecentHome(){assertFalse(WakeHomeHandoffPolicy.ready(false,100,101));assertFalse(WakeHomeHandoffPolicy.ready(true,-1,101));assertTrue(WakeHomeHandoffPolicy.ready(true,100,101));}
 @Test public void rejectsStaleAndFutureSamples(){assertFalse(WakeHomeHandoffPolicy.ready(true,100,1101));assertFalse(WakeHomeHandoffPolicy.ready(true,102,101));assertTrue(WakeHomeHandoffPolicy.ready(true,100,1100));}
}
