package org.duofold.live

import android.app.KeyguardManager
import android.content.Context
import android.hardware.display.DisplayManager
import android.os.*
import android.view.Display
import java.util.concurrent.Executors

/** Main-thread owner of one short-lived outgoing image. Incoming capture never consults it. */
internal object B8OutgoingPrefetch {
 private val main=Handler.createAsync(Looper.getMainLooper())
 private val worker=Executors.newSingleThreadExecutor()
 private val policy=OutgoingPrefetchPolicy()
 private var generation=0L
 private var attempt:Attempt?=null
 private var workerBusy=false
 private var starts=0;private var hits=0;private var joins=0;private var misses=0
 private var last="idle"
 private class Attempt(val id:Long,val at:Long,val direction:Int,val context:Context,
  val physical:String,val width:Int,val height:Int,val rotation:Int,val resolution:Int,val liveV2:Boolean,val settings:Map<String,*>) {
  var source:Bundle?=null
  var frame:GlassFrame?=null
  var note=""
  var claimed=false
  var claimedAt=0L
  var callback:((GlassFrame?,String)->Unit)?=null
  var timeout:Runnable?=null
 }
 private fun release(frame:GlassFrame?){frame?:return;(frame.levels+frame.bitmap+listOfNotNull(frame.homeLayer)).distinct().forEach{if(!it.isRecycled)it.recycle()}}
 private fun log(value:String){last=value;RecoveryLog.add("B8 OUTGOING_PREFETCH $value")}
 @JvmStatic fun report()="Outgoing early capture: first travel from a Live Screen V2 endpoint; starts=$starts readyHits=$hits inFlightJoins=$joins fallbacks=$misses; $last; capture-only, software timings"
 private fun enabled(context:Context):Boolean {
  val p=context.getSharedPreferences("standalone",0)
  val duo=p.getBoolean("live_b8_enabled",false)&&p.getBoolean("b8_snapshot_test",false)&&p.getBoolean(HandoffVisualPolicy.KEY,false)
  return StandaloneService.instance!=null&&p.getBoolean("enabled",false)&&!p.getBoolean("dual",false)&&
   (duo||FoldingModeSettings.coordinatedLive(RuntimeSettings.get(context)))&&
   p.getBoolean("closed_hinge_jitter_protection",true)&&LiveAngles.effectAllowed
 }
 private fun live(context:Context)=enabled(context)&&context.getSystemService(PowerManager::class.java).isInteractive&&
  !context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
 private fun geometry(a:Attempt):Boolean {
  val d=a.context.getSystemService(DisplayManager::class.java).getDisplay(0)?:return false
  val size=B8PanelGeometry.size(d)
  return d.state==Display.STATE_ON&&PanelIdentity.identity(d)==a.physical&&d.rotation==a.rotation&&size.x==a.width&&size.y==a.height
 }
 private fun settingsMatch(a:Attempt)=a.settings==a.context.getSharedPreferences("standalone",0).all&&
  RenderQuality.sceneResolution(AdaptiveResolution.effective(a.context.getSharedPreferences("standalone",0)),a.liveV2)==a.resolution
 private fun valid(a:Attempt)=attempt===a&&policy.valid(SystemClock.elapsedRealtime())&&live(a.context)&&geometry(a)&&settingsMatch(a)
 private fun discard(reason:String,notify:Boolean=true){
  val a=attempt?:return
  attempt=null;generation++;a.timeout?.let{main.removeCallbacks(it)}
  release(a.frame);a.frame=null
  val callback=a.callback;a.callback=null
  if(a.claimed)misses++
  log("DISCARD token=${a.id} reason=$reason claimed=${a.claimed}")
  if(notify)callback?.invoke(null,"early capture discarded: $reason")
 }
 @JvmStatic fun clear(reason:String){policy.reset();discard(reason)}
 @JvmStatic @JvmOverloads fun observe(context:Context,response:Bundle,coordinatedLive:Boolean=false){
  val p=context.getSharedPreferences("standalone",0)
  val now=SystemClock.elapsedRealtime()
  val active=(response.getBundle("b8Presentation")?.getLong("session")?:0L)>0L
  // Reuse this poll's power/lock observation; no extra Binder calls on the idle 4 ms path.
  val eligible=enabled(context)&&response.getBoolean("b8Eligible",false)&&response.getBoolean("clientInteractive")&&!response.getBoolean("clientKeyguardLocked")
  val start=policy.update(now,response.getLong("last"),response.getFloat("rawAngle",Float.NaN),
   p.getFloat("closed_threshold",2f),p.getFloat("open_threshold",172f),eligible,active,coordinatedLive)
  val existing=attempt
  if(existing!=null&&(!policy.valid(now)||!eligible))discard("angle/eligibility changed")
  if(start==0||active||workerBusy)return
  discard("next attempt")
  val d=context.getSystemService(DisplayManager::class.java).getDisplay(0)?:return
  val size=B8PanelGeometry.size(d);val physical=PanelIdentity.identity(d)
  if(d.state!=Display.STATE_ON||!PanelIdentityPolicy.known(physical))return
  // A raw-angle excursion on the wrong primary is never a reason to capture.
  val inner=minOf(size.x,size.y).toFloat()/maxOf(size.x,size.y)>.7f
  if(start==1&&inner||start==2&&!inner)return
  val a=Attempt(++generation,now,start,context.applicationContext,physical,size.x,size.y,d.rotation,
   RenderQuality.sceneResolution(AdaptiveResolution.effective(p),coordinatedLive),coordinatedLive,p.all.toMap())
  attempt=a;starts++;workerBusy=true
  log("START token=${a.id} direction=${if(start==1)"opening" else "closing"} raw=${response.getFloat("rawAngle")} at=$now; no power/state/rotation writes")
  val expiry=Runnable{if(attempt===a)discard("350ms age limit")};a.timeout=expiry;main.postDelayed(expiry,OutgoingPrefetchPolicy.MAX_AGE_MS+1)
  worker.execute{
   val parcel=Parcel.obtain();val reply=Parcel.obtain();var source:Bundle?=null;var error="source unavailable"
   try{parcel.writeInterfaceToken(GlassCapture.TOKEN);check(LiveAngles.captureBinder().transact(18,parcel,reply,0)){"source discovery unavailable"};reply.readException()
    source=reply.readBundle();check(source?.getBoolean("ok")==true){source?.getString("error")?:error}
   }catch(e:Exception){error=e.message?:error;source=null}finally{parcel.recycle();reply.recycle()}
   val found=source;val note=error
   main.post{
    workerBusy=false
    if(!valid(a)){if(attempt===a)discard("source discovery expired");return@post}
    if(found==null){discard(note);return@post}
    val nativeLayout=found.getBoolean("home")||found.getBoolean("workspace")
    if(nativeLayout&&org.duofold.live.wallpaperlayer.WallpaperRestore.enabled(a.context)){
     discard("custom wallpaper keeps existing window-capture pacing");return@post
    }
    a.source=found;workerBusy=true
    val percent=if(!nativeLayout)GlassEffectSettings.bufferDimension(p,100,a.resolution) else 0
    log("REQUEST token=${a.id} task=${found.getInt("task")} leadWorkMs=${SystemClock.elapsedRealtime()-a.at}")
    GlassFrames.incoming(found.getInt("task"),a.physical,0,true,includeWallpaper=found.getBoolean("home")||found.getBoolean("workspace"),
     workspaceTasks=if(found.getBoolean("workspace"))found.getIntArray("workspaceTasks") else null,appRasterPercent=percent,
     captureExecutor=worker,prefetchKey=found.getString("sourceKey", "")){frame,captureNote->
      workerBusy=false
      if(!valid(a)){release(frame);if(attempt===a)discard("capture completed after invalidation");return@incoming}
      if(frame==null||frame.physicalId!=a.physical||frame.rotation!=a.rotation||frame.width!=a.width||frame.height!=a.height){
       release(frame);discard("capture rejected: $captureNote");return@incoming
      }
      a.frame=frame;a.note=captureNote
      log("READY token=${a.id} elapsedMs=${SystemClock.elapsedRealtime()-a.at} claimed=${a.claimed} stamp=${frame.stamp}")
      if(a.claimed)deliver(a)
     }
   }
  }
 }
 private fun deliver(a:Attempt){
  if(!valid(a)){discard("reuse validation failed");return}
  val callback=a.callback?:return;val frame=a.frame?:return
  attempt=null;a.frame=null;a.callback=null;a.timeout?.let{main.removeCallbacks(it)}
  val now=SystemClock.elapsedRealtime()
  log("USED token=${a.id} ageMs=${now-a.at} joinWaitMs=${now-a.claimedAt} stamp=${frame.stamp}")
  callback(frame,"early outgoing capture ageMs=${now-a.at}; "+a.note)
 }
 fun claim(info:Bundle,resolution:Int,done:(GlassFrame?,String)->Unit):Boolean {
  val a=attempt?:return false
  val s=a.source
  val sourceKey=info.getString("sourceKey","")
  if(!valid(a)||s==null||s.getString("sourceKey","").isEmpty()||sourceKey!=s.getString("sourceKey")||
   info.getInt("task",-1)!=s.getInt("task",-2)||info.getString("source")!=a.physical||
   info.getBoolean("home")!=s.getBoolean("home")||info.getBoolean("workspace")!=s.getBoolean("workspace")||
   !(info.getIntArray("workspaceTasks")?:intArrayOf()).contentEquals(s.getIntArray("workspaceTasks")?:intArrayOf())||resolution!=a.resolution){
   discard("source/session/settings mismatch",false);misses++;return false
  }
  if(a.claimed)return false
  a.claimed=true;a.claimedAt=SystemClock.elapsedRealtime();a.callback=done
  if(a.frame!=null){hits++;deliver(a)}else{
   joins++
   a.timeout?.let{main.removeCallbacks(it)}
   val remaining=(policy.deadline(a.claimedAt)-a.claimedAt).coerceAtLeast(0)
   val timeout=Runnable{if(attempt===a)discard("in-flight join timeout")};a.timeout=timeout
   main.postDelayed(timeout,remaining)
   log("JOIN token=${a.id} session=${info.getLong("session")} headStartMs=${a.claimedAt-a.at} remainingMs=$remaining")
  }
  return true
 }
}
