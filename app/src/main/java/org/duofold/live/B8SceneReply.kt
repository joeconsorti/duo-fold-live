package org.duofold.live

import android.os.Bundle

/** Published by the renderer. Only the hinge reader marshals a reply into a Bundle. */
internal sealed interface B8SceneReply {
 fun writeTo(out:Bundle)

 object Empty:B8SceneReply {
  override fun writeTo(out:Bundle) {}
 }

 class Held(private val session:Long,private val until:Long):B8SceneReply {
  override fun writeTo(out:Bundle) {
   out.putLong("session",session)
   out.putLong("heldUntil",until)
  }
 }

 class Ready(
  private val session:Long,private val revision:Int,private val observedAt:Long,
  private val pauseReturnAt:Long,private val pauseCompleteAt:Long,private val pauseCompletePhysical:String,
  private val primaryCheck:Long,private val readyAt:Long,private val readyStartedAt:Long,private val readyPhysical:String,
  private val capturedPhysical:String,private val capturedRevision:Int,private val capturePaused:Boolean,
  private val prepared:Boolean,private val primary:String,private val commitAt:Long,
  private val animated:Boolean,private val nativePrimary:Boolean
 ):B8SceneReply {
  override fun writeTo(out:Bundle) {
   out.putLong("session",session)
   out.putInt("sceneRevision",revision)
   out.putLong("observedAt",observedAt)
   out.putLong("pauseReturnAt",pauseReturnAt)
   out.putLong("pauseCompleteAt",pauseCompleteAt)
   out.putString("pauseCompletePhysical",pauseCompletePhysical)
   out.putLong("primaryCheck",primaryCheck)
   out.putLong("readyAt",readyAt)
   out.putLong("readyStartedAt",readyStartedAt)
   out.putString("readyPhysical",readyPhysical)
   out.putString("capturedPhysical",capturedPhysical)
   out.putInt("capturedRevision",capturedRevision)
   out.putBoolean("capturePaused",capturePaused)
   out.putBoolean("prepared",prepared)
   out.putString("primary",primary)
   out.putLong("commitAt",commitAt)
   out.putBoolean("animated",animated)
   out.putBoolean("nativePrimary",nativePrimary)
  }
 }
}
