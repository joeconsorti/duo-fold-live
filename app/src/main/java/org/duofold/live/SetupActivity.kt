package org.duofold.live

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Parcel
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.duofold.live.wallpaperlayer.WallpaperActivity
import rikka.shizuku.Shizuku
import java.io.File

class SetupActivity : ComponentActivity() {
    private val prefs by lazy { getSharedPreferences("first_run", MODE_PRIVATE) }
    private val repairing by lazy { intent.getBooleanExtra("repair", false) || prefs.getBoolean("repair_required", false) }
    private val appLabel by lazy { applicationInfo.loadLabel(packageManager).toString() }
    private val args by lazy {
        PrivilegedAccess.UserServiceArgs(ComponentName(this, WallpaperSetupService::class.java))
            .daemon(false).processNameSuffix("wallpaper_setup").version(BuildConfig.VERSION_CODE)
    }

    private var access by mutableStateOf(SetupAccess())
    private var repairVerified = false
    private var shizukuAction by mutableStateOf(ShizukuAction.Install)
    private var managerInstalled by mutableStateOf(false)
    private var notificationsAllowed by mutableStateOf(false)
    private var profile by mutableStateOf("")
    private var applying by mutableStateOf(false)
    private var notice by mutableStateOf("")
    private var help by mutableStateOf(false)
    private var pendingConnection: ServiceConnection? = null
    private var bindTimeout: Job? = null

