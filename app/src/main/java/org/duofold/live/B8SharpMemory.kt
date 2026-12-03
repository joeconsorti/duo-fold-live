package org.duofold.live

import android.os.SystemClock

/** Last sharp Home image seen on each physical panel (captured when leaving it or arriving on it).
 * While the real destination Home is not captured yet, it replaces the blurred cover placeholder.
 * Published frames are never recycled by their owners, so holding a reference between sessions is safe. */
internal object B8SharpMemory {
 private class Entry(val frame:GlassFrame,val at:Long)
 private val entries=HashMap<String,Entry>()

 @Synchronized fun remember(frame:GlassFrame){
  if(frame.homeContent==null||!PanelIdentityPolicy.known(frame.physicalId))return
  if(frame.bitmap.isRecycled)return
  entries[frame.physicalId]=Entry(frame,SystemClock.elapsedRealtime())
 }

 @Synchronized fun recall(physical:String,width:Int,height:Int,rotation:Int):GlassFrame?{
  val entry=entries[physical]?:return null
  val frame=entry.frame
  if(frame.bitmap.isRecycled||frame.levels.any{it.isRecycled}||frame.homeLayer?.isRecycled==true){entries.remove(physical);return null}
  val usable=B8SharpPolicy.usable(physical,width,height,rotation,frame.physicalId,frame.width,frame.height,frame.rotation,
   frame.homeContent!=null,SystemClock.elapsedRealtime()-entry.at)
  return if(usable)frame else null
 }

 @Synchronized fun forget(){entries.clear()}
}
