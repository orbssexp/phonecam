package com.orbssexp.phonecam

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.display.DisplayManager
import android.media.MediaCodec
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.view.Display
import android.view.Surface
import com.orbssexp.phonecam.protocol.Control
import com.orbssexp.phonecam.protocol.Profile
import com.orbssexp.phonecam.protocol.Profiles
import com.orbssexp.phonecam.protocol.Rot
import com.orbssexp.phonecam.protocol.Size
import com.orbssexp.phonecam.protocol.rotFrom
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Camera2 wrapper: back lenses, zoom, torch, target fps and the upright rotation hint. */
class CameraController(context: Context, private val log: (String) -> Unit) {
    interface Listener {
        /** The camera stopped delivering (disconnected, taken by another app, or errored). */
        fun onCameraLost(reason: String)

        /** The camera we want became available again after a loss. */
        fun onCameraAvailable()
    }

    var listener: Listener? = null

    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val displays = app.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val thread = HandlerThread("camera").also { it.start() }
    private val handler = Handler(thread.looper)

    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var builder: CaptureRequest.Builder? = null
    private var chars: CameraCharacteristics? = null
    private var lensId: String? = null
    private var resolved: Profile? = null
    private var zoom = 1f
    private var torch = false
    private var wantOpen = false
    private var rotCache = 0
    private var rotCacheAt = 0L

    private val availability = object : CameraManager.AvailabilityCallback() {
        override fun onCameraAvailable(cameraId: String) {
            val lost = synchronized(this@CameraController) { wantOpen && device == null && cameraId == lensId }
            if (lost) listener?.onCameraAvailable()
        }
    }

    init {
        manager.registerAvailabilityCallback(availability, handler)
    }

    private fun backIds(): List<String> = manager.cameraIdList.filter {
        manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
    }

    /** Id of the lens to use when none is requested: the one whose focal length is closest to a normal wide lens. */
    fun defaultLensId(): String {
        val ids = backIds()
        require(ids.isNotEmpty()) { "no back camera" }
        return ids.minByOrNull { kotlin.math.abs(equivFocal(manager.getCameraCharacteristics(it)) - 26f) } ?: ids.first()
    }

    fun lenses(): List<Control.Lens> = backIds().map { Control.Lens(it, label(manager.getCameraCharacteristics(it))) }

