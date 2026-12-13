package org.duofold.live

import android.content.Context
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.PowerManager
import android.os.SystemClock
import android.view.Display

/** Bound full-raster comparisons when consecutive captures are changing. */
internal class LiveCaptureComparison {
 private var changedLastProbe=false
 private var skip=0

 fun compare(measuring:Boolean)=measuring || skip==0

 fun accepted(equal:Boolean?,measuring:Boolean){
  if(measuring){reset();return}
  if(skip>0){skip--;return}
  if(equal==false && changedLastProbe)skip=3
  changedLastProbe=equal==false
 }

 fun reset(){changedLastProbe=false;skip=0}
}

/** Only the current physical primary can supply new pixels. Each image stays with that panel. */
internal class B8LiveIncoming(
 private val host:Context,private val token:Long,private val source:String,private val resolution:Int,
 private val liveOutgoing:Boolean,private val changed:(String?)->Unit
){
 private data class NativeLayout(val panel:String,val width:Int,val height:Int,val rotation:Int){
  fun matches(id:String,w:Int,h:Int,r:Int)=panel==id&&width==w&&height==h&&rotation==r
 }
 var measureContent=false
 private class ContentSamples {
  private var first=0L;private var last=0L;private var total=0;private var different=0;private var same=0
  fun accept(stamp:Long,equal:Boolean?){
   if(total++==0)first=stamp
   last=stamp
   if(equal==true)same++ else if(equal==false)different++
  }
  fun report():String{
   val rate=if(total>=2 && last>first && same+different==total-1)
    java.lang.String.format(java.util.Locale.US,"%.1f/s",different*1000.0/(last-first)) else "unmeasured"
   return "source pixel changes $rate ($different changed, $same repeated, $total accepted captures)"
  }
 }
 private var samples:MutableMap<String,ContentSamples>?=null
 private var readyLayout:NativeLayout?=null
 var layoutEpoch=0L;private set
 private var destination=""
 private var raster:B8RasterGeometry?=null
 private val policy=LiveIncomingStreamPolicy()
 private val comparison=LiveCaptureComparison()
 private val dm=host.getSystemService(DisplayManager::class.java)
 private val deliverySize=Point()
 private var scope=""
 private var captureLayout:NativeLayout?=null
 private var captureRevision=-1
 @Volatile private var wantedTicket=0L
 private val prefs=host.getSharedPreferences("standalone",0)
 private val power=host.getSystemService(PowerManager::class.java)
 private var closed=false
 private var captures=0;private var discarded=0;private var failures=0
 private var firstAt=0L;private var lastAt=0L;private var firstStamp=0L;private var lastStamp=0L
 private var fps=30;private var side=0;private var thermal=0;private var thermalAt=0L
 private var note="waiting for incoming native primary"
 var frame:GlassFrame?=null;private set
 var outgoingFrame:GlassFrame?=null;private set

 fun bindDestination(panel:String,physicalRaster:B8RasterGeometry){
  if(closed||!liveOutgoing||panel==source||!PanelIdentityPolicy.known(panel))return
  destination=panel
  raster=physicalRaster
 }

 fun invalidateNativeLayout(){
  val layout=readyLayout?:return
  nativeWindow(layout.panel,layout.width,layout.height,layout.rotation,false)
 }

 fun nativeWindow(panel:String,width:Int,height:Int,rotation:Int,drawn:Boolean){
  if(closed||!liveOutgoing||panel!=destination)return
  val valid = drawn && raster?.acceptsNativeSize(width,height,rotation) == true
  if (valid && readyLayout?.matches(panel,width,height,rotation) == true || !valid && readyLayout == null) return
  readyLayout = if (valid) NativeLayout(panel,width,height,rotation) else null
  layoutEpoch++
  frame=null
  wantedTicket=0L;scope="";captureLayout=null;policy.configure(scope,fps)
  changed(null)
 }

 fun nativeWindowReady(panel:String,width:Int,height:Int,rotation:Int)=
  readyLayout?.matches(panel,width,height,rotation)==true

 fun incomingTexture(panel:String,width:Int,height:Int,rotation:Int,now:Long,held:Boolean):GlassFrame? {
  if(panel==source||liveOutgoing&&readyLayout?.matches(panel,width,height,rotation)!=true)return null
  return frame?.takeIf{
   B8SnapshotPolicy.matches(panel,width,height,rotation,it.physicalId,it.width,it.height,it.rotation)&&
    (held||LiveIncomingStreamPolicy.fresh(it.stamp,now))
  }
 }

 fun paintIncoming(panel:String,width:Int,height:Int,rotation:Int,now:Long,held:Boolean,paint:(GlassFrame?)->Boolean):Boolean {
  val texture=incomingTexture(panel,width,height,rotation,now,held)
  // The native window is already below the transparent layer. Do not submit a
  // substitute image or a fallback shade while it finishes its new layout.
  return if(liveOutgoing&&texture==null)true else paint(texture)
 }

 private fun stopRequests() {
  if (captureLayout == null) return
  wantedTicket = 0L
  captureLayout = null
  scope = ""
  policy.configure(scope, fps)
  changed(null)
 }

 fun update(enabled: Boolean, revision: Int, refreshSource: Boolean) {
  if (closed || !enabled) { stopRequests(); return }
  val now = SystemClock.elapsedRealtime()
  if (now >= thermalAt) {
   thermal = power.currentThermalStatus
   thermalAt = now + 1000
  }
  val display = dm.getDisplay(0)
  if (thermal >= 3 || display == null || display.state != Display.STATE_ON) { stopRequests(); return }
  val size = B8PanelGeometry.size(display)
  val physical = PanelIdentity.identity(display,size)
  val rotation = display.rotation
  val allowed = if (physical == source) liveOutgoing && refreshSource
   else !liveOutgoing || readyLayout?.matches(physical,size.x,size.y,rotation) == true
  if (!allowed || !PanelIdentityPolicy.known(physical)) { stopRequests(); return }

  // Both physical roles use the same V2 budget. Keep a single capture
  // in flight and let adaptive resolution shed work, never halve the vote.
  fps = if (liveOutgoing) 120
   else LiveIncomingStreamPolicy.fps(RenderQuality.fps(prefs.getInt("content_fps",120)),thermal)
  var layout = captureLayout
  if (revision != captureRevision || layout == null || !layout.matches(physical,size.x,size.y,rotation)) {
   wantedTicket = 0L
   layout = NativeLayout(physical,size.x,size.y,rotation)
   captureLayout = layout
   captureRevision = revision
   comparison.reset()
   scope = "$token:$revision:$physical:${size.x}x${size.y}:$rotation"
   frame = null
   changed(null)
  }
  policy.configure(scope,fps)
  request(layout)
 }

 // A verified primary renderer can request fresh pixels between hinge/control replies.
 // Reuse its physical geometry and its existing vsync callback; a parked scene has no new timer.
 fun renderOpportunity(physical:String,width:Int,height:Int,rotation:Int){
  val layout=captureLayout?:return
  if(liveOutgoing && !closed && LiveAngles.effectAllowed && layout.matches(physical,width,height,rotation))request(layout)
 }

 // This is a main-looper acceptance check. OFF-panel prewarm dimensions and
 // persistence are handled by update(), independently of live shutter validation.
 private fun stillPrimary(layout:NativeLayout):Boolean {
  val display=dm.getDisplay(0)?:return false
  if(display.state!=Display.STATE_ON || display.rotation!=layout.rotation)return false
  display.getRealSize(deliverySize)
  return deliverySize.x==layout.width && deliverySize.y==layout.height &&
   PanelIdentity.identity(display,deliverySize)==layout.panel
 }

 private fun request(layout:NativeLayout){
  val nowNs=SystemClock.elapsedRealtimeNanos()
  val ticket=policy.beginNanos(nowNs)
  if(ticket==0L)return
  wantedTicket=ticket
  val now=nowNs/1_000_000L
  val physical=layout.panel;val width=layout.width;val height=layout.height;val rotation=layout.rotation
  val sourcePrimary=physical==source
  val requestedScope=scope
  side=LiveIncomingStreamPolicy.captureSide(maxOf(width,height),resolution)
  val prior=if(comparison.compare(measureContent)) (if(sourcePrimary)outgoingFrame else frame) else null
  GlassFrames.liveDisplay(physical,side,false,null,prior,{wantedTicket==ticket}){image,message->
   val deliveredNs=SystemClock.elapsedRealtimeNanos();val delivered=deliveredNs/1_000_000L
   val accepted=policy.completeNanos(ticket,deliveredNs)&&!closed&&scope==requestedScope&&LiveAngles.fresh()&&LiveAngles.effectAllowed&&
    stillPrimary(layout)
   if(!accepted){discarded++;discard(image,prior);return@liveDisplay}
   val previous=if(sourcePrimary)outgoingFrame else frame
   if(image==null||image.displayId!=0||!LiveIncomingStreamPolicy.fresh(image.stamp,delivered)||
    (liveOutgoing&&(image.stamp<now||previous!=null&&image.stamp<previous.stamp))||
    !B8SnapshotPolicy.matches(physical,width,height,rotation,image.physicalId,image.width,image.height,image.rotation)){
    failures++;note=message;policy.failedNanos(deliveredNs);discard(image,prior);return@liveDisplay
   }
   policy.accepted()
   comparison.accepted(image.sameAsPreviousCapture,measureContent)
   if(measureContent){
    val byPanel=samples?:mutableMapOf<String,ContentSamples>().also{samples=it}
    byPanel.getOrPut(physical){ContentSamples()}.accept(image.stamp,image.sameAsPreviousCapture)
   }
   if(sourcePrimary)outgoingFrame=image else frame=image
   captures++;lastAt=delivered;lastStamp=image.stamp
   if(firstAt==0L){firstAt=delivered;firstStamp=image.stamp;RecoveryLog.add("V2_LIVE_CAPTURE session=$token physical=$physical captureAgeMs=${delivered-image.stamp} side=$side contentCapFps=$fps; continuously refreshed texture; native app remains under transparent reveal")}
   note="live native display";changed(physical)
  }
 }
 private fun discard(image:GlassFrame?,prior:GlassFrame?){
  if(image==null || image.bitmap===prior?.bitmap)return
  for(level in image.levels)if(!level.isRecycled)level.recycle()
  if(!image.bitmap.isRecycled)image.bitmap.recycle()
 }
 fun report()="V2 incoming live stream: captures=$captures firstStamp=$firstStamp lastStamp=$lastStamp contentCapFps=$fps captureSide=$side discarded=$discarded failures=$failures contentRate=${if(captures>1&&lastAt>firstAt)"%.1f".format((captures-1)*1000.0/(lastAt-firstAt)) else "unmeasured"}; $note; content sampling, not panel FPS"
 fun contentRate():String = (if(captures>1&&lastAt>firstAt)
  java.lang.String.format(java.util.Locale.US,"%.1f accepted captures/s (%d captured, last cap %d/s)",(captures-1)*1000.0/(lastAt-firstAt),captures,fps)
 else "capture rate unmeasured ($captures captured)") +
  (samples?.entries?.joinToString(""){"\n  ${it.key} ${it.value.report()}"} ?: "")
 fun close(){closed=true;wantedTicket=0L;scope="";captureLayout=null;policy.configure("",fps);frame=null;outgoingFrame=null;readyLayout=null}
}
