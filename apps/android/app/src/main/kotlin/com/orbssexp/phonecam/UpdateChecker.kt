package com.orbssexp.phonecam

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.orbssexp.phonecam.protocol.Updates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Network seam: tests (and a debug override) can replace this; no test touches the internet. */
fun interface ReleaseFetcher {
    /** Raw JSON of the latest release, or null on any failure. Blocking. */
    fun fetchLatestJson(userAgent: String): String?
}

class GithubReleaseFetcher(private val url: String = LATEST_URL) : ReleaseFetcher {
    override fun fetchLatestJson(userAgent: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        return try {
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS
            conn.setRequestProperty("User-Agent", userAgent)
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            if (conn.responseCode != 200) null else conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val LATEST_URL = "https://api.github.com/repos/orbssexp/phonecam/releases/latest"
        private const val TIMEOUT_MS = 10_000
    }
}

class UpdateChecker(
    context: Context,
    private val fetcher: ReleaseFetcher = GithubReleaseFetcher(),
    private val installedVersion: String = BuildConfig.VERSION_NAME,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("phonecam_updates", Context.MODE_PRIVATE)
    private val log = LogBuffer.get(app)

    @Volatile private var release: Updates.Release? = null

    /** Checks GitHub if 6 h passed since the last attempt. Failures are silent apart from one log line. */
    suspend fun checkIfDue() {
        val now = clock()
        if (!Updates.shouldCheck(prefs.getLong(KEY_LAST, 0L), now)) return
        prefs.edit().putLong(KEY_LAST, now).apply()
        val json = try {
            withContext(Dispatchers.IO) { fetcher.fetchLatestJson("PhoneCam-Android/$installedVersion") }
        } catch (e: Exception) {
            log.log("update: check failed ${e.javaClass.simpleName}")
            return
        }
        if (json == null) {
            log.log("update: check failed (no response)")
            return
        }
        val latest = Updates.parseLatest(json)
        if (latest != null && Updates.isNewer(installedVersion, latest.version)) {
            release = latest
            AppState.update { it.copy(updateBanner = latest.version) }
            log.log("update: ${latest.version} available")
        } else {
            log.log("update: up to date")
        }
    }

    /** The Update button. Asks for install permission first, otherwise downloads and opens the installer. */
    fun startUpdate(context: Context) {
        val r = release ?: return
        if (!app.packageManager.canRequestPackageInstalls()) {
            AppState.update { it.copy(updateStage = UpdateStage.NEEDS_PERMISSION) }
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        download(r)
    }

    private fun download(r: Updates.Release) {
        val name = "PhoneCam-${r.version}.apk"
        val dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
        if (dir == null) {
            log.log("update: no external files dir")
            return
        }
        File(dir, name).delete()
        val request = DownloadManager.Request(Uri.parse(r.apkUrl))
            .setTitle(name)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, name)
        val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val id = try {
            dm.enqueue(request)
        } catch (e: Exception) {
            log.log("update: download failed to start ${e.javaClass.simpleName}")
            return
        }
        AppState.update { it.copy(updateStage = UpdateStage.DOWNLOADING) }
        log.log("update: downloading ${r.version}")
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                app.unregisterReceiver(this)
                AppState.update { it.copy(updateStage = UpdateStage.IDLE) }
                val file = File(dir, name)
                if (file.exists() && file.length() > 0) install(file) else log.log("update: download failed")
            }
        }
        ContextCompat.registerReceiver(
            app, receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), ContextCompat.RECEIVER_EXPORTED,
        )
    }

    private fun install(file: File) {
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            app.startActivity(intent)
        } catch (e: Exception) {
            log.log("update: installer did not open ${e.javaClass.simpleName}")
        }
    }

    private companion object {
        const val KEY_LAST = "last_check_ms"
    }
}
