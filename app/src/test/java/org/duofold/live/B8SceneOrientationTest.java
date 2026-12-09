package org.duofold.live;

import org.junit.Test;
import static org.junit.Assert.*;

public class B8SceneOrientationTest {
 @Test public void remapAndReverseCannotRepinAnActiveScene() {
  for (int departure = 0; departure < 4; departure++) {
   B8SceneOrientation orientation = new B8SceneOrientation();
   orientation.observe(91, departure);
   for (int sample : new int[]{-1, (departure + 1) % 4, 8, departure}) {
    orientation.observe(91, sample);
    for (int view = 0; view < 4; view++)
     assertEquals(view == departure, orientation.accepts(view));
   }
  }
 }

 @Test public void newSceneMustSupplyItsOwnValidDeparture() {
  B8SceneOrientation orientation = new B8SceneOrientation();
  orientation.observe(91, 2);
  orientation.observe(0, -1);
  assertFalse(orientation.accepts(2));
  orientation.observe(92, -1);
  assertFalse(orientation.accepts(-1));
  assertFalse(orientation.accepts(2));
  orientation.observe(92, 5);
  assertFalse(orientation.accepts(5));
  orientation.observe(92, 1);
  assertTrue(orientation.accepts(1));
 }
}
