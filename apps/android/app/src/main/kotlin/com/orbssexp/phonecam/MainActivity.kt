package com.orbssexp.phonecam

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.orbssexp.phonecam.protocol.Auth

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val store = try {
            PairingStore(this)
        } catch (e: Exception) {
            LogBuffer.get(this).log("pairing store unavailable: ${e.javaClass.simpleName}")
            null
        }
        AppState.update { it.copy(paired = store?.load() != null) }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    MainScreen(store)
                }
            }
        }
    }
}

private fun hasPermission(context: Context, p: String) =
    ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

@Composable
private fun MainScreen(store: PairingStore?) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val ui by AppState.state.collectAsState()
    var message by remember { mutableStateOf("") }
    var pasted by remember { mutableStateOf("") }

    fun accept(text: String) {
        val k = Auth.parsePairingLink(text)
        if (k == null) {
            message = "That is not a valid PhoneCam link."
        } else if (store == null) {
            message = "Secure storage is not available on this phone."
        } else {
            store.save(k)
            k.fill(0)
            AppState.update { it.copy(paired = true) }
            pasted = ""
            message = "Paired."
        }
    }

    fun startService() {
        ContextCompat.startForegroundService(context, Intent(context, StreamService::class.java))
    }

    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { accept(it) }
    }

    fun launchScan() {
        scanner.launch(
            ScanOptions()
                .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                .setBeepEnabled(false)
                .setOrientationLocked(false)
                .setPrompt("Scan the QR code on your PC"),
        )
    }

    var afterPermissions by remember { mutableStateOf("") }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val cameraOk = grants[Manifest.permission.CAMERA] ?: hasPermission(context, Manifest.permission.CAMERA)
        val next = afterPermissions
        afterPermissions = ""
        if (!cameraOk) {
            message = "Camera permission is needed to stream."
        } else if (next == "start") {
            startService()
        } else if (next == "scan") {
            launchScan()
        }
    }

    fun withPermissions(next: String) {
        val wanted = buildList {
            add(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        }.filter { !hasPermission(context, it) }
        if (wanted.isEmpty()) {
            if (next == "start") startService() else launchScan()
        } else {
            afterPermissions = next
            message = "PhoneCam needs the camera to send video, and notifications to keep running."
            permissions.launch(wanted.toTypedArray())
        }
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("PhoneCam", style = MaterialTheme.typography.headlineMedium)
        Text(
            (if (ui.paired) "Paired" else "Not paired") + " / " + (if (ui.streaming) "Streaming" else "Stopped") +
                (if (ui.streaming) (if (ui.desktopConnected) " (PC connected)" else " (waiting for PC)") else ""),
        )
        Button(onClick = { withPermissions("scan") }, Modifier.fillMaxWidth()) { Text("Scan QR") }
        OutlinedTextField(
            value = pasted,
            onValueChange = { pasted = it },
            label = { Text("Paste link") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(onClick = { accept(pasted) }, Modifier.fillMaxWidth(), enabled = pasted.isNotBlank()) {
            Text("Use pasted link")
        }
        Button(
            onClick = {
                if (ui.streaming) {
                    context.stopService(Intent(context, StreamService::class.java))
                } else if (!ui.paired) {
                    message = "Pair with your PC first."
                } else {
                    withPermissions("start")
                }
            },
            Modifier.fillMaxWidth(),
        ) { Text(if (ui.streaming) "Stop" else "Start") }
        if (message.isNotEmpty()) Text(message)
    }
}
