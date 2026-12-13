package org.duofold.live

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import android.content.Context
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class TabRuntimeTest {
    private val compose = createAndroidComposeRule<MainActivity>()
    private val completedSetup = object : ExternalResource() {
        override fun before() {
            val context = ApplicationProvider.getApplicationContext<Context>()
            context.getSharedPreferences("first_run", 0).edit()
                .putInt("state", 2).putBoolean("wallpaper_verified", true).commit()
        }
    }
    @get:Rule val rules: RuleChain = RuleChain.outerRule(completedSetup).around(compose)

    @Test @Config(qualifiers = "w360dp-h800dp-port-mdpi")
    fun warningAppearsOnlyWhileBothDuoServicesAreEnabled() {
        val context = compose.activity
        val resolver = context.contentResolver
        val key = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val previous = android.provider.Settings.Secure.getString(resolver, key)
        val pkg = "org.duofold.live"
        val peer = if (context.packageName == pkg) "$pkg.cloud2.physical.test" else pkg
        val self = "${context.packageName}/$pkg.StandaloneService"
        val other = "$peer/$pkg.StandaloneService"
        fun change(value: String?) {
            compose.runOnIdle {
                android.provider.Settings.Secure.putString(resolver, key, value)
                resolver.notifyChange(android.provider.Settings.Secure.getUriFor(key),null)
            }
            compose.waitForIdle()
        }
        val title = "Two Duo services are enabled"
        try {
            change(self)
            compose.onNodeWithText(title).assertDoesNotExist()
            change("$other:$self")
            compose.onNodeWithText(title).assertIsDisplayed()
            compose.onNodeWithText("Open accessibility settings").assertHasClickAction()
            change(other)
            compose.onNodeWithText(title).assertDoesNotExist()
            compose.onNodeWithText("Enable animation").assertIsDisplayed()
        } finally { change(previous) }
    }

    @Test @Config(qualifiers = "w360dp-h800dp-port-mdpi")
    fun cover() = exerciseTabs()

    @Test @Config(qualifiers = "w760dp-h720dp-land-mdpi")
    fun inner() = exerciseTabs()

    @Test @Config(qualifiers = "w360dp-h800dp-port-mdpi")
    fun gestureInsetKeepsControlsAboveTheBarAndPaintsTheBottomEdge() {
        val home = tab("Home")
        home.assertIsDisplayed()
        val initialBottom = home.fetchSemanticsNode().boundsInRoot.bottom
        val insetPx = 32
        compose.activityRule.scenario.onActivity { activity ->
            val root = activity.findViewById<android.view.ViewGroup>(android.R.id.content)
            val insets = android.view.WindowInsets.Builder()
                .setInsets(android.view.WindowInsets.Type.navigationBars(),
                    android.graphics.Insets.of(0, 0, 0, insetPx))
                .setVisible(android.view.WindowInsets.Type.navigationBars(), true)
                .build()
            root.dispatchApplyWindowInsets(insets)
        }
        compose.mainClock.advanceTimeBy(100)
        val after = home.fetchSemanticsNode().boundsInRoot.bottom
        assertEquals("The entire tap target must clear the gesture area", initialBottom - insetPx, after, 1f)
        val navTop = home.fetchSemanticsNode().boundsInRoot.top
        compose.activityRule.scenario.onActivity { activity ->
            val window = activity.window.decorView
            val image = android.graphics.Bitmap.createBitmap(window.width, window.height, android.graphics.Bitmap.Config.ARGB_8888)
            window.draw(android.graphics.Canvas(image))
            // Sample the left gutter, clear of the labels and the gesture handle.
            val barPixel = image.getPixel(4, navTop.toInt() + 8)
            val lastPixel = image.getPixel(4, image.height - 1)
            image.recycle()
            assertEquals("The bar has the theme surface color", android.graphics.Color.rgb(0x15, 0x1a, 0x24), barPixel)
            assertEquals("The gesture area must have the navigation surface color", barPixel, lastPixel)
        }
    }

    private fun tab(name: String): SemanticsNodeInteraction {
        val label = if (name == "Advanced") hasText("Advanced") or hasText("Settings") else hasText(name)
        return compose.onNode(label and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
    }
    private fun scroll() = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
    private fun offset() = compose.runOnIdle { range.value() }
    private lateinit var range: androidx.compose.ui.semantics.ScrollAxisRange

    private fun open(name: String, marker: String, restored: Float? = null, select: Boolean = true): Float {
        if (select) tab(name).assertIsDisplayed().performTouchInput { click() }
        tab(name).assertIsSelected()
        compose.onNodeWithText(marker).assertExists()
        val node = scroll().fetchSemanticsNode()
        val viewport = node.boundsInRoot
        assertTrue("Unusable viewport on ${name}: ${viewport}", viewport.height > 180 && viewport.width > 200)
        range = node.config[SemanticsProperties.VerticalScrollAxisRange]
        val before = offset()
        val max = compose.runOnIdle { range.maxValue() }
        if (restored != null) assertTrue("${name} offset lost: ${restored} -> ${before}", abs(before - restored) < 3)
        assertTrue("${name} unexpectedly has no scroll range (${max})", max > 0)
        val moveUp = before < max / 2
        scroll().performTouchInput {
            val start = if (moveUp) .74f else .28f
            val end = if (moveUp) .28f else .74f
            swipe(androidx.compose.ui.geometry.Offset(width * .85f, height * start),
                androidx.compose.ui.geometry.Offset(width * .85f, height * end), 500L)
        }
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()
        val after = offset()
        assertTrue("Swipe failed on ${name}: ${before} -> ${after} (limit ${max})",
            if (moveUp) after > before else after < before)
        println("TAB_RUNTIME name=${name} marker=${marker} viewport=${viewport} offset=${before}->${after} max=${max}")
        return after
    }

    private fun fastSwitch() {
        data class Destination(val tab: String, val marker: String)
        val pages = listOf(Destination("Customize", "Home wallpaper"),
            Destination("Advanced", "Open diagnostics"), Destination("Home", "Enable animation"))
        repeat(4) { cycle ->
            for (next in pages) {
                val tapLocation = tab(next.tab).fetchSemanticsNode().boundsInRoot.center
                val viewport = scroll().fetchSemanticsNode().boundsInRoot
                compose.mainClock.autoAdvance = false
                try {
                    compose.onRoot().performTouchInput {
                        // Fling and hit a tab on the next input event, before letting the UI settle.
                        val x = viewport.left + viewport.width * .88f
                        val top = viewport.top + viewport.height * .26f
                        val bottom = viewport.top + viewport.height * .77f
                        val up = cycle % 2 == 0
                        swipe(androidx.compose.ui.geometry.Offset(x, if (up) bottom else top),
                            androidx.compose.ui.geometry.Offset(x, if (up) top else bottom), 64L)
                        advanceEventTime(8)
                        click(tapLocation)
                    }
                    compose.mainClock.advanceTimeByFrame()
                    compose.mainClock.advanceTimeByFrame()
                } finally {
                    compose.mainClock.autoAdvance = true
                }
                tab(next.tab).assertIsSelected()
                compose.onNodeWithText(next.marker).assertExists()
                open(next.tab, next.marker, select = false)
            }
        }
    }

    private fun exerciseTabs() {
        val home = open("Home", "Enable animation")
        val customize = open("Customize", "Home wallpaper")
        val advanced = open("Advanced", "Open diagnostics")
        open("Home", "Enable animation", home)
        open("Customize", "Home wallpaper", customize)
        open("Advanced", "Open diagnostics", advanced)
        compose.onNodeWithText("Legacy animation styles").performScrollTo().performTouchInput { click() }
        compose.onNodeWithText("Animation style").assertExists()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Open diagnostics").assertExists()
        tab("Home").performTouchInput { click() }
        tab("Home").assertIsSelected()
        compose.onNodeWithText("Enable animation").assertExists()
        fastSwitch()
    }
}