    private fun equivFocal(c: CameraCharacteristics): Float {
        val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return 26f
        val sensor = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE) ?: return 26f
        val diag = hypot(sensor.width.toDouble(), sensor.height.toDouble()).toFloat()
        return if (diag > 0f) focal * 43.27f / diag else 26f
    }

    private fun label(c: CameraCharacteristics): String {
        val eq = equivFocal(c).roundToInt()
        val kind = when {
            eq < 20 -> "Ultra-wide"
            eq < 40 -> "Wide"
            eq < 70 -> "Tele 2x"
            else -> "Tele"
        }
        return "$kind ${eq}mm"
    }

    /** Clamps [profile] to what this lens really offers. */
    fun resolve(profile: Profile, lens: String?): Profile {
        val c = manager.getCameraCharacteristics(lens ?: defaultLensId())
        val map = c.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val sizes = (map?.getOutputSizes(MediaCodec::class.java) ?: emptyArray()).map { Size(it.width, it.height) }
        val ranges = (c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: emptyArray())
            .map { it.lower..it.upper }
        return Profiles.resolve(profile, sizes, ranges)
    }

    private fun pickFpsRange(c: CameraCharacteristics, fps: Int): Range<Int>? {
        val all = c.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES) ?: return null
        return all.filter { it.upper == fps }.maxByOrNull { it.lower }
            ?: all.filter { it.upper <= fps }.maxByOrNull { it.upper }
            ?: all.firstOrNull()
    }

    /** Opens [lens] and streams to [surface] at the (already resolved) [profile]. Replaces any earlier session. */
    @SuppressLint("MissingPermission")
    @Synchronized
    fun open(profile: Profile, surface: Surface, lens: String?) {
        closeInternal()
        val id = lens ?: defaultLensId()
        val c = manager.getCameraCharacteristics(id)
        lensId = id
        chars = c
        resolved = profile
        wantOpen = true
        if (zoom < zoomMin()) zoom = zoomMin()
        if (zoom > zoomMax()) zoom = zoomMax()
        log("camera: opening $id for ${profile.width}x${profile.height}@${profile.fps}")
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(camera: CameraDevice) {
                synchronized(this@CameraController) {
                    if (!wantOpen || lensId != id) {
                        camera.close()
                        return
                    }
                    device = camera
                }
                startSession(camera, surface, profile, c)
            }

            override fun onDisconnected(camera: CameraDevice) {
                log("camera: disconnected")
                lose(camera, "disconnected")
            }

            override fun onError(camera: CameraDevice, error: Int) {
                log("camera: error $error")
                lose(camera, "error $error")
            }
        }, handler)
    }

    @Suppress("DEPRECATION")
    private fun startSession(camera: CameraDevice, surface: Surface, profile: Profile, c: CameraCharacteristics) {
        try {
            val b = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)
            b.addTarget(surface)
            pickFpsRange(c, profile.fps)?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
            b.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
            synchronized(this) { builder = b }
            applyZoomTorch(b)
            camera.createCaptureSession(
                listOf(surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        synchronized(this@CameraController) {
                            if (device !== camera) {
                                s.close()
                                return
                            }
                            session = s
                        }
                        repeat()
                        log("camera: streaming")
                    }

                    override fun onConfigureFailed(s: CameraCaptureSession) {
                        log("camera: session configure failed")
                        lose(camera, "configure failed")
                    }
                },
                handler,
            )
        } catch (e: Exception) {
            log("camera: session start threw ${e.javaClass.simpleName}")
            lose(camera, "session error")
        }
    }

    private fun lose(camera: CameraDevice, reason: String) {
        val mine = synchronized(this) {
            if (device === camera) {
                device = null
                session = null
                builder = null
                true
            } else {
                false
            }
        }
        try {
            camera.close()
        } catch (_: Exception) {
        }
        if (mine) listener?.onCameraLost(reason)
    }

    @Synchronized
    private fun repeat() {
        val s = session ?: return
        val b = builder ?: return
        try {
            s.setRepeatingRequest(b.build(), null, handler)
        } catch (e: CameraAccessException) {
            log("camera: repeating request failed")
        } catch (e: IllegalStateException) {
            log("camera: repeating request on closed session")
        }
    }

    private fun applyZoomTorch(b: CaptureRequest.Builder) {
        val c = chars ?: return
        if (Build.VERSION.SDK_INT >= 30) {
            b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        } else {
            val r = c.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)
            if (r != null && zoom > 1f) {
                val w = (r.width() / zoom).toInt()
                val h = (r.height() / zoom).toInt()
                val x = r.centerX() - w / 2
                val y = r.centerY() - h / 2
                b.set(CaptureRequest.SCALER_CROP_REGION, Rect(x, y, x + w, y + h))
            } else if (r != null) {
                b.set(CaptureRequest.SCALER_CROP_REGION, r)
            }
        }
        val hasFlash = c.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        b.set(CaptureRequest.FLASH_MODE, if (torch && hasFlash) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
    }

    @Synchronized
    fun setZoom(z: Float) {
        zoom = z.coerceIn(zoomMin(), zoomMax())
        builder?.let { applyZoomTorch(it) }
        repeat()
    }

    @Synchronized
    fun setTorch(on: Boolean) {
        torch = on
        builder?.let { applyZoomTorch(it) }
        repeat()
    }

    fun zoomMin(): Float {
        val c = chars ?: return 1f
        return if (Build.VERSION.SDK_INT >= 30) c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.lower ?: 1f else 1f
    }

    fun zoomMax(): Float {
        val c = chars ?: return 1f
        return if (Build.VERSION.SDK_INT >= 30) {
            c.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper ?: 1f
        } else {
            c.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        }
    }

    /** Clockwise quarter turns needed for upright video; follows device rotation. */
    @Synchronized
    fun rot(): Int {
        val c = chars ?: return 0
        val now = SystemClock.elapsedRealtime()
        if (now - rotCacheAt > 500) {
            val sensor = c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 0
            val facing = if (c.get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_FRONT) {
                Rot.LENS_FRONT
            } else {
                Rot.LENS_BACK
            }
            val display = displays.getDisplay(Display.DEFAULT_DISPLAY)
            rotCache = rotFrom(sensor, display?.rotation ?: Surface.ROTATION_0, facing)
            rotCacheAt = now
        }
        return rotCache
    }

    /** Capabilities with the real resolved width/height/fps. */
    @Synchronized
    fun caps(): Control.Caps {
        val c = chars
        val p = resolved
        return Control.Caps(
            lenses = lenses(),
            current = lensId ?: "",
            zoomMin = zoomMin(),
            zoomMax = zoomMax(),
            torch = c?.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true,
            rotation = rot(),
            width = p?.width,
            height = p?.height,
            fps = p?.fps?.toFloat(),
        )
    }

    @Synchronized
    fun currentLens(): String? = lensId

    @Synchronized
    fun close() {
        wantOpen = false
        closeInternal()
    }

    @Synchronized
    private fun closeInternal() {
        val s = session
        val d = device
        session = null
        device = null
        builder = null
        try {
            s?.close()
        } catch (_: Exception) {
        }
        try {
            d?.close()
        } catch (_: Exception) {
        }
    }

    fun release() {
        close()
        try {
            manager.unregisterAvailabilityCallback(availability)
        } catch (_: Exception) {
        }
        thread.quitSafely()
    }
}
