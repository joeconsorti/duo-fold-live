package org.duofold.live
import android.os.SystemClock
import androidx.compose.runtime.*
/** Main-thread coordinator. Only the captured outgoing panel may display a frozen frame. */
internal object HandoffFrames {
 var frame by mutableStateOf<GlassFrame?>(null);private set
 var status="Freeze handoff idle";private set
 private var sourceInner=false;private var preparing=false;private var active=false
 private var unavailableSince=0L
 @Volatile private var peerSession=0L
 @Volatile private var peerStamp=0L
 @Volatile private var committedPeer=0L
 private var committingPeer=0L
 private var peerCandidate:GlassFrame?=null
 @JvmStatic fun peerCommittedSession()=committedPeer
 fun peerDrawn(view:android.view.View,content:GlassFrame){
  val ticket=peerSession
  if(ticket==0L || ticket==committingPeer || ticket==committedPeer || content!==frame ||
      content.stamp!=peerStamp || view.display?.displayId!=0 || !view.isAttachedToWindow)return
  committingPeer=ticket
  view.viewTreeObserver.registerFrameCommitCallback{
   if(committingPeer==ticket)committingPeer=0L
   if(ticket==peerSession && content===frame && view.isAttachedToWindow && view.display?.displayId==0 &&
       content.fitsPeer(view.display,view.width,view.height)){
    committedPeer=ticket
    LiveAngles.handoffReady()
   }
  }
 }

 @JvmStatic fun updatePeer(info:android.os.Bundle?, usable:Boolean){
  if(!usable || info==null || !info.getBoolean("prepareSource")){
   if(peerSession!=0L || frame!=null || preparing)clear()
   return
  }
  val ticket=info.getLong("session")
  if(ticket<=0L)return
  if(ticket!=peerSession){clear();peerSession=ticket;retryAt=0L}
  val now=SystemClock.elapsedRealtime()
  if(frame!=null || preparing || now<retryAt)return
  peerCandidate?.let{candidate->
   if(!info.getBoolean("showSource"))return
   peerCandidate=null
   if(now-candidate.stamp in 0L..350L){
    frame=candidate;peerStamp=candidate.stamp
    return
   }
  }
  val task=info.getInt("task",-1)
  val source=info.getString("source") ?: return
  if(task<0 || !source.startsWith("local:"))return
  val epoch=generation
  sourceInner=info.getBoolean("closing");preparing=true
  GlassFrames.incoming(task,source,0){captured,_->
   if(epoch!=generation || ticket!=peerSession)return@incoming
   preparing=false
   if(captured!=null && captured.physicalId==source && captured.displayId==0 && captured.stamp>=ticket){
    peerCandidate=captured
    LiveAngles.handoffReady()
   }else retryAt=SystemClock.elapsedRealtime()+150L
  }
 }
 private var generation=0;private var retryAt=0L;private var readyAt=0L
 @Volatile private var ready=-1
 @JvmStatic fun readySource():Int=ready
 @JvmStatic fun clear(){generation++;peerSession=0L;peerStamp=0L;committedPeer=0L;committingPeer=0L;peerCandidate=null;frame=null;preparing=false;active=false;ready=-1;readyAt=0;status="Freeze handoff idle"}
 fun forPanel(inner:Boolean):GlassFrame?=frame?.takeIf{sourceInner==inner}
 @JvmStatic fun update(inner:Boolean,dual:Boolean,angle:Float,fresh:Boolean,openThreshold:Float,enabled:Boolean,labelled:Boolean,showLabel:Boolean){
  if(peerSession!=0L)clear()
  val now=SystemClock.elapsedRealtime()
  if(!enabled || !fresh){
   if(unavailableSince==0L)unavailableSince=now
   ready=-1
   if(now-unavailableSince>=300)clear()
   return
  }
  unavailableSince=0L
  if(dual){active=true;return}
  if(active){clear();return}
  if(!(if(labelled)ScreenshotStartupPolicy.mayStart(inner,angle,openThreshold) else FoldThreshold.canStart(angle,openThreshold))){clear();return}
  if(ready>=0){if(inner!=sourceInner || now-readyAt>1500){clear();retryAt=now+200};return}
  if(preparing || now<retryAt)return
  preparing=true;sourceInner=inner;val gen=++generation
  status="Capturing outgoing ${if(inner) "inner" else "cover"} before display switch"
  GlassFrames.freeze(labelled&&showLabel){captured,note->
   if(gen!=generation)return@freeze
   preparing=false
   val nowCapture=SystemClock.elapsedRealtime()
   if(captured!=null && FreezePolicy.accepts(inner,captured.width,captured.height,captured.stamp,nowCapture)){
    frame=captured;readyAt=nowCapture;ready=if(inner)1 else 0
    LiveAngles.handoffReady()
    status="Frozen ${if(inner) "inner" else "cover"} ${captured.width}×${captured.height}; ready for incoming display · $note"
    RecoveryLog.add(status)
   }else{status="Freeze handoff waiting: $note";retryAt=nowCapture+500;RecoveryLog.add(status)}
  }
 }
}
