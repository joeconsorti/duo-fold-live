package org.duofold.live

import android.content.Context
import java.io.File

object FirstRun {
    /** Classify an untouched installation before migrations write their own preferences. */
    @JvmStatic fun initialize(c: Context) {
        val setup = c.getSharedPreferences("first_run", Context.MODE_PRIVATE)
        if (setup.getInt("state", 0) != 0) return
        val existing = OnboardingPolicy.hasLegacySettings(c.getSharedPreferences("standalone", 0).all.keys) ||
            listOf("photo.jpg", "chosen-home-background.jpg", "layer-report.txt").any { File(c.filesDir, it).exists() }
        val info = c.packageManager.getPackageInfo(c.packageName, 0)
        val fresh = OnboardingPolicy.needsSetup(0, existing, info.lastUpdateTime > info.firstInstallTime)
        setup.edit().putInt("state", if (fresh) 1 else 3).apply()
    }

    fun required(c: Context): Boolean {
        val setup = c.getSharedPreferences("first_run", Context.MODE_PRIVATE)
        val marker = setup.getInt("state", 0)
        if (OnboardingPolicy.needsRecovery(marker, setup.getBoolean("wallpaper_verified", false),
                setup.getBoolean("repair_required", false))) {
            setup.edit().putInt("state", 1).putInt("step", 2).putBoolean("repair_required", true).apply()
            return true
        }
        return marker == 1
    }
}
