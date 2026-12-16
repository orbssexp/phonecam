package com.orbssexp.phonecam

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Surface
import com.orbssexp.phonecam.protocol.Profile
import java.nio.ByteBuffer

/**
 * H.264 hardware encoder fed by a Surface. Emits Annex-B access units; SPS+PPS are cached and prepended to every IDR.
 * If nothing comes out for [STALL_MS], the codec is rebuilt and [onRestart] receives the new input surface.
 */
class VideoEncoder(
    private val log: (String) -> Unit,
    private val onAccessUnit: (ptsUs: Long, keyframe: Boolean, annexB: ByteArray) -> Unit,
    private val onRestart: (Surface) -> Unit,
) {
    private val lock = Any()
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var profile: Profile? = null
    @Volatile private var csd: ByteArray? = null
    @Volatile private var generation = 0
    @Volatile private var lastOutputMs = 0L
    @Volatile private var running = false
    private var watchdog: Thread? = null

    /** Starts encoding for [p] and returns the Surface the camera must write to. */
    fun start(p: Profile): Surface = synchronized(lock) {
        profile = p
        val s = openCodec(p)
        running = true
        if (watchdog == null) {
            watchdog = Thread(::watchdogLoop, "enc-watchdog").also {
                it.isDaemon = true
                it.start()
            }
        }
        s
    }

    fun stop() {
        val w: Thread?
        synchronized(lock) {
            running = false
            closeCodec()
            profile = null
            w = watchdog
            watchdog = null
        }
        w?.interrupt()
    }

    fun requestKeyframe() {
        val c = synchronized(lock) { codec } ?: return
        try {
            c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        } catch (e: Exception) {
            log("encoder: keyframe request failed ${e.javaClass.simpleName}")
        }
    }

    fun setBitrate(bps: Int) {
        val c = synchronized(lock) { codec } ?: return
        try {
            c.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bps) })
        } catch (e: Exception) {
            log("encoder: bitrate change failed ${e.javaClass.simpleName}")
        }
    }

    private fun format(p: Profile, high: Boolean): MediaFormat =
        MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, p.width, p.height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, p.bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, p.fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            setInteger(MediaFormat.KEY_BITRATE_MODE, MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)
            if (high) setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileHigh)
            if (Build.VERSION.SDK_INT >= 29) setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
            if (Build.VERSION.SDK_INT >= 30) setInteger(MediaFormat.KEY_LATENCY, 1)
            setInteger(MediaFormat.KEY_PRIORITY, 0)
        }

    private fun openCodec(p: Profile): Surface {
        closeCodec()
        var c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        try {
            c.configure(format(p, true), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        } catch (e: Exception) {
            log("encoder: High profile rejected (${e.javaClass.simpleName}), retrying default")
            c.release()
            c = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            c.configure(format(p, false), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        }
        val s = c.createInputSurface()
        c.start()
        codec = c
        surface = s
        csd = null
        lastOutputMs = SystemClock.elapsedRealtime()
        val gen = ++generation
        Thread({ drain(c, gen) }, "enc-drain").start()
        log("encoder: started ${p.width}x${p.height}@${p.fps} ${p.bitrateBps / 1000} kbps")
        return s
    }

    private fun closeCodec() {
        generation++
        val c = codec
        codec = null
        try {
            c?.stop()
        } catch (_: Exception) {
        }
        try {
            c?.release()
        } catch (_: Exception) {
        }
        try {
            surface?.release()
        } catch (_: Exception) {
        }
        surface = null
    }

    private fun drain(c: MediaCodec, gen: Int) {
        val info = MediaCodec.BufferInfo()
        while (gen == generation) {
            val idx = try {
                c.dequeueOutputBuffer(info, 100_000)
            } catch (e: Exception) {
                if (gen == generation) log("encoder: dequeue failed ${e.javaClass.simpleName}")
                return
            }
            if (idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val f = c.outputFormat
                val sps = f.getByteBuffer("csd-0")
                val pps = f.getByteBuffer("csd-1")
                if (sps != null) csd = bytesOf(sps) + (pps?.let { bytesOf(it) } ?: ByteArray(0))
            } else if (idx >= 0) {
                try {
                    val buf = c.getOutputBuffer(idx)
                    if (buf != null && info.size > 0) handle(buf, info)
                } finally {
                    try {
                        c.releaseOutputBuffer(idx, false)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun handle(buf: ByteBuffer, info: MediaCodec.BufferInfo) {
        val data = ByteArray(info.size)
        buf.position(info.offset)
        buf.limit(info.offset + info.size)
        buf.get(data)
        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
            csd = data
            return
        }
        lastOutputMs = SystemClock.elapsedRealtime()
        val key = info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0
        val header = csd
        val out = if (key && header != null && !startsWithSps(data)) header + data else data
        onAccessUnit(info.presentationTimeUs, key, out)
    }

    private fun watchdogLoop() {
        try {
            while (true) {
                Thread.sleep(500)
                var fresh: Surface? = null
                synchronized(lock) {
                    val p = profile
                    if (running && p != null && SystemClock.elapsedRealtime() - lastOutputMs > STALL_MS) {
                        log("encoder: no output for $STALL_MS ms, restarting")
                        try {
                            fresh = openCodec(p)
                        } catch (e: Exception) {
                            log("encoder: restart failed ${e.javaClass.simpleName}")
                            lastOutputMs = SystemClock.elapsedRealtime()
                        }
                    }
                }
                fresh?.let { onRestart(it) }
            }
        } catch (_: InterruptedException) {
        }
    }

    private fun bytesOf(b: ByteBuffer): ByteArray {
        val d = b.duplicate()
        d.rewind()
        return ByteArray(d.remaining()).also { d.get(it) }
    }

    /** True when the first NAL unit is an SPS (type 7). */
    private fun startsWithSps(d: ByteArray): Boolean {
        var i = 0
        while (i + 3 < d.size && i < 8) {
            if (d[i].toInt() == 0 && d[i + 1].toInt() == 0) {
                if (d[i + 2].toInt() == 1) return d[i + 3].toInt() and 0x1f == 7
                if (d[i + 2].toInt() == 0 && i + 4 < d.size && d[i + 3].toInt() == 1) {
                    return d[i + 4].toInt() and 0x1f == 7
                }
            }
            i++
        }
        return false
    }

    private companion object {
        const val STALL_MS = 2_500L
    }
}
