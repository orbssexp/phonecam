package com.orbssexp.phonecam

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import com.orbssexp.phonecam.protocol.Redact
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Rolling log file in filesDir/logs (rotated near 1 MB, two files kept). Every line is redacted before it is written. */
class LogBuffer private constructor(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "logs").apply { mkdirs() }
    private val current = File(dir, "phonecam.log")
    private val old = File(dir, "phonecam.log.1")
    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)

    @Synchronized
    fun log(line: String) {
        val safe = Redact.line(line)
        Log.d(TAG, safe)
        try {
            if (current.length() > MAX_BYTES) {
                old.delete()
                current.renameTo(old)
            }
            current.appendText("${fmt.format(Date())} $safe\n")
        } catch (e: Exception) {
            Log.w(TAG, "log write failed: ${e.javaClass.simpleName}")
        }
    }

    /** Last [max] lines of the current log, redacted again on the way out. */
    @Synchronized
    fun recentLines(max: Int = 200): List<String> = try {
        if (current.exists()) current.readLines().takeLast(max).map { Redact.line(it) } else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun shareIntent(context: Context): Intent {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", current)
        return Intent.createChooser(
            Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            },
            context.getString(R.string.log_share_chooser),
        )
    }

    companion object {
        private const val TAG = "PhoneCam"
        private const val MAX_BYTES = 1_000_000L

        @Volatile private var instance: LogBuffer? = null

        fun get(context: Context): LogBuffer =
            instance ?: synchronized(this) { instance ?: LogBuffer(context).also { instance = it } }
    }
}
