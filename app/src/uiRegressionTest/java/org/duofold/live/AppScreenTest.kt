package org.duofold.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File

/** Render real activity content on Android framework graphics for visual review. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class AppScreenTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test @Config(qualifiers = "w360dp-h800dp-port-mdpi")
    fun cover() = captureScreens("cover")

    @Test @Config(qualifiers = "w760dp-h720dp-land-mdpi")
    fun inner() = captureScreens("inner")

    private val output = File(System.getProperty("duofold.ui.screens") ?: "build/reports/ui-screens").apply { mkdirs() }

    private fun captureScreens(size: String) {
        ActivityScenario.launch(SetupActivity::class.java).use { activity ->
            compose.onNodeWithText("Connect your Fold").assertIsDisplayed()
            snapshot(activity, "$size-setup")
        }
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("first_run", Context.MODE_PRIVATE).edit()
            .putInt("state", 2).putBoolean("wallpaper_verified", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            compose.onNodeWithText("Duo Fold Live").assertIsDisplayed()
            snapshot(activity, "$size-home")
            for ((label, file) in listOf("Customize" to "customize", "Advanced" to "settings")) {
                val name = if (label == "Advanced") hasText(label) or hasText("Settings") else hasText(label)
                compose.onNode(name and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).performClick()
                compose.mainClock.advanceTimeBy(600)
                snapshot(activity, "$size-$file")
            }
        }
    }

    private fun <T : ComponentActivity> snapshot(scenario: ActivityScenario<T>, name: String) {
        compose.waitForIdle()
        scenario.onActivity { activity ->
            val v = activity.window.decorView
            val bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bitmap))
            File(output, "$name-window.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
}
