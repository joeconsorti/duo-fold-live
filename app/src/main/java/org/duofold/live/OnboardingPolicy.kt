package org.duofold.live
/** 0 unseen; 1 started; 2 complete; 3 preserved upgrade. No wallpaper writes here. */
object OnboardingPolicy {
 // Application startup writes these before MainActivity; they are not user setup.
 private val automaticKeys=setOf("cloud_fold_awake_default","keep_awake_opt_in","auto_keep_cover_awake","cover_preview","dual","defaults_170_applied","animation_mode","preview_default_203")
 fun hasLegacySettings(keys:Set<String>):Boolean = keys.any { it !in automaticKeys }
 fun needsRecovery(marker:Int, wallpaperVerified:Boolean, interruptedRepair:Boolean=false):Boolean =
  !wallpaperVerified && (marker==3 || (marker==2 && interruptedRepair))
 fun needsSetup(marker:Int, legacyData:Boolean, packageWasUpdated:Boolean):Boolean =
  when(marker) { 1 -> true; 2,3 -> false; else -> !legacyData && !packageWasUpdated }
}