    private val consent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }
    private val binderReceived = Shizuku.OnBinderReceivedListener { refreshIfActive() }
    private val binderDied = Shizuku.OnBinderDeadListener { refreshIfActive() }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { request, result ->
        if (request == AUTH_REQUEST) runOnUiThread {
            if (isDestroyed || isFinishing) return@runOnUiThread
            refresh()
            if (result != PERMISSION_GRANTED && shizukuAction != ShizukuAction.Manage)
                notice = "Authorization was declined. Try again or open Connection help."
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableDuoEdgeToEdge()
        repairVerified = savedInstanceState?.getBoolean("repair_verified") == true
        profile = prefs.getString("wallpaper_profile", "").orEmpty()
        refresh()
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDied)
        Shizuku.addRequestPermissionResultListener(permissionResult)
        setContent {
            DuoTheme {
                val backend by PrivilegedAccess.state().collectAsStateWithLifecycle()
                val serviceConnected by StandaloneService.connected.collectAsStateWithLifecycle()
                LaunchedEffect(backend, serviceConnected) { refresh() }
                val route = access.route
                val root = backend.root
                val action = when (route) {
                    SetupRoute.Connect -> when {
                        backend.busy -> "Waiting for root access…"
                        root -> "Request root access"
                        else -> shizukuAction.label
                    }
                    SetupRoute.Wallpaper -> if (applying) "Applying wallpapers…" else "Apply to both Home screens"
                    SetupRoute.Consent -> "Review access"
                    SetupRoute.Overlay -> "Open overlay settings"
                    SetupRoute.Accessibility -> "Open accessibility settings"
                    SetupRoute.Ready -> "Enable fold animation"
                }
                val description = when (route) {
                    SetupRoute.Connect -> when {
                        root || backend.busy -> "Allow Duo in your root manager so it can follow your hinge."
                        shizukuAction == ShizukuAction.Manage -> "In Shizuku, open Authorized applications and allow ${appLabel}."
                        else -> shizukuAction.instruction
                    }
                    SetupRoute.Wallpaper -> if (DeviceCompatibility.isEligible(Build.MODEL, Build.VERSION.SDK_INT))
                        "Samsung’s interactive wallpaper replaces your current cover and inner Home wallpapers. You can add your photo in Customize."
                        else "These Samsung wallpapers require Android 17. This device runs Android ${Build.VERSION.RELEASE}."
                    SetupRoute.Consent -> "Review how Duo uses accessibility and screen content to animate the switch between displays."
                    SetupRoute.Overlay -> "Choose ${appLabel} in Android settings and turn on Allow display over other apps."
                    SetupRoute.Accessibility -> "Under Installed apps, choose ${appLabel} and turn on its accessibility service."
                    SetupRoute.Ready -> "Both Home wallpapers are in place. Turn on the animation, then fold or unfold to try it."
                }
                val title = when (route) {
                    SetupRoute.Connect -> if (repairing) "Reconnect your Fold" else "Connect your Fold"
                    SetupRoute.Wallpaper -> if (repairing) "Restore your wallpapers" else "Set your Home wallpapers"
                    SetupRoute.Consent -> "Choose what Duo can access"
                    SetupRoute.Overlay -> "Let Duo draw the transition"
                    SetupRoute.Accessibility -> "Connect accessibility"
                    SetupRoute.Ready -> "Your Fold is ready"
                }
                val secondaryLabel = when (route) {
                    SetupRoute.Connect -> "Connection help"
                    SetupRoute.Accessibility -> "Android blocked this setting?"
                    SetupRoute.Ready -> if (BuildConfig.IS_PLAY || notificationsAllowed) null else "Allow support reminders"
                    else -> null
                }
                key(route) {
                    SetupScreen(
                        route = route, repair = repairing, title = title, description = description,
                        notice = notice, action = action, secondary = secondaryLabel,
                        enabled = !applying && !(route == SetupRoute.Connect && backend.busy) &&
                            (route != SetupRoute.Wallpaper || (DeviceCompatibility.isEligible(Build.MODEL, Build.VERSION.SDK_INT) &&
                                (DeviceCompatibility.isRecognized(Build.MODEL) || profile.isNotEmpty()))),
                        onAction = { primary(route) },
                        onSecondary = {
                            if (route == SetupRoute.Ready) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else help = true
                        }
                    ) {
                        if (route == SetupRoute.Ready || route == SetupRoute.Accessibility) DuoServiceWarning()
                        if (route == SetupRoute.Wallpaper && !DeviceCompatibility.isRecognized(Build.MODEL) &&
                            DeviceCompatibility.isEligible(Build.MODEL, Build.VERSION.SDK_INT)) {
                            Text("Choose your model. Compatibility with ${Build.MODEL} is unverified.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onBackground)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                for ((id, label) in listOf("fold7" to "Fold 7", "fold8" to "Fold 8 / Ultra")) {
                                    FilterChip(selected = profile == id, enabled = !applying, onClick = {
                                        profile = id
                                        prefs.edit().putString("wallpaper_profile", id).apply()
                                    }, label = { Text(label) })
                                }
                            }
                        }
                    }
                }
                if (help) HelpDialog(route, root, backend.busy)
            }
        }
    }

    private fun primary(route: SetupRoute) {
        refresh()
        if (route != access.route) return
        notice = ""
        when (route) {
            SetupRoute.Connect -> when {
                PrivilegedAccess.rootSelected() -> requestRoot()
                shizukuAction == ShizukuAction.Authorize -> {
                    runCatching { Shizuku.requestPermission(AUTH_REQUEST) }
                        .onFailure { notice = "Authorization could not open. Restart Shizuku and try again." }
                }
                shizukuAction == ShizukuAction.Install || shizukuAction == ShizukuAction.Update -> link(SHIZUKU_DOWNLOAD)
                else -> openShizuku()
            }
            SetupRoute.Wallpaper -> applyWallpaper()
            SetupRoute.Consent -> reviewAccess()
            SetupRoute.Overlay -> open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            SetupRoute.Accessibility -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            SetupRoute.Ready -> finishSetup()
        }
    }

    private fun reviewAccess() = consent.launch(
        Intent(this, PrivacyActivity::class.java).putExtra(PrivacyActivity.EXTRA_SETUP_CONSENT, true)
    )

    @Composable
    private fun HelpDialog(route: SetupRoute, root: Boolean, busy: Boolean) {
        if (route == SetupRoute.Accessibility) {
            AlertDialog(
                onDismissRequest = { help = false }, title = { Text("Allow restricted settings") },
                text = { Text("In App info, open the three-dot menu and choose Allow restricted settings. Then return to Accessibility and enable ${appLabel}.") },
                confirmButton = { TextButton(onClick = {
                    help = false
                    open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
                }) { Text("Open app info") } },
                dismissButton = { TextButton(onClick = { help = false }) { Text("Back") } }
            )
            return
        }
        if (route != SetupRoute.Connect) return
        AlertDialog(
            onDismissRequest = { help = false },
            title = { Text("Connection help") },
            text = {
                Column(modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text("Start Shizuku in the same profile as Duo. After restarting your phone, start Shizuku again.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HelpAction("Shizuku setup guide") { link("https://shizuku.rikka.app/guide/setup/") }
                    HelpAction("Open Developer options") { open(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
                    if (managerInstalled) HelpAction("Open Shizuku") { openShizuku() }
                    else HelpAction("Get Shizuku+") { link(SHIZUKU_DOWNLOAD) }
                    HelpAction("Copy connection report") { ShizukuAccess.copy(this@SetupActivity) }
                    if (!busy) HelpAction(if (root) "Use Shizuku instead" else "Use existing root access") {
                        help = false
                        if (root) { PrivilegedAccess.useShizuku(); refresh() } else requestRoot()
                    }
                }
            },
            confirmButton = { TextButton(onClick = { help = false }) { Text("Done") } }
        )
    }

    @Composable
    private fun HelpAction(label: String, action: () -> Unit) {
        TextButton(onClick = action) { Text(label) }
    }

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(SHIZUKU_MANAGER)
        if (launch != null) open(launch) else link(SHIZUKU_DOWNLOAD)
    }

    private fun requestRoot() {
        PrivilegedAccess.requestRoot { message ->
            if (!isDestroyed && !isFinishing) {
                refresh()
                if (!access.authorized) notice = message
            }
        }
    }

    private fun link(url: String) = open(Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun open(intent: Intent) {
        help = false
        runCatching { startActivity(intent) }.onFailure { notice = "This screen could not open. Check your installed apps and try again." }
    }

    override fun onResume() {
        super.onResume()
        managerInstalled = packageManager.getLaunchIntentForPackage(SHIZUKU_MANAGER) != null
        refresh()
    }

    private fun refreshIfActive() = runOnUiThread {
        if (!isFinishing && !isDestroyed) refresh()
    }

    private fun refresh() {
        val oldRoute = access.route
        val connected = runCatching { PrivilegedAccess.pingBinder() }.getOrDefault(false)
        val granted = connected && runCatching { PrivilegedAccess.checkSelfPermission() == PERMISSION_GRANTED }.getOrDefault(false)
        val authorized = granted && runCatching { PrivilegedAccess.getUid() in PRIVILEGED_UIDS }.getOrDefault(false)
        if (!authorized && !PrivilegedAccess.rootSelected()) {
            shizukuAction = when {
                !connected -> if (managerInstalled) ShizukuAction.Start else ShizukuAction.Install
                runCatching { Shizuku.isPreV11() }.getOrDefault(false) -> ShizukuAction.Update
                granted -> ShizukuAction.Start
                runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false) -> ShizukuAction.Manage
                else -> ShizukuAction.Authorize
            }
        }
        access = SetupAccess(
            authorized, prefs.getBoolean("wallpaper_verified", false) && (!repairing || repairVerified),
            RuntimeConsent.ready(this), Settings.canDrawOverlays(this), StandaloneService.instance != null
        )
        notificationsAllowed = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PERMISSION_GRANTED
        if (access.route != oldRoute) { help = false; notice = "" }
    }

    private fun finishSetup() {
        val settings = getSharedPreferences("standalone", MODE_PRIVATE)
        val wasEnabled = settings.getBoolean("enabled", false)
        settings.edit().putBoolean("enabled", true).apply()
        try {
            FoldBackgroundService.refresh(this)
            StandaloneService.instance?.restart()
        } catch (e: RuntimeException) {
            settings.edit().putBoolean("enabled", wasEnabled).apply()
            notice = "The service could not start. Check the Android permissions and try again."
            return
        }
        val stagedPhoto = !repairing && prefs.getInt("state", 0) != 2 &&
            prefs.getBoolean("custom", false) && File(filesDir, "photo.jpg").isFile
        prefs.edit().putInt("state", 2).putInt("step", 3).remove("custom").apply()
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        // Honor a photo selected by a user partway through older setup versions.
        if (stagedPhoto)
            startActivity(Intent(this, WallpaperActivity::class.java).putExtra("auto_enable", true))
        finish()
    }

    private fun applyWallpaper() {
        if (applying) return
        val selected = profile
        val force = repairing || prefs.getBoolean("repair_required", false)
        applying = true
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val request = this
                if (request !== pendingConnection) return
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching { verifyWallpapers(binder, selected, force) }
                    }
                    if (request !== pendingConnection || isDestroyed || isFinishing) return@launch
                    releaseHelper()
                    result.onSuccess {
                        repairVerified = true
                        prefs.edit().putBoolean("wallpaper_verified", true).remove("repair_required").apply()
                        refresh()
                        // Continue directly to the disclosures once after an explicit apply.
                        // Back, denial, and process restoration leave an actionable Review button.
                        if (access.route == SetupRoute.Consent && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            reviewAccess()
                    }.onFailure { notice = it.message ?: "The wallpapers could not be verified. Try applying them again." }
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (this === pendingConnection) {
                    releaseHelper()
                    if (!isDestroyed && !isFinishing) notice = "The connection closed. Reconnect Shizuku or root and try again."
                }
            }
        }
        pendingConnection = connection
        bindTimeout = lifecycleScope.launch {
            delay(20_000)
            if (pendingConnection === connection) {
                releaseHelper()
                notice = "The wallpaper service did not respond. Check Shizuku or root and try again."
            }
        }
        prefs.edit().putBoolean("wallpaper_verified", false).putBoolean("repair_required", true).apply()
        try {
            PrivilegedAccess.bindUserService(args, connection)
        } catch (e: RuntimeException) {
            releaseHelper()
            notice = "Could not connect to the wallpaper service. Check Shizuku or root and try again."
        }
    }

    private fun verifyWallpapers(binder: IBinder, profile: String, repair: Boolean) {
        val input = Parcel.obtain()
        val output = Parcel.obtain()
        try {
            input.writeInterfaceToken(WallpaperSetupService.TOKEN)
            input.writeInt(if (repair) 1 else 0)
            input.writeString(profile)
            check(binder.transact(1, input, output, 0)) { "The wallpaper service did not respond. Try again." }
            output.readException()
            val success = output.readInt() == 1
            val result = output.readString()
            check(success) { result ?: "Both Home wallpapers could not be verified. Try again." }
        } finally {
            output.recycle()
            input.recycle()
        }
    }

    private fun releaseHelper() {
        val connection = pendingConnection ?: return
        pendingConnection = null
        bindTimeout?.cancel()
        bindTimeout = null
        applying = false
        runCatching { PrivilegedAccess.unbindUserService(args, connection, true) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean("repair_verified", repairVerified)
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDied)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
        releaseHelper()
        super.onDestroy()
    }

    private enum class ShizukuAction(val label: String, val instruction: String) {
        Install("Get Shizuku+", "Duo uses Shizuku to follow your hinge. Install Shizuku+, start it, then return here."),
        Start("Open Shizuku", "Start Shizuku using wireless or USB debugging, then return here."),
        Update("Update Shizuku+", "Your installed version needs an update. Install the latest Shizuku+, then return here."),
        Manage("Open Shizuku", ""),
        Authorize("Authorize in Shizuku", "Allow Duo to use Shizuku to read your hinge angle and set up both Home wallpapers.")
    }

    private companion object {
        const val AUTH_REQUEST = 74
        const val SHIZUKU_MANAGER = "moe.shizuku.privileged.api"
        const val SHIZUKU_DOWNLOAD = "https://github.com/thejaustin/ShizukuPlus/releases"
        val PRIVILEGED_UIDS = setOf(0, 2000)
    }
}
