package org.duofold.live;

/** A native image belongs to one movement and one physical panel. */
public final class LiveV2SourcePolicy {
 public static final long CAPTURE_WINDOW_MS=350;
 // Duo allows its powered pair to supply fresh restored brightness readings.
 public static final long POWER_PREPARATION_MS=2500;
 // The latest first D1 draw in the alpha.23 current-process trace was at +649 ms.
 static final long STARTUP_LAYER_MS=800;
 static final long MAX_LAYER_AGE_MS=POWER_PREPARATION_MS+STARTUP_LAYER_MS;
 private LiveV2SourcePolicy(){}
 public static boolean localPanel(String id){
  if(id==null||!id.startsWith("local:")||id.length()==6)return false;
  for(int i=6;i<id.length();i++)if(id.charAt(i)<'0'||id.charAt(i)>'9')return false;
  return true;
 }
 static boolean samePanel(String physical,String expected,int w,int h,int rotation,
                          int targetWidth,int targetHeight,int targetRotation){
  return physical!=null&&physical.equals(expected)&&localPanel(physical)
      &&w>0&&h>0&&w==targetWidth&&h==targetHeight&&rotation==targetRotation;
 }
 static boolean freshCapture(long session,long stamp,long now){
  return session>0&&stamp>=session&&stamp<=now&&now-session<=CAPTURE_WINDOW_MS;
 }
 static boolean firstDestinationCapture(long session,long lastPriority,long stamp,long now,long until,
                                        int display,int sourceSlot,int targetSlot){
  return session>0&&session!=lastPriority&&stamp>=session&&stamp<=now&&now<until&&now-stamp<=CAPTURE_WINDOW_MS
      &&display==0&&(sourceSlot==0||sourceSlot==1)&&targetSlot==1-sourceSlot;
 }
 static boolean matchesNativePanels(String source,String target,String nativeCover,String nativeInner){
  return localPanel(source)&&localPanel(target)&&!source.equals(target)
      &&(!nativeCover.isEmpty()||!nativeInner.isEmpty())
      &&(nativeCover.isEmpty()||nativeCover.equals(source))&&(nativeInner.isEmpty()||nativeInner.equals(target));
 }
}
