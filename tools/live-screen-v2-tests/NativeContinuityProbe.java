package org.duofold.live;
final class NativeContinuityProbe {
 boolean nativeVisible(){return false;}
 void update(boolean active,float angle,boolean allowed){if(active)throw new AssertionError("unexpected legacy probe");}
 String report(){return "";}
}
