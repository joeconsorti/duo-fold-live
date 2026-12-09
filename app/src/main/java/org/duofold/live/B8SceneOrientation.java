package org.duofold.live;

/** The physical departure orientation is immutable for the lifetime of a coordinated scene. */
final class B8SceneOrientation {
 private long session;
 private int rotation = -1;

 void observe(long next, int departure) {
  if (next != session) {
   session = next;
   rotation = -1;
  }
  if (next > 0 && rotation < 0 && departure >= 0 && departure <= 3) rotation = departure;
 }

 boolean accepts(int observed) {
  return rotation >= 0 && rotation == observed;
 }
}
