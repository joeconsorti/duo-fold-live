package org.duofold.live

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.annotation.LooperMode
import rikka.shizuku.Shizuku

/** Stand in only for the explicitly granted Shizuku transport. UI, preferences and results are real. */
@Implements(value = Shizuku::class, isInAndroidSdk = false)
class SetupShizukuShadow {
    companion object {
        @JvmField var authorized = false
        @JvmStatic @Implementation fun pingBinder() = authorized
        @JvmStatic @Implementation fun checkSelfPermission() =
            if (authorized) PackageManager.PERMISSION_GRANTED else PackageManager.PERMISSION_DENIED
        @JvmStatic @Implementation fun getUid() = 2000
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-port-mdpi", shadows = [SetupShizukuShadow::class])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class SetupRoutingRuntimeTest {
    @get:Rule val compose = createEmptyComposeRule()
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val firstRun get() = context.getSharedPreferences("first_run", 0)
    private val consents get() = context.getSharedPreferences("duo_consent", 0)
    private fun button(label: String) = compose.onNodeWithText(label).assertIsDisplayed()

    @Before fun disconnectShizuku() { SetupShizukuShadow.authorized = false }

    private fun launchPrivacy(setup: Boolean = true): ActivityScenario<PrivacyActivity> =
        ActivityScenario.launch(Intent(context, PrivacyActivity::class.java)
            .putExtra(PrivacyActivity.EXTRA_SETUP_CONSENT, setup))

    private fun assertScopes(access: Boolean, screen: Boolean) {
        assertEquals("accessibility scope", access, RuntimeConsent.accepted(context, "accessibility"))
        assertEquals("screen scope", screen, RuntimeConsent.accepted(context, "screen"))
    }

    @Test fun freshApplicationRoutesFromLauncherIntoConnection() {
        assertEquals(1, firstRun.getInt("state", 0))
        assertFalse(firstRun.getBoolean("repair_required", false))
        val launcher = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertTrue(launcher.isFinishing)
        val intent = shadowOf(launcher).nextStartedActivity
        assertEquals(SetupActivity::class.java.name, intent.component?.className)
        ActivityScenario.launch<SetupActivity>(intent).use {
            button("Connect your Fold")
            button("Connection help").performClick()
            button("Shizuku setup guide")
            button("Done").performClick()
            button("Get Shizuku+")
        }
        assertScopes(false, false)
    }

    @Test fun completedInstallationOpensMainWithoutSetup() {
        firstRun.edit().putInt("state", 2).putBoolean("wallpaper_verified", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertFalse(it.isFinishing)
                assertNull(shadowOf(it).nextStartedActivity)
            }
            button("Enable animation")
        }
    }

