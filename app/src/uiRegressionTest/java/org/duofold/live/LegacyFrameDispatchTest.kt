package org.duofold.live

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.os.Bundle
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LegacyFrameDispatchTest {
    @org.junit.Before fun resetProcessSettings() {
        // Robolectric recreates the Application between cases. Bind to this case's preferences.
        RuntimeSettings::class.java.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
    }

    private class CountingContext(base: Context) : ContextWrapper(base) {
        var preferenceReads = 0
        var displayLookups = 0
        override fun getSharedPreferences(name: String, mode: Int) =
            super.getSharedPreferences(name, mode).also { preferenceReads++ }
        override fun getSystemService(name: String): Any? {
            if (name == Context.DISPLAY_SERVICE) displayLookups++
            return super.getSystemService(name)
        }
    }

    @Test fun disabledWakeGuardRemembersPoseAndStillReleasesAnActiveHoldAfterOptOut() {
        val context = CountingContext(RuntimeEnvironment.getApplication())
        val guard = FoldAwakeGuard(context)
        fun field(name: String) = FoldAwakeGuard::class.java.getDeclaredField(name).apply { isAccessible = true }
        fun live(name: String) = LiveAngles::class.java.getDeclaredField(name).apply { isAccessible = true }
        live("angle").setFloat(null, 90f)
        live("last").setLong(null, android.os.SystemClock.elapsedRealtime().coerceAtLeast(1))
        val listener = field("listener").get(guard) as LiveAngles.Listener
        val reads = context.preferenceReads
        repeat(120) { listener.angle(90f, 0) }
        assertEquals(90f, field("peak").getFloat(guard), 0f)
        assertEquals(90f, field("previous").getFloat(guard), 0f)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(reads, context.preferenceReads)
        assertEquals(0L, field("episode").getLong(guard))

        // Losing opt-in during a hold must still reach the normal release path.
        field("until").setLong(guard, android.os.SystemClock.uptimeMillis() + 1000)
        listener.angle(85f, 0)
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(0L, field("until").getLong(guard))
        assertEquals(1L, field("episode").getLong(guard))
        guard.close()
    }

    @Test fun v2SkipsLegacyFrameWorkAndTearsDownOnceWhenLeavingDualOrPeer() {
        val app = RuntimeEnvironment.getApplication()
        val prefs = app.getSharedPreferences("standalone", 0)
        fun route(mode: String, dual: Boolean) {
            prefs.edit().putString("folding_mode", mode).putBoolean("dual", dual)
                .putBoolean("enabled", true).putBoolean("screenshot_native_test", true).commit()
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
            assertEquals(dual, RuntimeSettings.get(app).getBoolean("dual", false))
            assertEquals(mode, RuntimeSettings.get(app).getString("folding_mode", ""))
        }
        val context = CountingContext(app)
        route("live_v2", false)
        val reader = LiveAngles(context)
        val reply = Bundle()
        val generation = HandoffFrames::class.java.getDeclaredField("generation").apply { isAccessible = true }
        fun epoch() = generation.getInt(HandoffFrames)
        val initial = epoch()
        repeat(120) { reader.updateLegacyFrames(reply) }
        assertEquals(0, context.preferenceReads)
        assertEquals(0, context.displayLookups)
        assertEquals(initial, epoch())

        route("screenshot_v2", true)
        reader.updateLegacyFrames(reply)
        assertTrue(context.preferenceReads > 0)
        assertEquals(1, context.displayLookups)
        assertTrue(IncomingAnimationFrame.status.startsWith("Screenshot test"))
        val lastDual = epoch()
        route("live_v2", false)
        repeat(120) { reader.updateLegacyFrames(reply) }
        assertEquals(lastDual + 1, epoch())
        assertEquals("Incoming animation idle", IncomingAnimationFrame.status)
        assertEquals(1, context.displayLookups)

        route("live_v3", false)
        val reads = context.preferenceReads
        reader.updateLegacyFrames(reply)
        assertTrue(context.preferenceReads > reads)
        assertEquals(1, context.displayLookups)
        val lastPeer = epoch()
        route("live_v2", false)
        repeat(120) { reader.updateLegacyFrames(reply) }
        assertEquals(lastPeer + 1, epoch())
    }
}
