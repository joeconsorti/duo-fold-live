package org.duofold.live

import android.content.Context
import android.graphics.*
import android.hardware.HardwareBuffer
import android.hardware.SyncFence
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.SurfaceControl
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.Executor
import java.util.function.Consumer
import java.util.concurrent.TimeUnit

/** A bounded buffer producer, independent of WindowManager/SurfaceView.
 * A buffer is reusable only after the compositor's release fence signals.
 * Root visibility and rendered content are submitted in the SAME transaction.
 */
// Created only for the Android 15+ LiveB8Scene.supported() route.
@android.annotation.TargetApi(35)
internal class B8BufferLayer @JvmOverloads constructor(
 private val context:Context,private val root:SurfaceControl,
 width:Int,height:Int,logicalWidth:Int,logicalHeight:Int,private val opaque:Boolean=true,
 private val maxBuffers:Int=3,private val detailedTimings:Boolean=true,
 private var presentSamples:PanelPresentSamples?=null, layerName:String="DuoB8MovingAppPixels"
):AutoCloseable {
 var width=width;private set
 var height=height;private set
 // The shell keeps ownership of the black opening guard. This is our parcelled reference.
 var openingGuard:SurfaceControl?=null
 var preferredFrameRate=60f
 private var layerConfigured=false
 private var geometryDirty=true
 private var appliedFrameRate=Float.NaN
 private var logicalWidth=logicalWidth
 private var logicalHeight=logicalHeight
 // Three slots normally; normal Duo's cover may grow to four on demand.
 // This is storage for buffers still owned by the compositor, NOT permission
 // to queue more frames (B8FramePipeline still bounds unfinished frames to two).
 // Independent waits avoid both 8 ms polling
 // quantization and a slow fence holding up another panel's released buffer.
 // Cleanup is checked between 32 ms waits; no unbounded thread creation.
 companion object{private val releases=Executors.newFixedThreadPool(6){job->Thread(job,"Duo-buffer-release").apply{isDaemon=true}}}
 // Keep owner state on the main looper, but let ready GPU work pass View
 // traversal synchronization barriers during a panel remap.
 private val main=Handler.createAsync(Looper.getMainLooper())
 private var maxCallbackQueueMs=0L
 private val callbacks=Executor{main.post(it)}
 private val timedCallbacks=if(!detailedTimings) callbacks else Executor{command->val queuedAt=SystemClock.elapsedRealtime();main.post{
  maxCallbackQueueMs=maxOf(maxCallbackQueueMs,SystemClock.elapsedRealtime()-queuedAt);command.run()
 }}
 @Volatile private var closed=false
 var onBufferAvailable:(()->Unit)?=null
 private var waitingForBuffer=false
 private var maxReleaseQueueMs=0L
 private var releaseWakeups=0
 private var fenceTimeouts=0;private var bufferMisses=0;private var maxFenceMs=0L
 private val timingHistory=if(detailedTimings)B8BufferTimings() else null
 fun stopPacing(){presentSamples=null}
 fun timingReport()=timingHistory?.report().orEmpty()
 fun releaseTimingReport()=timingHistory?.releaseReport().orEmpty()
 fun gpuTimingReport()=timingHistory?.gpuReport().orEmpty()
 private fun B8BufferTimings?.stamp()=if(this==null)0L else System.nanoTime()
 private var releaseWakeAt=0L
 fun capacityReport()="buffers=${slots.size}/$maxBuffers misses=$bufferMisses fenceTimeouts=$fenceTimeouts"
 fun report()="buffers=${slots.size} limit=$maxBuffers busy=${slots.count{it.busy&&!it.closed}} retired=${slots.count{it.closed}} bufferMisses=$bufferMisses fenceTimeouts=$fenceTimeouts maxFenceMs=$maxFenceMs maxCallbackQueueMs=$maxCallbackQueueMs maxReleaseQueueMs=$maxReleaseQueueMs releaseWakeups=$releaseWakeups refreshVoteHz=$preferredFrameRate vsyncPaced=true asyncCallbacks=true releaseDriven=true"
 private class Slot(val w:Int,val h:Int):AutoCloseable {
  val buffer=HardwareBuffer.create(w,h,HardwareBuffer.RGBA_8888,1,
   HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_COMPOSER_OVERLAY)
  val renderer=try{HardwareBufferRenderer(buffer)}catch(e:Exception){buffer.close();throw e}
  val node=RenderNode("DuoB8Frame").apply{setPosition(0,0,w,h)}
  var busy=false;var drawing=false;var closed=false
  init{renderer.setContentRoot(node)}
  override fun close(){if(!closed){closed=true;renderer.close();node.discardDisplayList();buffer.close()}}
 }
 private val slots=ArrayList<Slot>()
 val layer=SurfaceControl.Builder().setName(layerName).setParent(root).setBufferSize(width,height).build()
 // Prepare one slot alongside capture. Grow only when an unreleased compositor
 // buffer requires it; first presentation no longer allocates all six panel slots.
 init{require(maxBuffers in 3..4);try{slots.add(Slot(width,height))}catch(e:Exception){close();throw e}}
 fun resize(w:Int,h:Int,logicalW:Int,logicalH:Int){
  check(!closed&&slots.none{it.drawing}){"Resize while GPU frame pending"}
  require(w>0&&h>0&&logicalW>0&&logicalH>0)
  width=w;height=h;logicalWidth=logicalW;logicalHeight=logicalH
  geometryDirty=true
  // Do not hide, clear or replace the layer. Compositor-owned old-size slots
  // count toward the same session cap until their release fences signal.
 }
 @JvmOverloads fun draw(paint:(Canvas)->Unit,presented:()->Unit,failed:(String)->Unit,rootCrop:()->Rect?,canSubmit:()->Boolean,latched:()->Unit,submitted:()->Unit,revealOpening:Boolean=false):Boolean {
  if(closed)return false
  val timings=timingHistory?.takeIf{DiagnosticWindow.active()}
  val delivery=if(timings==null)callbacks else timedCallbacks
  if(releaseWakeAt>0){timings?.record(B8BufferTimings.RELEASE_TO_DRAW,System.nanoTime()-releaseWakeAt);releaseWakeAt=0L}
  // Reclaim retired or wrong-size storage and find a free slot in one pass.
  var available:Slot?=null
  for(index in slots.indices.reversed()){
   val existing=slots[index]
   if(existing.drawing)continue
   if(existing.closed||(!existing.busy&&(existing.w!=width||existing.h!=height))){
    existing.close()
    slots.removeAt(index)
   }else if(!existing.busy){
    available=existing
   }
  }
  val slot=available?:if(slots.size<maxBuffers){
   try{Slot(width,height).also{slots.add(it)}}catch(e:Exception){failed("scene buffer allocation: ${e.javaClass.simpleName}");return false}
  }else{bufferMisses++;waitingForBuffer=true;return false}
  waitingForBuffer=false
  slot.busy=true;slot.drawing=true
  val heldAt=timings.stamp()
  try{
   val recordAt=timings.stamp()
   val canvas=slot.node.beginRecording();try{canvas.drawColor(if(opaque)Color.BLACK else Color.TRANSPARENT,PorterDuff.Mode.SRC);paint(canvas)}finally{slot.node.endRecording()}
   timings?.record(B8BufferTimings.RECORD,System.nanoTime()-recordAt)
   val renderAt=timings.stamp()
   val renderDelivery=if(timings==null)delivery else Executor{command->
    val readyAt=System.nanoTime()
    timings?.record(B8BufferTimings.RENDER_CALLBACK,readyAt-renderAt)
    delivery.execute{
     timings?.record(B8BufferTimings.RENDER_DELIVERY,System.nanoTime()-readyAt);command.run()
    }
   }
   slot.renderer.obtainRenderRequest().setColorSpace(ColorSpace.get(ColorSpace.Named.SRGB)).draw(renderDelivery){result->
    slot.drawing=false
    val fence=result.fence
    if(closed){fence.close();slot.close();return@draw}
    if(result.status!=HardwareBufferRenderer.RenderResult.SUCCESS){fence.close();slot.close();failed("GPU render status=${result.status}");return@draw}
    // Nonblocking observation only. A pending fence remains owned by the
    // compositor; no new waits, copies, worker jobs or retained fence handles.
    timings?.renderFence(renderAt,System.nanoTime(),runCatching{fence.signalTime}.getOrDefault(SyncFence.SIGNAL_TIME_INVALID))
    try{
     // A display can rotate while the GPU finishes the frame. Keep the previous buffer installed.
     if(!canSubmit()){slot.close();return@draw}
     val submitAt=timings.stamp()
     SurfaceControl.Transaction().use{t->
      t.setBuffer(layer,slot.buffer,fence,Consumer<SyncFence>{released->
       // await wakes on the actual signal. The 32 ms slice is only a cleanup
       // cancellation bound, not a delay after a signaled fence. Never wait on
       // the main/render thread; timeout retires a slot rather than reusing it.
       val began=System.nanoTime()
       timings?.record(B8BufferTimings.RELEASE_CALLBACK,began-submitAt)
       val signal=try{released.signalTime}catch(_:Exception){SyncFence.SIGNAL_TIME_INVALID}
       if(!released.isValid || (signal>=0L && signal!=SyncFence.SIGNAL_TIME_PENDING)){
        // Already returned by the compositor. Reuse still goes through the owning main handler.
        released.close()
        deliverRelease(slot,true,timings,heldAt,began,began,timings.stamp(),signal)
       }else releases.execute{
        val workerAt=timings.stamp()
        var reusable=false
        var signalAt=SyncFence.SIGNAL_TIME_INVALID
        try{
         while(!closed){
          val left=2000-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-began)
          if(left<=0)break
          if(released.await(Duration.ofMillis(minOf(32L,left)))){reusable=true;break}
         }
         if(reusable && timings!=null)signalAt=runCatching{released.signalTime}.getOrDefault(SyncFence.SIGNAL_TIME_INVALID)
        }catch(e:Exception){reusable=false}finally{released.close()}
        deliverRelease(slot,reusable,timings,heldAt,began,workerAt,timings.stamp(),signalAt)
       }
      })
      if(!layerConfigured){
       t.setDataSpace(layer,android.hardware.DataSpace.DATASPACE_SRGB).setPosition(layer,0f,0f)
        .setLayer(layer,1).setOpaque(layer,opaque).setVisibility(layer,true)
      }
      if(geometryDirty){
       t.setCrop(layer,Rect(0,0,width,height)).setScale(layer,logicalWidth.toFloat()/width,logicalHeight.toFloat()/height)
      }
      if(appliedFrameRate!=preferredFrameRate){
       t.setFrameRate(layer,preferredFrameRate,Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS)
      }
      if(revealOpening)openingGuard?.let{t.setVisibility(it,false)}
      t.setCrop(root,rootCrop()).setVisibility(root,true)
       // Submission can prepare the next vsync frame; latch and completion
       // remain separate evidence. Only release fences authorize buffer reuse.
       .addTransactionCommittedListener(delivery){if(!closed)latched()}
       .addTransactionCompletedListener(delivery){stats->
        if(!closed){
         // The fence belongs to this transaction. Read it without waiting; always release the fd.
         presentSamples?.record(runCatching { stats.presentFence.use { it.signalTime } }.getOrDefault(SyncFence.SIGNAL_TIME_INVALID))
         presented()
        }
       }.apply()
      presentSamples?.submitted()
     }
     layerConfigured=true
     geometryDirty=false
     appliedFrameRate=preferredFrameRate
     if(!closed)submitted()
    }catch(e:Exception){slot.close();failed("scene submit: ${e.javaClass.simpleName}")}
    finally{fence.close()}
   }
   return true
  }catch(e:Exception){slot.drawing=false;slot.close();failed("scene draw: ${e.javaClass.simpleName}");return false}
 }
 private fun deliverRelease(slot:Slot,reusable:Boolean,timings:B8BufferTimings?,heldAt:Long,
                            began:Long,workerAt:Long,waitDone:Long,signalAt:Long){
  timings?.releaseReady(began,workerAt,waitDone,signalAt)
  timings?.record(B8BufferTimings.RELEASE_FENCE,waitDone-began)
  val deliveryAt=timings.stamp()
  main.post{
   if(timings!=null){
    val queueNs=System.nanoTime()-deliveryAt
    timings.record(B8BufferTimings.RELEASE_DELIVERY,queueNs)
    maxFenceMs=maxOf(maxFenceMs,TimeUnit.NANOSECONDS.toMillis(waitDone-began))
    maxReleaseQueueMs=maxOf(maxReleaseQueueMs,TimeUnit.NANOSECONDS.toMillis(queueNs))
   }
   if(!reusable&&!closed)fenceTimeouts++
   if(closed||!reusable)slot.close() else {
    timings?.releaseDelivered(heldAt,System.nanoTime(),signalAt);slot.busy=false
   }
   if(!closed&&waitingForBuffer){
    waitingForBuffer=false;releaseWakeups++;releaseWakeAt=timings.stamp();onBufferAvailable?.invoke()
   }
  }
 }
 override fun close(){
  if(closed)return;closed=true;onBufferAvailable=null;waitingForBuffer=false;releaseWakeAt=0L
  runCatching{SurfaceControl.Transaction().use{it.setVisibility(layer,false).setBuffer(layer,null).reparent(layer,null).apply()}}
  openingGuard?.release();openingGuard=null
  layer.release();root.release()
  slots.filter{!it.drawing}.forEach{it.close()}
 }
}
