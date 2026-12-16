package com.orbssexp.phonecam

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.view.Surface
import com.orbssexp.phonecam.protocol.Auth
import com.orbssexp.phonecam.protocol.Control
import com.orbssexp.phonecam.protocol.PeerEvents
import com.orbssexp.phonecam.protocol.PeerServer
import com.orbssexp.phonecam.protocol.Profile
import com.orbssexp.phonecam.protocol.Profiles
import java.util.concurrent.Executors

/** Foreground service that owns the peer server, camera and encoder and wires them together. */
class StreamService : Service(), PeerEvents, CameraController.Listener {
    private lateinit var logBuffer: LogBuffer
    private lateinit var camera: CameraController
    private lateinit var encoder: VideoEncoder
    private var server: PeerServer? = null
    private var nsd: NsdAdvertiser? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "stream-worker") }
    private val main = Handler(Looper.getMainLooper())

    // Touched only on the worker thread (and set once before it starts).
    private var requested: Profile = Profiles.balanced
    private var lens: String? = null
    private var resolved: Profile? = null
    private var surface: Surface? = null
    private var paused = false
    private var started = false

    private fun log(line: String) = logBuffer.log(line)

    override fun onCreate() {
        super.onCreate()
        logBuffer = LogBuffer.get(this)
        camera = CameraController(this, ::log)
        camera.listener = this
        encoder = VideoEncoder(
            log = ::log,
            onAccessUnit = { pts, key, data -> server?.sendVideo(pts, key, camera.rot(), data) },
            onRestart = { s -> worker.execute { reopenCamera(s) } },
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            enterForeground()
        } catch (e: Exception) {
            log("service: cannot start foreground (${e.javaClass.simpleName}); camera permission missing?")
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) return START_NOT_STICKY
        val k = PairingStore(this).load()
        if (k == null) {
            log("service: not paired, stopping")
            stopSelf()
            return START_NOT_STICKY
        }
        started = true
        acquireWakeLock()
        val adv = NsdAdvertiser(this, ::log).also { nsd = it }
        val srv = PeerServer(
            secret = k,
            deviceName = NsdAdvertiser.deviceName(this),
            advertiser = adv,
            events = this,
            log = ::log,
            statusProvider = ::batteryStatus,
        )
        server = srv
        try {
            srv.start()
        } catch (e: Exception) {
            log("service: server start failed ${e.javaClass.simpleName}")
            stopSelf()
            return START_NOT_STICKY
        }
        log("service: listening on port ${srv.port}, id ${Auth.serviceId(k)}")
        AppState.update { it.copy(paired = true, streaming = true, desktopConnected = false) }
        worker.execute { startPipeline() }
        return START_NOT_STICKY
    }

    private fun enterForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Streaming", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, StreamService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setContentTitle("PhoneCam is streaming")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        } else {
            startForeground(NOTIF_ID, n)
        }
    }

    private fun acquireWakeLock() {
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "phonecam:stream").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun batteryStatus(): Pair<Float?, Boolean?> {
        val i = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null to null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val frac = if (level >= 0 && scale > 0) level.toFloat() / scale else null
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        AppState.update { it.copy(battery = frac) }
        return frac to charging
    }

    // --- pipeline (worker thread) ---

    private fun startPipeline() {
        try {
            val l = lens ?: camera.defaultLensId().also { lens = it }
            val r = camera.resolve(requested, l)
            resolved = r
            server?.let { if (it.bitrateBps != r.bitrateBps) it.bitrateBps = r.bitrateBps }
            val s = encoder.start(r)
            surface = s
            camera.open(r, s, l)
            AppState.update {
                it.copy(profile = requested.name, lens = l, width = r.width, height = r.height, fps = r.fps.toFloat())
            }
            log("service: pipeline ${r.width}x${r.height}@${r.fps} lens $l")
        } catch (e: Exception) {
            log("service: pipeline start failed ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun stopPipeline() {
        camera.close()
        encoder.stop()
        surface = null
    }

    private fun restartPipeline() {
        stopPipeline()
        startPipeline()
    }

    private fun reopenCamera(s: Surface) {
        val r = resolved ?: return
        surface = s
        try {
            camera.open(r, s, lens)
        } catch (e: Exception) {
            log("service: camera reopen failed ${e.javaClass.simpleName}")
        }
    }

    private fun sendCapsAndKeyframe() {
        server?.sendControl(camera.caps())
        encoder.requestKeyframe()
    }

    // --- PeerEvents (reader threads) ---

    override fun onDesktopConnected(authenticated: Boolean) {
        if (!authenticated) return
        log("service: desktop connected")
        AppState.update { it.copy(desktopConnected = true) }
        worker.execute { sendCapsAndKeyframe() }
    }

    override fun onKeyframeRequested() {
        encoder.requestKeyframe()
    }

    override fun onSet(set: Control.Set) {
        worker.execute {
            var restart = false
            set.profile?.let { name ->
                val p = Profiles.byName(name)
                if (p == null) log("service: unknown profile $name") else if (p != requested) {
                    requested = p
                    restart = true
                }
            }
            set.lens?.let { id ->
                if (id != lens && camera.lenses().any { it.id == id }) {
                    lens = id
                    restart = true
                }
            }
            if (restart) restartPipeline()
            set.zoom?.let { camera.setZoom(it) }
            set.torch?.let { camera.setTorch(it) }
            if (restart) sendCapsAndKeyframe()
        }
    }

    // --- CameraController.Listener ---

    override fun onCameraLost(reason: String) {
        worker.execute {
            if (paused) return@execute
            paused = true
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val why = when (am.mode) {
                AudioManager.MODE_IN_CALL, AudioManager.MODE_RINGTONE, AudioManager.MODE_IN_COMMUNICATION -> "call"
                else -> "unknown"
            }
            log("service: camera lost ($reason), paused as $why")
            server?.sendControl(Control.Paused(why))
            scheduleRetry()
        }
    }

    override fun onCameraAvailable() {
        worker.execute { resumeIfPaused() }
    }

    private fun scheduleRetry() {
        main.postDelayed({ worker.execute { if (paused) resumeIfPaused() } }, RETRY_MS)
    }

    private fun resumeIfPaused() {
        if (!paused || !started) return
        val s = surface
        val r = resolved
        if (s == null || r == null) return
        try {
            camera.open(r, s, lens)
            paused = false
            log("service: camera back, resuming")
            server?.sendControl(Control.Resumed)
            sendCapsAndKeyframe()
        } catch (e: Exception) {
            log("service: resume failed ${e.javaClass.simpleName}")
            scheduleRetry()
        }
    }

    override fun onTrimMemory(level: Int) {
        if (level >= TRIM_MEMORY_RUNNING_CRITICAL) log("service: low memory (level $level)")
    }

    override fun onDestroy() {
        started = false
        main.removeCallbacksAndMessages(null)
        server?.stop()
        nsd?.stop()
        encoder.stop()
        camera.release()
        worker.shutdownNow()
        wakeLock?.let { if (it.isHeld) it.release() }
        AppState.update { it.copy(streaming = false, desktopConnected = false) }
        log("service: stopped")
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.orbssexp.phonecam.STOP"
        private const val CHANNEL = "stream"
        private const val NOTIF_ID = 1
        private const val RETRY_MS = 2_000L
    }
}
