package org.duofold.live;
final class LiveMirrorLayout {
 static float[] fit(int sw,int sh,int dw,int dh){
  if(sw<=0||sh<=0||dw<=0||dh<=0)throw new IllegalArgumentException("Invalid mirror dimensions");
  float scale=Math.min(dw/(float)sw,dh/(float)sh);
  return new float[]{scale,dw-sw*scale,(dh-sh*scale)/2f};
 }
 // sx, sy, x, y, source crop left/top/right/bottom. Portrait is the original fit.
 static float[] preview(int sw,int sh,int dw,int dh){
  float[] original=fit(sw,sh,dw,dh);
  if(sw<=sh)return new float[]{original[0],original[0],original[1],original[2],0,0,sw,sh};
  throw new IllegalArgumentException("Landscape preview requires source and destination rotations");
 }
 static float[] coverOnInner(int sw,int sh,int sr,int dw,int dh,int dr,boolean reflected){
  if(sr!=0||dr!=0||sw>sh)return LandscapePreviewLayout.transform(sw,sh,sr,dw,dh,dr,reflected);
  float[] right=fit(sw,sh,dw,dh);
  return reflected?new float[]{-right[1]/sw,0,0,dh/(float)sh,right[1],0}:
      new float[]{right[0],0,0,right[0],right[1],right[2]};
 }
 static float[] fill(int sw,int sh,int dw,int dh){
  if(sw<=0||sh<=0||dw<=0||dh<=0)throw new IllegalArgumentException("Invalid mirror dimensions");
  float scale=Math.max(dw/(float)sw,dh/(float)sh);
  return new float[]{scale,(dw-sw*scale)/2f,(dh-sh*scale)/2f};
 }
 static float[] contain(int sw,int sh,int dw,int dh){
  float scale=fit(sw,sh,dw,dh)[0];
  return new float[]{scale,(dw-sw*scale)/2f,(dh-sh*scale)/2f};
 }
}
