package org.duofold.live

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class PrivacyActivity : ComponentActivity() {
    companion object {
        const val EXTRA_SETUP_CONSENT = "setup_consent"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableDuoEdgeToEdge()
        val setup = intent.getBooleanExtra(EXTRA_SETUP_CONSENT, false)
        if (setup && RuntimeConsent.ready(this)) {
            setResult(RESULT_OK)
            finish()
            return
        }
        if (!setup) {
            FoldAwakeDefault.reconnect()
            FoldAwakeDefault.tick(this)
        }

        setContent {
            DuoTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground) {
                    var reviewing by rememberSaveable { mutableStateOf(setup) }
                    var access by remember { mutableStateOf(RuntimeConsent.accepted(this, "accessibility")) }
                    var screen by remember { mutableStateOf(RuntimeConsent.accepted(this, "screen")) }
                    if (reviewing) {
                        val leave = {
                            if (setup) { setResult(RESULT_CANCELED); finish() }
                            else reviewing = false
                        }
                        BackHandler(onBack = leave)
                        key(access) {
                            ConsentStep(accessibility = !access, onDecline = leave) {
                                val selected = if (!access) "accessibility" else "screen"
                                RuntimeConsent.accept(this, selected)
                                access = RuntimeConsent.accepted(this, "accessibility")
                                screen = RuntimeConsent.accepted(this, "screen")
                                if (access && screen) {
                                    if (setup) { setResult(RESULT_OK); finish() }
                                    else reviewing = false
                                }
                            }
                        }
                    } else {
                        var awake by remember { mutableStateOf(FoldAwakeDefault.enabled(this)) }
                        val awakeStatus by FoldAwakeDefault.statusUpdates.collectAsStateWithLifecycle()
                        var policy by rememberSaveable { mutableStateOf(false) }
                        Column(
                            Modifier.safeDrawingPadding().fillMaxSize().wrapContentWidth(Alignment.CenterHorizontally)
                                .widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text("Privacy & controls", style = MaterialTheme.typography.headlineMedium)
                            Text(if (access && screen) "Accessibility and screen processing are allowed."
                                else "Choose how Duo can use your screen during folds.")
                            if (!access || !screen) Button(onClick = { reviewing = true }) { Text("Review access") }
                            if (access) OutlinedButton(onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
                                Text("Open accessibility settings")
                            }
                            HorizontalDivider()
                            Text("Keep cover awake on close", style = MaterialTheme.typography.titleLarge)
                            Text("Keeps the cover awake during closing. If it still sleeps, turn off “Lock when folded” in Samsung Settings. This can use more battery. Turning it off restores the previous fold setting when possible.")
                            Switch(checked = awake, enabled = access && screen, onCheckedChange = {
                                awake = it
                                FoldAwakeDefault.setEnabled(this@PrivacyActivity, it)
                                if (it) org.duofold.live.wallpaperlayer.WallpaperRestore.resume(this@PrivacyActivity)
                            })
                            Text(awakeStatus, style = MaterialTheme.typography.bodySmall)
                            HorizontalDivider()
                            Text("Background work", style = MaterialTheme.typography.titleLarge)
                            Text("Stopping keeps your photos and preferences. You can revoke Android permissions in Settings.")
                            OutlinedButton(onClick = { RuntimeControls.stopAll(this@PrivacyActivity); awake = false }) {
                                Text("Stop all Duo background work")
                            }
                            if (access || screen) TextButton(onClick = {
                                RuntimeConsent.withdraw(this@PrivacyActivity)
                                awake = false
                                access = false
                                screen = false
                            }) { Text("Withdraw consent and stop") }
                            TextButton(onClick = { policy = !policy }) { Text(if (policy) "Hide privacy policy" else "Read privacy policy") }
                            if (policy) Text(remember { assets.open("privacy.txt").bufferedReader().use { it.readText() } },
                                style = MaterialTheme.typography.bodyMedium)
                            Button(onClick = { finish() }) { Text("Done") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConsentStep(accessibility: Boolean, onDecline: () -> Unit, onAccept: () -> Unit) {
    var details by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().safeDrawingPadding().wrapContentWidth(Alignment.CenterHorizontally)
        .widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 24.dp)) {
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DuoFoldMark(Modifier.size(28.dp))
                Text("Duo Fold Live", style = MaterialTheme.typography.titleMedium)
            }
            Text(if (accessibility) "Access   1 of 2" else "Access   2 of 2",
                style = MaterialTheme.typography.labelLarge, color = colors.secondary)
            Text(if (accessibility) "Show the fold animation" else "Use the current screen",
                modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
            Text(if (accessibility)
                "Duo uses Android accessibility to draw over other apps on both displays. With a custom photo, it takes a screenshot of your unlocked Home screen to keep the icons visible."
                else "While unlocked, Duo uses Shizuku or root to capture app content for fold transitions. Frames may include personal information. They stay in memory on your phone. Protected screens are skipped.",
                style = MaterialTheme.typography.bodyLarge)
            Text(if (accessibility) "Duo does not read text from controls or tap for you."
                else "This capture method runs without Android’s screen-sharing prompt. Images are saved only if you turn on image diagnostics.",
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            TextButton(onClick = { details = !details }) { Text(if (details) "Hide details" else "How it works") }
            if (details) Text(if (accessibility)
                "Duo is not an accessibility aid. The optional wallpaper helper uses window events, package names, focus and position to place your photo. This information stays on your device. You’ll enable the service separately in Android Settings."
                else "The helper also reads Samsung wallpaper and hinge diagnostics and manages display handoffs. Duo does not upload frames. You can stop background work and withdraw consent at any time under Privacy & controls.",
                style = MaterialTheme.typography.bodyMedium)
        }
        Button(onClick = onAccept, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = colors.secondary, contentColor = colors.onSecondary)) {
            Text(if (accessibility) "Allow accessibility use" else "Allow screen processing")
        }
        TextButton(onClick = onDecline, modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp)) {
            Text("Decline")
        }
    }
}