    @Test fun homeEnableActionsOpenGuidedSetupAndConsent() {
        firstRun.edit().putInt("state", 2).putBoolean("wallpaper_verified", true).commit()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            button("Enable animation").performClick()
            scenario.onActivity {
                val intent = shadowOf(it).nextStartedActivity
                assertEquals(SetupActivity::class.java.name, intent.component?.className)
                assertFalse(intent.getBooleanExtra("repair", false))
            }
            compose.onNodeWithText("Enable accessibility").performScrollTo().performClick()
            scenario.onActivity {
                val request = shadowOf(it).nextStartedActivityForResult
                assertEquals(PrivacyActivity::class.java.name, request.intent.component?.className)
                assertTrue(request.intent.getBooleanExtra(PrivacyActivity.EXTRA_SETUP_CONSENT, false))
                assertEquals(PrivacyActivity::class.java.name, shadowOf(it).nextStartedActivity.component?.className)
                assertTrue(it.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_CANCELED, null))
                assertNull(shadowOf(it).nextStartedActivity)
            }
            assertScopes(false, false)
            compose.onNodeWithText("Enable accessibility").performClick()
            scenario.onActivity {
                val request = shadowOf(it).nextStartedActivityForResult
                assertEquals(PrivacyActivity::class.java.name, shadowOf(it).nextStartedActivity.component?.className)
                consents.edit().putInt("accessibility", 1).putInt("screen", 1).commit()
                assertTrue(it.activityResultRegistry.dispatchResult(request.requestCode, Activity.RESULT_OK, null))
                assertEquals(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS, shadowOf(it).nextStartedActivity.action)
            }
        }
    }

    @Test fun unverifiedLegacyUpgradeRoutesIntoRepair() {
        firstRun.edit().putInt("state", 3).putBoolean("wallpaper_verified", false).commit()
        val launcher = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertTrue(launcher.isFinishing)
        val intent = shadowOf(launcher).nextStartedActivity
        assertEquals(SetupActivity::class.java.name, intent.component?.className)
        assertTrue(firstRun.getBoolean("repair_required", false))
        assertEquals(1, firstRun.getInt("state", 0))
        ActivityScenario.launch<SetupActivity>(intent).use {
            button("Reconnect your Fold")
        }
    }

    @Test fun interruptedExplicitRepairOnCompletedInstallReturnsToWallpaper() {
        SetupShizukuShadow.authorized = true
        firstRun.edit().putInt("state", 2).putBoolean("wallpaper_verified", false)
            .putBoolean("repair_required", true).commit()
        val launcher = Robolectric.buildActivity(MainActivity::class.java).create().get()
        assertTrue(launcher.isFinishing)
        val intent = shadowOf(launcher).nextStartedActivity
        assertEquals(SetupActivity::class.java.name, intent.component?.className)
        ActivityScenario.launch<SetupActivity>(intent).use {
            button("Apply to both Home screens")
            assertFalse(firstRun.getBoolean("wallpaper_verified", false))
            assertScopes(false, false)
        }
    }

    @Test fun decliningFirstScopeSavesNothing() {
        launchPrivacy().use { scenario ->
            lateinit var activity: PrivacyActivity
            scenario.onActivity { activity = it }
            button("Allow accessibility use")
            button("Decline").performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(activity.isFinishing)
            assertEquals(Activity.RESULT_CANCELED, shadowOf(activity).resultCode)
        }
        assertScopes(false, false)
    }

    @Test fun consentReturnKeepsSetupOnPrivacyUntilBothScopesAreGranted() {
        SetupShizukuShadow.authorized = true
        firstRun.edit().putBoolean("wallpaper_verified", true).commit()
        ActivityScenario.launch(SetupActivity::class.java).use { caller ->
            fun review(acceptSecondScope: Boolean) {
                button("Review access").performClick()
                lateinit var setup: SetupActivity
                caller.onActivity { setup = it }
                val request = shadowOf(setup).nextStartedActivityForResult
                assertEquals(PrivacyActivity::class.java.name, request.intent.component?.className)
                assertTrue(request.intent.getBooleanExtra(PrivacyActivity.EXTRA_SETUP_CONSENT, false))
                caller.moveToState(Lifecycle.State.CREATED)
                lateinit var privacy: PrivacyActivity
                ActivityScenario.launch<PrivacyActivity>(request.intent).use { child ->
                    child.onActivity { privacy = it }
                    if (!RuntimeConsent.accepted(context, "accessibility")) {
                        button("Allow accessibility use").performClick()
                        assertScopes(true, false)
                    }
                    button("Allow screen processing")
                    if (acceptSecondScope) button("Allow screen processing").performClick()
                    else button("Decline").performClick()
                    shadowOf(Looper.getMainLooper()).idle()
                    assertTrue(privacy.isFinishing)
                    val expected = if (acceptSecondScope) Activity.RESULT_OK else Activity.RESULT_CANCELED
                    assertEquals(expected, shadowOf(privacy).resultCode)
                    caller.onActivity {
                        assertTrue(it.activityResultRegistry.dispatchResult(request.requestCode, expected, null))
                    }
                }
                caller.moveToState(Lifecycle.State.RESUMED)
            }
            review(false)
            assertScopes(true, false)
            button("Review access")
            review(true)
            assertScopes(true, true)
            button("Open overlay settings")
            assertFalse(context.getSharedPreferences("standalone", 0).getBoolean("enabled", false))
        }
    }

    @Test fun screenOnlyConsentRequestsOnlyMissingAccessibilityScope() {
        consents.edit().putInt("screen", 1).commit()
        launchPrivacy().use { scenario ->
            lateinit var activity: PrivacyActivity
            scenario.onActivity { activity = it }
            button("Allow accessibility use").performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(activity.isFinishing)
            assertEquals(Activity.RESULT_OK, shadowOf(activity).resultCode)
        }
        assertScopes(true, true)
    }

    @Test fun bothGrantsReturnImmediatelyForSetupAndOpenManagementFromSettings() {
        consents.edit().putInt("accessibility", 1).putInt("screen", 1).commit()
        val intent = Intent(context, PrivacyActivity::class.java).putExtra(PrivacyActivity.EXTRA_SETUP_CONSENT, true)
        val ready = Robolectric.buildActivity(PrivacyActivity::class.java, intent).create().get()
        assertTrue(ready.isFinishing)
        assertEquals(Activity.RESULT_OK, shadowOf(ready).resultCode)
        launchPrivacy(setup = false).use {
            button("Privacy & controls")
        }
    }
}
