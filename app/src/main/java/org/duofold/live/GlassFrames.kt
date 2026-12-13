package org.duofold.live
import android.graphics.Bitmap
import android.os.*
import android.graphics.Point
import android.view.Display
import android.view.SurfaceControl
import androidx.compose.runtime.*
import java.util.concurrent.Executors
internal data class GlassFrame(val bitmap:Bitmap,val width:Int,val height:Int,val stamp:Long,val levels:List<Bitmap> = emptyList(),val physicalId:String="unknown",val displayId:Int=-1,val rotation:Int=0,val exclusions:String="not recorded",val darkSamples:Int=-1,val homeContent:HomeContentPolicy.Sample?=null,val homeLayer:Bitmap?=null,val systemBars:List<Bundle> = emptyList(),val windowObservedAt:Long=0L,val opaqueAppReference:Boolean=false,val blurRadiusScale:Float=1f){
 var sameAsPreviousCapture:Boolean?=null
}
// Live display captures already check the physical mapping on both sides of acquisition.
internal fun GlassFrame.matchesLivePrimary(target: Display?, notBefore:Long=0L): Boolean {
 if(target == null || displayId != 0 || target.displayId != 0 || target.state != Display.STATE_ON ||
     stamp<notBefore || bitmap.isRecycled || !PanelIdentity.committedOn(target)) return false
 val size=Point()
 CoverBridge.size(target,size)
 return LiveV2SourcePolicy.samePanel(physicalId,PanelIdentity.identity(target),width,height,rotation,
     size.x,size.y,target.rotation) && GlassFramePolicy.usable(stamp,SystemClock.elapsedRealtime(),width,height,size.x,size.y)
}
/** Acceptance for the single capture already in flight when D0 changes physical panel. */
internal class RemappedPrimaryCapture(private val display:Display,private val physical:String,
    private val rotation:Int,private val session:Long,private val notBefore:Long){
 fun accepts(frame:GlassFrame?,currentSession:Long):Boolean = currentSession==session && frame!=null &&
     frame.physicalId==physical && frame.rotation==rotation && frame.matchesLivePrimary(display,notBefore)
}
internal object GlassFrames {
 var frame by mutableStateOf<GlassFrame?>(null);private set
 var status by mutableStateOf("Glass renderer ready");private set
 private val main=Handler(Looper.getMainLooper())
 // Completed pixels/checks stay on the main looper, but may pass View traversal
 // barriers. Existing epochs, session and physical guards still own acceptance.
 private val delivery=Handler.createAsync(Looper.getMainLooper())
 private val executor=Executors.newSingleThreadExecutor()
 private val exactExecutor=Executors.newSingleThreadExecutor()
 private val settingsExecutor=Executors.newSingleThreadExecutor()
 private val readinessExecutor=Executors.newSingleThreadExecutor()
 private var screenshotMode=false
 private var snapshotOnly=false
 private var liveV2Mode=false
 private fun targetCaptureDisplay()=if(screenshotMode&&LiveAngles.dualActive) IncomingAnimationFrame.streamDisplay() else ScreenshotRenderPolicy.captureDisplay(LiveAngles.continuityNative,false,LiveAngles.dualActive)
 private var targetFps=120
 private var discarded=0L;private var coalesced=0L
 private var lastMipMs=0L;private var lastDeliveryMs=0L
 fun pipelineReport()="CPU logical processors=${Runtime.getRuntime().availableProcessors()}; capture + mip worker, exact-app worker; GPU hardware Canvas/RuntimeShader. Capture processing: last mip build=${lastMipMs}ms; last main delivery queue=${lastDeliveryMs}ms; obsolete captures discarded=$discarded; fresh requests coalesced=$coalesced"
 private var statusAt=0L;private var statusDisplay=-1
 private var measuredStart=0L;private var measuredFrames=0;private var measuredFps=0f
 fun configure(context:android.content.Context){
  val prefs=context.getSharedPreferences("standalone",0)
  liveV2Mode=FoldingModeSettings.standaloneLiveV2(RuntimeSettings.get(context))
  val snapshots=FoldingModeSettings.screenshot(prefs)
  if(snapshots!=snapshotOnly){snapshotOnly=snapshots;epoch.invalidate();frame=null;main.removeCallbacks(tick);resetMeasurement();if(!snapshots&&clients>0)main.post(tick)}
  if(snapshotOnly)status="Duo Mode: continuous capture OFF; exact app snapshots only"
 screenshotMode=FoldingModeSettings.usesFrameWindows(RuntimeSettings.get(context));targetFps=if(FoldingModeSettings.coordinatedLive(RuntimeSettings.get(context)))120 else RenderQuality.fps(prefs.getInt("content_fps",120))}
 internal fun levels(bitmap:Bitmap,gen:Int?=null,stillCurrent:()->Boolean={true}):List<Bitmap>{
  val out=ArrayList<Bitmap>();var level=bitmap
  repeat(7){
   if((gen!=null&&gen!=epoch.current())||!stillCurrent()){out.filter{it!==bitmap}.distinct().forEach{it.recycle()};return emptyList()}
   level=Bitmap.createScaledBitmap(level,maxOf(1,level.width/2),maxOf(1,level.height/2),true);out.add(level)
  }
  return out
 }
 private val listeners=LinkedHashSet<()->Unit>()
 fun listen(listener:()->Unit){listeners.add(listener)}
 fun unlisten(listener:()->Unit){listeners.remove(listener)}
 fun refreshPrimaryRenderer(){listeners.toList().forEach{it()}}
 private val primarySource=CaptureSourceState()
 private var sourceObservedAt=0L
 private var pendingGeneration=-1
 private var remappedCapture:RemappedPrimaryCapture?=null
 fun primaryChanged(display:Display){
  if(screenshotMode)return
  val identity=CoverBridge.identity(display)
  if(!primarySource.change(identity,display.rotation))return
  val previousObservation=sourceObservedAt
  sourceObservedAt=SystemClock.elapsedRealtime()
  val key=identity+":"+display.rotation
  HandoffStartupTrace.event("CAPTURE_SOURCE_CHANGE","source=$key")
  // Capture and DisplayManager callbacks arrive independently. Adopt the verified
  // destination image if it was taken during this stroke and after the previous mapping.
  val stroke=LiveAngles.liveV2SessionStart()
  val delivered=frame
  if(stroke>0 && delivered!=null && delivered.matchesLivePrimary(display,maxOf(stroke,previousObservation))){
   HandoffStartupTrace.event("CAPTURE_SOURCE_ADOPTED","source=$key capture=${delivered.stamp}")
   return
  }
  if(stroke>0 && pending && pendingGeneration==epoch.current() && LiveV2SourcePolicy.localPanel(identity)){
   frame=null
   urgentUntil=SystemClock.elapsedRealtime()+900
   remappedCapture=RemappedPrimaryCapture(display,identity,display.rotation,stroke,maxOf(stroke,previousObservation))
   return
  }
  requestFreshCapture()
 }
 // The native window can finish switching before a single screenshot is available.
 fun windowRemapped(display:Display){
  primaryChanged(display)
  if(LiveV2Outgoing.earlyHandoff && LiveAngles.liveV2InProgress())refreshPrimaryRenderer()
 }
 // Output resizing does not change captured content. Wake the producer without
 // invalidating a valid frame or the source capture already in flight.
 @JvmOverloads fun outputReady(startingEarlyHandoff:Boolean=false){
  if(startingEarlyHandoff)urgentUntil=SystemClock.elapsedRealtime()+900
  if(clients<=0 || suspended || pending)return
  main.removeCallbacks(tick)
  if(startingEarlyHandoff)tick.run() else main.post(tick)
 }
 private var b8Paused=false
 fun b8CapturePause(value:Boolean){
  if(b8Paused==value)return
  b8Paused=value;epoch.invalidate();frame=null;main.removeCallbacks(tick)
  if(!value&&clients>0&&!suspended)main.post(tick)
 }
 fun b8CaptureQuiescent()=b8Paused&&!pending
 private var suspended=false
 private var recoveryStarted=0L
 private var recoveryFailure=""
 fun suspendCapture(){
  CoverBridge.clear()
  if(!suspended)RecoveryLog.add("Glass capture suspended for screen-off")
  suspended=true;epoch.invalidate();frame=null;recoveryStarted=0L;main.removeCallbacks(tick)
 }
 fun resumeCapture(){
  if(!suspended)return
  suspended=false
  if(snapshotOnly||liveV2Mode){recoveryStarted=0L;if(liveV2Mode&&clients>0)requestFreshCapture();return}
  resetMeasurement();recoveryStarted=SystemClock.elapsedRealtime();recoveryFailure=""
  RecoveryLog.add("Glass capture resumed after screen-on and unlock; requesting fresh frame")
  // One bounded warm-up client, paired even if another sleep happens meanwhile.
  // Normal renderer clients continue independently after the warm-up expires.
  acquire();requestFreshCapture();urgentUntil=SystemClock.elapsedRealtime()+1500
  main.postDelayed({release()},1500)
 }
 private var clients=0;private val epoch=CaptureEpoch();private var pending=false
 fun probeExclusions()=surfaces.values.filter{it.isValid}.toTypedArray()
 private val surfaces=LinkedHashMap<Any,SurfaceControl>()
 fun surface(key:Any,sc:SurfaceControl?){if(sc==null)surfaces.remove(key) else surfaces[key]=sc}
 private fun resetMeasurement(){measuredStart=SystemClock.elapsedRealtime();measuredFrames=0;measuredFps=0f}
 fun acquire(){clients++;if(clients==1){resetMeasurement();epoch.invalidate();main.post(tick)}}
 fun release(){clients=(clients-1).coerceAtLeast(0);if(clients==0){CoverBridge.clear();epoch.invalidate();frame=null;main.removeCallbacks(tick)}}
 // Only the serial capture worker claims the first incoming frame of a stroke.
 private var prioritizedStroke=0L
 private var deliveredHandoffLeg=0L
 private var urgentUntil=0L
 fun requestFreshCapture(){
  if(!epoch.requestFresh()){coalesced++;return}
  frame=null;urgentUntil=SystemClock.elapsedRealtime()+900
  main.removeCallbacks(tick)
  if(clients>0 && !suspended){
   if(LiveAngles.liveV2InProgress() && !pending)tick.run() else main.post(tick)
  }
 }
 private fun retryDelay(normal:Long)=if(SystemClock.elapsedRealtime()<urgentUntil)16L else normal
 private fun samePixels(current:Bitmap,previous:Bitmap?):Boolean? {
  if(previous==null || previous.isRecycled || previous.config==Bitmap.Config.HARDWARE ||
      current.config!=previous.config || current.width!=previous.width || current.height!=previous.height)return null
  return runCatching{current.sameAs(previous)}.getOrNull()
 }
 // The worker owns the newly acquired bitmap. Previously published textures can still
 // be referenced by both panels and RenderThread, even after a session is invalidated.
 internal fun prepareLiveCapture(image:GlassFrame,previous:GlassFrame?,buildLevels:(Bitmap)->List<Bitmap>):GlassFrame {
  val pixels=image.bitmap
  val prior=previous?.takeIf { it.levels.size==7 && it.displayId==image.displayId &&
   B8SnapshotPolicy.matches(image.physicalId,image.width,image.height,image.rotation,it.physicalId,it.width,it.height,it.rotation) }
  val equal=prior?.let {
   val old=it.bitmap
   val identical=samePixels(pixels,old)
   // sameAs compares pixels. Reuse also requires identical rendering metadata.
   if(identical!=true)identical
   else if(pixels.colorSpace==old.colorSpace && pixels.hasAlpha()==old.hasAlpha() &&
    pixels.isPremultiplied==old.isPremultiplied && pixels.density==old.density &&
    !pixels.hasGainmap() && !old.hasGainmap()) true else null
  }
  if(equal==true){
   val result=image.copy(bitmap=prior.bitmap,levels=prior.levels)
   result.sameAsPreviousCapture=true
   if(pixels!==prior.bitmap)pixels.recycle()
   return result
  }
  return image.copy(levels=buildLevels(pixels)).also{it.sameAsPreviousCapture=equal}
 }
 private val tick=object:Runnable{override fun run(){
  if(snapshotOnly || clients==0 || suspended || b8Paused)return
  if(pending){main.postDelayed(this,retryDelay(50));return}
  val valid=surfaces.values.filter{it.isValid}.take(8)
  if(valid.isEmpty()){if(recoveryStarted>0L && recoveryFailure!="no exclusion surface"){recoveryFailure="no exclusion surface";RecoveryLog.add("Glass wake recovery waiting for exclusion surface")};frame=null;main.postDelayed(this,retryDelay(100));return}
  val started=SystemClock.elapsedRealtimeNanos();val gen=epoch.start();val captureDisplay=targetCaptureDisplay();pending=true;pendingGeneration=gen
  val pacingStart=FlashCapture.legacyPacingStart()
  val previousCapture=if(pacingStart>0)frame?.takeIf{it.stamp>=pacingStart} else null
  val stroke=LiveAngles.liveV2SessionStart()
  val early=LiveV2Outgoing.earlyHandoff
  val leg=LiveV2Outgoing.legStart
  val outgoingSlot=if(early)LiveV2Outgoing.originSlot else PanelIdentity.nativeSlot(LiveV2Outgoing.physical)
  val startupUntil=if(early)minOf(LiveV2Outgoing.exchangeAt+LiveV2SourcePolicy.STARTUP_LAYER_MS,LiveV2Outgoing.windowUntil) else LiveV2Outgoing.startupUntil
  val firstOnLeg=early && LiveV2Outgoing.exchangeAt>=leg && stroke>0 && leg>=stroke && leg!=deliveredHandoffLeg && captureDisplay==0 &&
      outgoingSlot in 0..1 && SystemClock.elapsedRealtime()<startupUntil
  executor.execute{
   var result:Bundle?=null;var error="Glass frame unavailable"
   val p=Parcel.obtain();val r=Parcel.obtain()
   try{val remote=LiveAngles.captureBinder();p.writeInterfaceToken(GlassCapture.TOKEN);p.writeInt(valid.size);valid.forEach{p.writeTypedObject(it,0)};p.writeInt(captureDisplay)
    if(firstOnLeg)p.writeInt(1-outgoingSlot)
    remote.transact(if(firstOnLeg)GlassCapture.HANDOFF_PRIMARY else 1,p,r,0);r.readException();result=r.readBundle(Bitmap::class.java.classLoader);error=result?.getString("error")?:error
   }catch(e:Exception){error=e.message?:error}finally{p.recycle();r.recycle()}
   val response=result;val message=error
   val capturedBitmap=response?.getParcelable("bitmap",Bitmap::class.java)
   val same=if(capturedBitmap!=null && response!=null && previousCapture!=null &&
       response.getString("physicalId")==previousCapture.physicalId && response.getInt("rotation")==previousCapture.rotation)
     samePixels(capturedBitmap,previousCapture.bitmap) else null
   val captureDone=SystemClock.elapsedRealtime();val mipStarted=captureDone
   val pyramid=if(gen==epoch.current()&&response?.getBoolean("ok")==true&&capturedBitmap!=null)runCatching{levels(capturedBitmap,gen)}.getOrDefault(emptyList()) else emptyList()
   val mipMs=SystemClock.elapsedRealtime()-mipStarted;val deliveredAt=SystemClock.elapsedRealtime()
   val panels=response?.getBundle("handoffPanels")
   val priority=stroke>0 && response?.getBoolean("ok")==true && capturedBitmap!=null && (if(early)
       firstOnLeg && deliveredAt<startupUntil && PanelIdentity.captureMatches(panels,response.getString("physicalId"),response.getInt("width"),
           response.getInt("height"),response.getInt("rotation"),1-outgoingSlot,leg,response.getLong("stamp"),deliveredAt)
    else LiveV2SourcePolicy.firstDestinationCapture(stroke,prioritizedStroke,response.getLong("stamp"),deliveredAt,startupUntil,
           captureDisplay,outgoingSlot,PanelIdentity.nativeSlot(response.getString("physicalId"))))
   val deliver=Runnable {lastMipMs=mipMs;lastDeliveryMs=SystemClock.elapsedRealtime()-deliveredAt;pending=false;main.removeCallbacks(this)
    val remap=remappedCapture
    remappedCapture=null
    // A front-of-queue delivery can precede the broadcast that revokes the session.
    val allowed=(!firstOnLeg && !priority || StandaloneService.instance?.acceptsLiveV2Capture(stroke)==true) &&
        (!firstOnLeg || LiveV2Outgoing.moving && LiveV2Outgoing.legStart==leg && LiveV2Outgoing.originSlot==outgoingSlot)
    if(allowed && !snapshotOnly && gen==epoch.current() && clients>0 && !suspended && !b8Paused && captureDisplay==targetCaptureDisplay()){
    val bitmap=capturedBitmap
    val captured=if(response?.getBoolean("ok")==true && bitmap!=null)GlassFrame(bitmap,response.getInt("width"),
        response.getInt("height"),response.getLong("stamp"),pyramid,physicalId=response.getString("physicalId")?:"unknown",
        displayId=captureDisplay,rotation=response.getInt("rotation"),exclusions=valid.joinToString(" | ")) else null
    val mapped=firstOnLeg && priority && captured!=null && SystemClock.elapsedRealtime()<startupUntil &&
        PanelIdentity.acceptCapture(panels,captured.physicalId,captured.width,captured.height,captured.rotation,
            1-outgoingSlot,leg,captured.stamp,SystemClock.elapsedRealtime())
    val incoming=firstOnLeg && captured!=null && PanelIdentity.nativeSlot(captured.physicalId)==1-outgoingSlot
    val destinationReady=if(incoming && captured!=null){
     val display=StandaloneService.instance?.displayForLiveCapture()
     captured.matchesLivePrimary(display,leg) &&
         PanelIdentity.nativePrimaryMatches(display,1-outgoingSlot,captured.width,captured.height,leg)
    }else false
    val obsolete=remap!=null && !remap.accepts(captured,LiveAngles.liveV2SessionStart()) && !(mapped && destinationReady)
    if(obsolete || incoming && !destinationReady || firstOnLeg && captured==null){
     // A mixed read or a failed shutter cannot replace the last usable buffer.
     // Its physical identity, rotation and age are still checked at every draw.
     discarded++
     (pyramid+listOfNotNull(bitmap)).distinct().forEach{it.recycle()}
     if(captured==null && firstOnLeg)main.postDelayed(this,retryDelay(32)) else this.run()
     return@Runnable
    }
    if(remap!=null){
     HandoffStartupTrace.event("CAPTURE_IN_FLIGHT_ADOPTED","source=${captured?.physicalId} capture=${captured?.stamp}")
    }
    if(captured!=null){
     if(priority && (!early || destinationReady)){
      if(early)deliveredHandoffLeg=leg
      HandoffStartupTrace.event("FIRST_DESTINATION_CAPTURE","session=$stroke leg=$leg source=${captured.physicalId} deliveryMs=$lastDeliveryMs")
     }
     if(recoveryStarted>0L){RecoveryLog.add("Glass wake recovery first capture: D$captureDisplay ${captured.width}x${captured.height}; +${SystemClock.elapsedRealtime()-recoveryStarted} ms");recoveryStarted=0L;recoveryFailure=""}
     if(stroke>0 && LiveV2Outgoing.earlyHandoff && captured.physicalId==LiveV2Outgoing.physical)
      LiveV2Outgoing.rememberPrimary(captured,StandaloneService.instance?.displayForLiveCapture())
     if(pacingStart>0)FlashCapture.legacyImage(pacingStart,captured.physicalId,captured.stamp,same)
     frame=captured;CoverBridge.remember(captured);CoverStartupTrace.capture(captured);HandoffStartupTrace.capture(captured)
     if(DiagnosticWindow.active())HandoffStartupTrace.event("CAPTURE_PIPELINE","captureAndQueueMs=${captureDone-started/1_000_000}; mipMs=$mipMs; deliveryMs=$lastDeliveryMs")
     if(mapped)StandaloneService.instance?.onCapturePanelMapping(panels)
     refreshPrimaryRenderer()
     val now=SystemClock.elapsedRealtime()
     if(measuredStart==0L)measuredStart=now
     measuredFrames++
     if(now-measuredStart>=1000){measuredFps=measuredFrames*1000f/(now-measuredStart);measuredFrames=0;measuredStart=now}
     if(now>=statusAt || statusDisplay!=captureDisplay){statusAt=now+1000;statusDisplay=captureDisplay;status="Content target $targetFps FPS · measured ${"%.1f".format(measuredFps)} captures/s · D$captureDisplay · ${response?.getString("backend") ?: "layer capture"}"}
    }
    else{frame=null;statusAt=0;status="Glass unavailable; debug-style fallback: $message";if(recoveryStarted>0L && recoveryFailure!=message){recoveryFailure=message;RecoveryLog.add("Glass wake recovery capture failed: $message")}}
    main.postDelayed(this,if(frame==null)retryDelay(600L) else RenderQuality.delay(targetFps,SystemClock.elapsedRealtimeNanos()-started))
   }else{
    discarded++
    // Never published: these buffers cannot be referenced by a renderer.
    (pyramid+listOfNotNull(capturedBitmap)).distinct().forEach{it.recycle()}
    if(clients>0 && !suspended)main.post(this)
   }}
   if(priority){
    if(!early)prioritizedStroke=stroke
    delivery.postAtFrontOfQueue(deliver)
   }else delivery.post(deliver)
  }
 }}
 fun freeze(labelled:Boolean=false,done:(GlassFrame?,String)->Unit){
  val requestedAt=SystemClock.elapsedRealtime()
  val valid=surfaces.values.filter{it.isValid}.take(8)
  if(valid.isEmpty()){done(null,"Waiting for overlay exclusion surface");return}
  executor.execute{
   val p=Parcel.obtain();val r=Parcel.obtain();var captured:GlassFrame?=null;var note="Outgoing capture unavailable"
   val captureStarted=SystemClock.elapsedRealtime()
   try{
    p.writeInterfaceToken(GlassCapture.TOKEN);p.writeInt(valid.size);valid.forEach{p.writeTypedObject(it,0)}
    LiveAngles.captureBinder().transact(3,p,r,0);r.readException();val result=r.readBundle(Bitmap::class.java.classLoader)
    val bitmap=result?.getParcelable("bitmap",Bitmap::class.java)
    if(result?.getBoolean("ok")==true && bitmap!=null){val source=result.getString("physicalId")?:"unknown"
     val w=result.getInt("width");val h=result.getInt("height");val stamp=result.getLong("stamp")
     val tagged=if(labelled)bitmap.copy(Bitmap.Config.ARGB_8888,true).also{copy->
      val canvas=android.graphics.Canvas(copy);val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
      val size=(copy.width/28f).coerceAtLeast(16f);val bar=size*2.7f
      val panel=if(minOf(w,h).toFloat()/maxOf(w,h)>.7f)"INNER" else "COVER"
      for(y in listOf(copy.height*.16f,copy.height*.78f)){
       paint.color=android.graphics.Color.MAGENTA;canvas.drawRect(0f,y,copy.width.toFloat(),y+bar,paint)
       paint.color=android.graphics.Color.BLACK;paint.textSize=size;paint.typeface=android.graphics.Typeface.DEFAULT_BOLD
       canvas.drawText("FROZEN $panel #${stamp%100000}",8f,y+size,paint)
       paint.textSize=size*.62f;canvas.drawText("src D${result.getInt("displayId")} / ${source.takeLast(8)} / ${w}x${h}",8f,y+size*2f,paint)
      }
      bitmap.recycle()
     } else bitmap
     captured=GlassFrame(tagged,w,h,stamp,levels=levels(tagged),physicalId=source,displayId=result.getInt("displayId"));note="source D${result.getInt("displayId")} physical=$source; label=$labelled; "+"capture ${SystemClock.elapsedRealtime()-captureStarted} ms; queue ${captureStarted-requestedAt} ms"}
    else note=result?.getString("error")?:note
   }catch(e:Exception){note=e.message?:note}finally{p.recycle();r.recycle()}
   val f=captured;val message=note;main.post{done(f,message)}
  }
 }
 // V2 samples the real primary at a bounded content cadence. This deliberately
 // avoids per-frame task/window dumps, snapshot opacity waits and saved photos.
 // The caller pins the physical route and rejects late/obsolete delivery.
 fun liveDisplay(physical:String,maxSide:Int,done:(GlassFrame?,String)->Unit)=
  liveDisplay(physical,maxSide,false,null,done)
 fun liveDisplay(physical:String,maxSide:Int,outgoing:Boolean,onAcquiredFrame:((GlassFrame)->Unit)?,done:(GlassFrame?,String)->Unit)=
  liveDisplay(physical,maxSide,outgoing,onAcquiredFrame,null,{true},done)
 fun liveDisplay(physical:String,maxSide:Int,outgoing:Boolean,onAcquiredFrame:((GlassFrame)->Unit)?,previous:GlassFrame?,stillNeeded:()->Boolean,done:(GlassFrame?,String)->Unit){
  val excluded=surfaces.values.filter{it.isValid}
  if(excluded.isEmpty()||excluded.size>64){done(null,"Live exclusion surfaces unavailable");return}
  val ticket=if(outgoing)LiveV2Outgoing.captureAt else 0L
  val early=outgoing && LiveV2Outgoing.earlyHandoff
  fun wanted()=stillNeeded() && (!outgoing || (ticket>0 && ticket==LiveV2Outgoing.captureAt &&
      SystemClock.elapsedRealtime()-ticket in 0..LiveV2SourcePolicy.CAPTURE_WINDOW_MS))
  (if(outgoing)exactExecutor else executor).execute{
   if(!wanted()){delivery.post{done(null,"Display changed before capture")};return@execute}
   val p=Parcel.obtain();val r=Parcel.obtain();var captured:GlassFrame?=null;var note="Live display capture unavailable"
   try{
    p.writeInterfaceToken(GlassCapture.TOKEN);p.writeInt(excluded.size);excluded.forEach{p.writeTypedObject(it,0)}
    p.writeInt(0);p.writeString(physical);p.writeInt(maxSide);if(outgoing){p.writeInt(1);if(early)p.writeInt(1)}
    LiveAngles.captureBinder().transact(1,p,r,0);r.readException();val b=r.readBundle(Bitmap::class.java.classLoader)
    val bitmap=b?.getParcelable("bitmap",Bitmap::class.java)
    if(b?.getBoolean("ok")==true&&bitmap!=null){
     if(!wanted()){bitmap.recycle();throw IllegalStateException("Display changed during capture")}
     val image=GlassFrame(bitmap,b.getInt("width"),b.getInt("height"),b.getLong("stamp"),
      physicalId=b.getString("physicalId")?:"unknown",displayId=b.getInt("displayId"),rotation=b.getInt("rotation"),
      exclusions="V2 live primary; owned effects excluded; native display content")
     val publishRaw=early && onAcquiredFrame!=null && image.displayId==0 && image.physicalId==physical &&
         bitmap.width==image.width && bitmap.height==image.height &&
         LiveV2SourcePolicy.freshCapture(ticket,image.stamp,SystemClock.elapsedRealtime())
     val effectPixels=if(publishRaw){
      // The UI and the worker may now read the same immutable bitmap. The
      // full glass frame owns a separate copy that can be discarded independently.
      delivery.postAtFrontOfQueue { onAcquiredFrame?.invoke(image) }
      LiveV2Outgoing.acquired(ticket)
      bitmap.copy(Bitmap.Config.ARGB_8888,false) ?: throw IllegalStateException("No readable glass frame")
     }else bitmap
     try {
      captured=prepareLiveCapture(if (effectPixels===bitmap) image else image.copy(bitmap=effectPixels),previous) {
       levels(it,stillCurrent=::wanted)
      }
     }
     catch(failure:Throwable){effectPixels.recycle();throw failure}
    }
    note=b?.getString("error")?:b?.getString("backend")?:note
   }catch(e:Exception){note=e.message?:note}catch(e:OutOfMemoryError){note="Outgoing image allocation failed"}finally{p.recycle();r.recycle()}
   val result=captured;val message=note;delivery.post{done(result,message)}
  }
 }
 fun incoming(task:Int,physical:String,targetDisplay:Int=1,blurLevels:Boolean=true,includeWallpaper:Boolean=false,workspaceTasks:IntArray?=null,homeReference:HomeContentPolicy.Sample?=null,expectOpaque:Boolean=false,appRasterPercent:Int=0,captureExecutor:java.util.concurrent.Executor=exactExecutor,prefetchKey:String="",done:(GlassFrame?,String)->Unit){
  val overlays=surfaces.values.filter{it.isValid}
  if(overlays.isEmpty()){done(null,"No exclusion surface");return}
  // Exclude our photo leaves from the retained image, not just from later probes.
  // A wallpaper already baked into a snapshot cannot be detected by excluding live layers.
  val photos=try{if(includeWallpaper)emptyList() else org.duofold.live.wallpaperlayer.WallpaperProbeSurfaces.captureExclusions().toList()}
   catch(e:Exception){done(null,"Wallpaper exclusion unavailable: ${e.message}");return}
  val valid=overlays+photos
  if(valid.size>64){done(null,"Too many capture exclusion surfaces");return}
  val tracing=DiagnosticWindow.active()
  if(tracing)RecoveryLog.add("B8 EXACT_CAPTURE_REQUEST task=$task physical=$physical display=$targetDisplay overlays=${overlays.size} photos=${photos.size} early=${prefetchKey.isNotEmpty()}")
  val requestedAt=if(tracing)SystemClock.elapsedRealtime() else 0L
  captureExecutor.execute{
   val workerStarted=if(tracing)SystemClock.elapsedRealtime() else 0L
   val p=Parcel.obtain();val r=Parcel.obtain();var frame:GlassFrame?=null;var note="Capture unavailable"
   try{p.writeInterfaceToken(GlassCapture.TOKEN);p.writeInt(valid.size);valid.forEach{p.writeTypedObject(it,0)};p.writeInt(targetDisplay);p.writeInt(task);p.writeString(physical)
    if(workspaceTasks!=null)p.writeIntArray(workspaceTasks)
    else if(includeWallpaper){p.writeInt(if(homeReference==null)0 else 1);homeReference?.let{p.writeInt(it.count);p.writeInt(it.visible);p.writeInt(it.solid)}}
    else {p.writeInt(if(expectOpaque)1 else 0);p.writeInt(appRasterPercent)}
    if(prefetchKey.isNotEmpty())p.writeString(prefetchKey)
    LiveAngles.captureBinder().transact(if(workspaceTasks!=null)11 else if(includeWallpaper)9 else 5,p,r,0);r.readException();val b=r.readBundle(Bitmap::class.java.classLoader)
    val bitmap=b?.getParcelable("bitmap",Bitmap::class.java)
    if(b?.getBoolean("ok")==true&&bitmap!=null)frame=GlassFrame(bitmap,b.getInt("width"),b.getInt("height"),b.getLong("stamp"),levels=if(blurLevels)levels(bitmap) else emptyList(),physicalId=b.getString("physicalId")?:"",displayId=targetDisplay,rotation=b.getInt("rotation"),exclusions=b.getString("provenance")?:valid.joinToString(" | "),homeContent=b.getIntArray("homeContent")?.takeIf{it.size==3}?.let{HomeContentPolicy.Sample(it[0],it[1],it[2])},systemBars=b.getParcelableArrayList("systemBars",Bundle::class.java).orEmpty(),windowObservedAt=b.getLong("windowObservedAt",b.getLong("homeWindowObservedAt")),opaqueAppReference=b.getBoolean("opaqueAppReference"),blurRadiusScale=b.getFloat("blurRadiusScale",1f))
    note=(b?.getString("error")?:b?.getString("provenance")?:"Selected-app display capture complete")+"; bars="+(b?.getString("systemBarEvidence")?:"unmeasured")
   }catch(e:Exception){note=e.message?:note}finally{p.recycle();r.recycle()}
   // The incoming handoff uses this darkness check to accept or retry a frame.
   val f=frame?.let { image ->
    val darkSamples=runCatching {
    val small=Bitmap.createScaledBitmap(image.bitmap,32,32,true)
    val readable=if(small.config==Bitmap.Config.HARDWARE)small.copy(Bitmap.Config.ARGB_8888,false) else small
    try { val colors=IntArray(1024);readable.getPixels(colors,0,32,0,0,32,32)
     colors.count{android.graphics.Color.red(it)<=12&&android.graphics.Color.green(it)<=12&&android.graphics.Color.blue(it)<=12}
    } finally {if(readable!==small)readable.recycle();if(small!==image.bitmap)small.recycle()}
    }.getOrDefault(-1)
    image.copy(darkSamples=darkSamples)
   }
   val message=note;val processedAt=if(tracing)SystemClock.elapsedRealtime() else 0L
   delivery.post{
    if(tracing&&DiagnosticWindow.active()){
     RecoveryLog.add("B8 CAPTURE_DELIVERY physical=$physical display=$targetDisplay workerQueueMs=${workerStarted-requestedAt} captureAndProcessingMs=${processedAt-workerStarted} mainQueueMs=${SystemClock.elapsedRealtime()-processedAt} async=true")
     val pixels=f?.darkSamples?.takeIf{it>=0}?.let{"darkSamples=$it/1024"}?:"pixel sample unavailable"
     RecoveryLog.add("B8 CAPTURE_PIXELS physical=$physical display=$targetDisplay stamp=${f?.stamp} $pixels provenance=$message")
    }
    done(f,message)
   }
  }
 }
 fun incomingReady(task:Int,physical:String,width:Int,height:Int,done:(Boolean,String)->Unit){incomingReadyTimed(task,physical,width,height){ok,note,_->done(ok,note)}}
 fun incomingReadyTimed(task:Int,physical:String,width:Int,height:Int,workspaceTasks:IntArray?=null,done:(Boolean,String,Long)->Unit){readinessExecutor.execute{
  val p=Parcel.obtain();val r=Parcel.obtain();var ready=false;var note="Unavailable"
  try{p.writeInterfaceToken(GlassCapture.TOKEN);p.writeInt(task);p.writeString(physical);p.writeInt(width);p.writeInt(height);if(workspaceTasks!=null)p.writeIntArray(workspaceTasks);LiveAngles.captureBinder().transact(if(workspaceTasks!=null)12 else 4,p,r,0);r.readException();val b=r.readBundle();ready=b?.getBoolean("ok")==true;note=b?.getString("error")?:note}
  catch(e:Exception){note=e.message?:note}finally{p.recycle();r.recycle()}
  // Timestamp the completed check on its worker, before any main-thread delivery delay.
  val ok=ready;val message=note;val observedAt=SystemClock.elapsedRealtime();delivery.post{done(ok,message,observedAt)}
 }}
 fun foldSetting(action:String,original:String?,done:(Bundle)->Unit){settingsExecutor.execute{
  val p=Parcel.obtain();val r=Parcel.obtain();val response=try{
   p.writeInterfaceToken(GlassCapture.TOKEN);p.writeString(action);if(action=="restore")p.writeString(original)
   LiveAngles.captureBinder().transact(2,p,r,0);r.readException();r.readBundle(javaClass.classLoader)?:Bundle()
  }catch(e:Exception){Bundle().apply{putString("error",e.message)}}finally{p.recycle();r.recycle()}
  main.post{done(response)}
 }}
}
