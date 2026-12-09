package android.graphics;
public class LinearGradient extends Shader {
 public float endX,endY;
 public int[] stops;
 public LinearGradient(float x,float y,float x2,float y2,int[] colors,float[] positions,TileMode tile){
  if(x!=0||y!=0||positions!=null||tile!=TileMode.CLAMP)throw new AssertionError("unexpected fold shade axis");
  endX=x2;endY=y2;stops=colors.clone();
 }
 public LinearGradient(float x,float y,float x2,float y2,int top,int bottom,TileMode tile){
  if(top!=0x12ffffff||bottom!=0x18000000||tile!=TileMode.CLAMP)throw new AssertionError("Home frost tint");
 }
}
