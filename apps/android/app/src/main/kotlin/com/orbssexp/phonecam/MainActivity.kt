package com.orbssexp.phonecam

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.orbssexp.phonecam.protocol.Auth
import com.orbssexp.phonecam.ui.CameraDeniedScreen
import com.orbssexp.phonecam.ui.LogSheet
import com.orbssexp.phonecam.ui.PairScreen
import com.orbssexp.phonecam.ui.PhoneCamTheme
import com.orbssexp.phonecam.ui.RationaleScreen
import com.orbssexp.phonecam.ui.StatusScreen
import com.orbssexp.phonecam.ui.UpdateBanner
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)
    private lateinit var updates: UpdateChecker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        updates = UpdateChecker(this)
        val store = try {
            PairingStore(this)
        } catch (e: Exception) {
            LogBuffer.get(this).log("pairing store unavailable: ${e.javaClass.simpleName}")
            null
        }
        AppState.update { it.copy(paired = store?.load()?.also { k -> k.fill(0) } != null) }
        setContent {
            PhoneCamTheme {
                Surface(Modifier.fillMaxSize()) {
                    Root(store, updates, resumeTick.intValue)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    override fun onStop() {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
    }
}

private fun hasPermission(context: Context, p: String) =
    ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

@Composable
private fun Root(store: PairingStore?, updates: UpdateChecker, resumeTick: Int) {
    val context = LocalContext.current
    val ui by AppState.state.collectAsState()

    // On app start, then at most every 6 h while the app stays open (Updates.shouldCheck gates each call).
    LaunchedEffect(Unit) {
        while (true) {
            updates.checkIfDue()
            delay(30L * 60 * 1000)
        }
    }

    val banner: @Composable () -> Unit = {
        UpdateBanner(ui.updateBanner, ui.updateStage, onUpdate = { updates.startUpdate(context) })
    }

    var cameraAsked by rememberSaveable { mutableStateOf(false) }
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    val cameraGranted = remember(resumeTick, cameraAsked) { hasPermission(context, Manifest.permission.CAMERA) }
    val notificationsGranted = remember(resumeTick, notificationsAsked) {
        Build.VERSION.SDK_INT < 33 || hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
    }

    val cameraRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraAsked = true }
    val notificationRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAsked = true
    }

    val screen = Modifier.fillMaxSize().safeDrawingPadding()

    if (!cameraGranted) {
        if (!cameraAsked) {
            RationaleScreen(R.string.perm_camera_why, false, { cameraRequest.launch(Manifest.permission.CAMERA) }, {}, screen)
        } else {
            CameraDeniedScreen(
                onOpenSettings = {
                    context.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")),
                    )
                },
                modifier = screen,
            )
        }
        return
    }
    if (!notificationsGranted && !notificationsAsked) {
        RationaleScreen(
            R.string.perm_notifications_why,
            true,
            { notificationRequest.launch(Manifest.permission.POST_NOTIFICATIONS) },
            { notificationsAsked = true },
            screen,
        )
        return
    }

    var pairError by rememberSaveable { mutableStateOf<Int?>(null) }
    var showLog by rememberSaveable { mutableStateOf(false) }

    fun startService() {
        ContextCompat.startForegroundService(context, Intent(context, StreamService::class.java))
    }

    // Stream automatically once the phone is paired and permissions are settled; Stop stays stopped.
    LaunchedEffect(ui.paired) {
        if (ui.paired && !AppState.state.value.streaming) startService()
    }

    fun accept(text: String) {
        val k = Auth.parsePairingLink(text)
        if (k == null) {
            pairError = R.string.pair_error_invalid
        } else if (store == null) {
            pairError = R.string.pair_error_storage
        } else {
            store.save(k)
            k.fill(0)
            pairError = null
            AppState.update { it.copy(paired = true) }
        }
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { accept(it) }
    }

    if (!ui.paired) {
        PairScreen(
            updateBanner = banner,
            errorRes = pairError,
            onScan = {
                scanner.launch(
                    ScanOptions()
                        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                        .setBeepEnabled(false)
                        .setOrientationLocked(false)
                        .setPrompt(context.getString(R.string.pair_scan_prompt)),
                )
            },
            onLink = { accept(it) },
            modifier = screen,
        )
        return
    }

    StatusScreen(
        ui = ui,
        updateBanner = banner,
        onStartStop = {
            if (ui.streaming) context.stopService(Intent(context, StreamService::class.java)) else startService()
        },
        onUnpair = {
            context.stopService(Intent(context, StreamService::class.java))
            store?.clear()
            AppState.update { it.copy(paired = false) }
        },
        onShareLog = { context.startActivity(LogBuffer.get(context).shareIntent(context)) },
        onViewLog = { showLog = true },
        onBatterySettings = {
            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        },
        modifier = screen,
    )
    if (showLog) {
        LogSheet(
            lines = LogBuffer.get(context).recentLines(),
            onShare = { context.startActivity(LogBuffer.get(context).shareIntent(context)) },
            onDismiss = { showLog = false },
        )
    }
}
