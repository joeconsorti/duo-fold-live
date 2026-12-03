package org.duofold.live;
import java.util.regex.*;

/** Additional Home-only rejection of explicitly transitional window evidence.
 * Unity window alpha does not establish the opacity of individual launcher views.
 *
 * A launcher window that reports a faded alpha is normally a short transition, so it is rejected.
 * After a lock/unlock the system can keep reporting a faded alpha on one window of the Home task (seen:
 * GoogleDiscoverWindow, mShownAlpha=0.0) that is on screen and fully drawn; rejecting it forever leaves the
 * Duo effect dead on Home until the launcher or the phone restarts. If the same window instance stays faded
 * for {@link #STALE_FADE_MS}, across fold sessions, with no healthy Home observation in between, it is treated
 * as stale: it no longer blocks capture and is left out of the identity check. The captured pixels still go
 * through the launcher content validation that follows. */
final class HomeWindowEvidence {
 /** How long the same window must stay faded before it is considered stale rather than a transition.
  * A failing fold session only retries for about 1.5 s, so the clock must survive across sessions. */
 static final long STALE_FADE_MS=1000;
 private static int fadeTask=-1;
 private static String fadeWindow=null;
 private static long fadeSince=-1,fadeLastSeen=-1;

 static String guard(String dump,int task,int display){
  return guard(EndpointWindowState.blocks(dump),task,display);
 }
 static String guard(String[] windows,int task,int display){
  return guard(windows,task,display,System.nanoTime()/1_000_000L);
 }
 static String guard(String[] windows,int task,int display,long nowMs){
  String base=EndpointWindowState.captureGuard(windows,task,display);
  if(!"READY; HAS_DRAWN".equals(base))return base;
  String faded=null,fadedWindow=null;
  for(String b:windows){
   if(!b.trim().startsWith("Window #")||!field(b,"taskId",task)||!field(b,"mDisplayId",display)||!b.contains("isOnScreen=true")||!b.contains("mHasSurface=true")||b.contains("shown=false")||b.contains("mLastHidden=true"))continue;
   if(invisibleOverlay(b))continue; // fully transparent overlay: adds nothing to the screenshot
   if(Pattern.compile("\\b(?:mAnimatingExit|mDestroying|mEnteringAnimation)=true\\b").matcher(b).find()){noteFade(task,null,nowMs);return "HOME_TRANSITION_ACTIVE";}
   Matcher alpha=Pattern.compile("\\b(?:mShownAlpha|mAlpha|mLastAlpha)=([+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?|NaN|Infinity)").matcher(b);
   while(alpha.find())try{if(!Float.isFinite(Float.parseFloat(alpha.group(1)))||Float.parseFloat(alpha.group(1))<.99f){fadedWindow=windowToken(b);faded="HOME_WINDOW_FADED "+alpha.group()+" window="+fadedWindow;break;}}catch(NumberFormatException ignored){}
   if(faded!=null)break; // first transitional or faded window decides, as before
  }
  if(faded==null){noteFade(task,null,nowMs);return base;}
  noteFade(task,fadedWindow,nowMs);
  return staleFade(task)?base:faded;
 }
 /** True once the same faded Home window has stayed faded long enough to be treated as stale state. */
 static synchronized boolean staleFade(int task){
  return fadeTask==task&&fadeWindow!=null&&fadeSince>=0&&fadeLastSeen-fadeSince>=STALE_FADE_MS;
 }
 /** The stale window (as "Window{hash u0 Name}"), or null when nothing is stale. */
 static synchronized String staleWindow(int task){return staleFade(task)?fadeWindow:null;}
 private static synchronized void noteFade(int task,String window,long nowMs){
  if(window==null){fadeTask=-1;fadeWindow=null;fadeSince=-1;fadeLastSeen=-1;return;}
  if(fadeTask!=task||!window.equals(fadeWindow)||fadeSince<0)fadeSince=nowMs;
  fadeTask=task;fadeWindow=window;fadeLastSeen=nowMs;
 }
 static synchronized void resetFade(){fadeTask=-1;fadeWindow=null;fadeSince=-1;fadeLastSeen=-1;}
 /** A window of the Home task that is not an activity window (no "package/Class" name, e.g.
  * GoogleDiscoverWindow) and is fully transparent (mShownAlpha<=0). It adds nothing to a screenshot, so it must not
  * block a Home capture. After lock/unlock the Google Discover overlay stays "on screen" at alpha 0 and used to
  * make every Home capture fail. Activity windows (the launcher itself) and partial alphas are never ignored. */
 static boolean invisibleOverlay(String block){
  String t=windowToken(block);
  if(!t.startsWith("Window{")||!t.endsWith("}"))return false;
  String[] parts=t.substring(7,t.length()-1).split(" ",3);
  if(parts.length<3||parts[2].contains("/"))return false;
  Matcher m=Pattern.compile("\\bmShownAlpha=([+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?)").matcher(block);
  if(!m.find())return false;
  try{float alpha=Float.parseFloat(m.group(1));return Float.isFinite(alpha)&&alpha<=0f;}catch(NumberFormatException e){return false;}
 }
 static String windowToken(String block){
  Matcher m=Pattern.compile("Window\\{[^}]*\\}").matcher(block);
  return m.find()?m.group():"Window{unknown}";
 }
 static boolean field(String b,String key,int value){return Pattern.compile("\\b"+key+"="+value+"\\b").matcher(b).find();}
 static String detail(String dump,int task,int display){
  StringBuilder out=new StringBuilder(guard(dump,task,display));
  for(String b:dump.split("(?m)(?=^\\s*Window #)")){
   if(!b.trim().startsWith("Window #")||!field(b,"taskId",task)||!field(b,"mDisplayId",display))continue;
   for(String line:b.split("\n"))if(line.matches(".*(?:Window #|mAttrs=|mViewVisibility|mHasSurface|mDrawState|mShownAlpha|mAlpha=|mAnimatingExit|mEnteringAnimation|isOnScreen=|isVisible=).*")){
    if(out.length()+line.length()<6000)out.append('\n').append(line.trim());
   }
  }
  return out+"\nWindow evidence only; launcher child-view alpha unmeasured.";
 }
}
