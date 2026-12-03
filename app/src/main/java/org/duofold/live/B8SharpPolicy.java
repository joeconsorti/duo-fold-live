package org.duofold.live;

/** When a remembered sharp Home image may stand in for the blurred placeholder.
 * The image must be of the same physical panel, size and rotation as the screen about to be shown,
 * and recent enough that the launcher has most likely not changed. Anything else keeps the frosted placeholder. */
final class B8SharpPolicy {
 static final long MAX_AGE_MS=10*60_000L;
 static boolean usable(String panel,int width,int height,int rotation,
                       String imagePanel,int imageWidth,int imageHeight,int imageRotation,
                       boolean homeImage,long ageMs){
  return homeImage&&ageMs>=0&&ageMs<=MAX_AGE_MS
    &&B8SnapshotPolicy.matches(panel,width,height,rotation,imagePanel,imageWidth,imageHeight,imageRotation);
 }
}
