package org.duofold.live

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Point
import android.view.Display
import java.util.concurrent.ConcurrentHashMap

/** OFF panels may use saved dimensions for prewarming. ON panels always use live bounds. */
internal object B8PanelGeometry {
 private var prefs:SharedPreferences?=null
 private data class Observation(
  val modeWidth:Int,val modeHeight:Int,val rotation:Int,val width:Int,val height:Int
 )
 private val lastSaved=ConcurrentHashMap<String,Observation>(2)

 fun initialize(context:Context){
  if(prefs==null)prefs=context.applicationContext.getSharedPreferences("b8_panel_geometry",0)
 }

 fun size(display:Display):Point {
  val measured=Point()
  display.getRealSize(measured)
  val preferences=prefs?:return measured
  val physical=PanelIdentity.identity(display,measured)
  if(!PanelIdentityPolicy.known(physical))return measured
  val mode=display.mode
  val rotation=display.rotation
  if(display.state==Display.STATE_ON){
   if(measured.x<=0||measured.y<=0)return measured
   val last=lastSaved[physical]
   if(last!=null&&last.modeWidth==mode.physicalWidth&&
      last.modeHeight==mode.physicalHeight&&last.rotation==rotation&&last.width==measured.x&&last.height==measured.y)return measured
   val key="$physical:${mode.physicalWidth}x${mode.physicalHeight}:$rotation"
   val value="${measured.x},${measured.y}"
   if(preferences.getString(key,null)!=value)preferences.edit().putString(key,value).apply()
   if(last==null&&lastSaved.size>=2)lastSaved.clear()
   lastSaved[physical]=Observation(mode.physicalWidth,mode.physicalHeight,rotation,measured.x,measured.y)
   return measured
  }
  val key="$physical:${mode.physicalWidth}x${mode.physicalHeight}:$rotation"
  val stored=preferences.getString(key,null)?.split(',')?:return measured
  if(stored.size!=2)return measured
  val width=stored[0].toIntOrNull()?:return measured
  val height=stored[1].toIntOrNull()?:return measured
  return if(width>0&&height>0)Point(width,height) else measured
 }
}
