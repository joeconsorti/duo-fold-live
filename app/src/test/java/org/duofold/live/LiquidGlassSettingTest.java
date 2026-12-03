package org.duofold.live;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiquidGlassSettingTest {
 @Test public void defaultIsFullStrength(){assertEquals(1f,RenderQuality.DEFAULT_LIQUID,0f);}
 @Test public void valueIsClampedToTheSliderRange(){
  assertEquals(0f,RenderQuality.liquid(-1f),0f);
  assertEquals(1.5f,RenderQuality.liquid(9f),0f);
  assertEquals(.4f,RenderQuality.liquid(.4f),0f);
 }
 @Test public void invalidValueFallsBackToDefault(){
  assertEquals(1f,RenderQuality.liquid(Float.NaN),0f);
  assertEquals(1f,RenderQuality.liquid(Float.POSITIVE_INFINITY),0f);
 }
}
