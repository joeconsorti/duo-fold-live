package org.duofold.live
/** Live primary-surface submissions only. Duo has separate per-session buffer/callback counters. */
internal object FrameTelemetry {
 private class Panel {
  var owner:java.lang.ref.WeakReference<Any>?=null;var start=0L;var last=0L;var intervals=0;var total=0L
  var sampleAt=0L;var summary="No active sample"
 }
 private val panels=arrayOf(Panel(),Panel())
 private class FoldPanel {
  var posts=0;var first=0L;var last=0L;var maxGap=0L;var firstMatch=0L;var firstShade=0L
  fun post(at:Long,matched:Boolean,shade:Boolean=false){
   if(posts>0 && at<=last)return
   if(posts++==0)first=at else maxGap=maxOf(maxGap,at-last)
   last=at
   if(matched && firstMatch==0L)firstMatch=at
   if(shade && firstShade==0L)firstShade=at
  }
  fun describe(start:Long):String {
   if(posts==0)return "no primary glass posts"
   val fps=if(posts>1)java.lang.String.format(java.util.Locale.ROOT,"%.1f",(posts-1)*1e9/(last-first)) else "unmeasured"
   val matched=if(firstMatch==0L)"unmeasured" else (firstMatch/1_000_000-start).toString()
   val shade=if(firstShade>0)" +${firstShade/1_000_000-start} ms" else " unmeasured"
   return "$posts ${if(posts==1)"post" else "posts"}, $fps submitted fps, max gap ${if(posts>1)(maxGap/1_000_000).toString() else "unmeasured"} ms, first matching content $matched ms, first native fold shade$shade"
  }
  fun describeOutgoing(start:Long):String {
   val fps=if(posts>1)java.lang.String.format(java.util.Locale.ROOT,"%.1f",(posts-1)*1e9/(last-first)) else "unmeasured"
   val gap=if(posts>1)"${maxGap/1_000_000} ms" else "unmeasured"
   return "$posts draws, $fps draws/s, max gap $gap, first +${first/1_000_000-start} ms"
  }
 }
 private var session=0L
 private var fold=arrayOf(FoldPanel(),FoldPanel())
 private val history=ArrayDeque<String>()
 private val secondary=linkedMapOf<String,Long>()
 private class OutgoingLeg(val inner:Boolean,val timing:FoldPanel=FoldPanel())
 private val outgoingLegs=linkedMapOf<Long,OutgoingLeg>()
 @Synchronized fun secondaryDraw(token:Long,ticket:Long,inner:Boolean,now:Long){
  if(token<=0 || token!=session || ticket<token || now/1_000_000<ticket)return
  if(outgoingLegs.isNotEmpty() && ticket<outgoingLegs.keys.last())return
  val leg=outgoingLegs.getOrPut(ticket){
   if(outgoingLegs.size==8)outgoingLegs.remove(outgoingLegs.keys.first())
   OutgoingLeg(inner)
  }
  if(leg.inner==inner)leg.timing.post(now,true)
 }
 @Synchronized fun secondaryCommit(token:Long,inner:Boolean,at:Long){
  if(token<=0 || token!=session || at<session)return
  val role=if(inner)"inner own frame" else "cover own frame"
  if(role !in secondary)secondary[role]=at-session
 }
 private fun foldReport()="session=$session  Cover ${fold[0].describe(session)} | Inner ${fold[1].describe(session)}"+
  " | D1 content committed with both screens sampled ON: "+secondary.entries.joinToString { "${it.key} +${it.value} ms" }.ifEmpty { "unmeasured" }+
  " | D1 outgoing animation (View draws): "+outgoingLegs.entries.joinToString { (ticket,leg)->
   "${if(leg.inner)"inner" else "cover"} ${leg.timing.describeOutgoing(ticket)}"
  }.ifEmpty { "unmeasured" }
 @JvmStatic @Synchronized fun liveSession(value:Long){
  if(value==session)return
  if(session!=0L){history.addLast(foldReport());if(history.size>8)history.removeFirst()}
  session=value;secondary.clear();outgoingLegs.clear()
  if(value!=0L)fold=arrayOf(FoldPanel(),FoldPanel())
 }
 @Synchronized fun record(inner:Boolean,owner:Any,now:Long,cost:Long,requested:Float,matched:Boolean=false,shade:Boolean=false){
  if(session>0 && now/1_000_000>=session)fold[if(inner)1 else 0].post(now,matched,shade)
  val p=panels[if(inner)1 else 0]
  if(p.owner?.get()!==owner || p.start==0L || now<=p.last || now-p.last>250_000_000L){
   p.owner=java.lang.ref.WeakReference(owner);p.start=now;p.last=now;p.intervals=0;p.total=0;return
  }
  p.last=now;p.intervals++;p.total+=cost
  if(now-p.start>=1_000_000_000L){
   p.summary=java.lang.String.format(java.util.Locale.ROOT,
    "%.1f submitted fps; %.2f ms draw; %.0f Hz requested; %d intervals / %d ms",
    p.intervals*1e9/(now-p.start),p.total/1e6/p.intervals,requested,p.intervals,(now-p.start)/1_000_000)
   p.sampleAt=now;p.start=now;p.intervals=0;p.total=0
  }
 }
 @Synchronized fun report(now:Long):String {
  fun sample(p:Panel)=p.summary+if(p.sampleAt>0)"; sampleEndedMs=${p.sampleAt/1_000_000}; ageMs=${((now-p.sampleAt)/1_000_000).coerceAtLeast(0)}" else ""
  return "Live Screen primary-surface samples (rolling windows, may precede mode switch; not panel FPS):\n"+
   "Cover: ${sample(panels[0])}\nInner: ${sample(panels[1])}\n"+
   "Duo: use the per-session submitted/presentation-callback FPS above; embedded painter calls are excluded here."+
   (if(history.isEmpty()&&session==0L)"" else "\nLive Screen V2 primary glass surface posts from movement start (secondary draws excluded, visible pixels unmeasured)\n"+
      (history.toList()+if(session!=0L)listOf(foldReport()) else emptyList()).joinToString("\n"))
 }
}
