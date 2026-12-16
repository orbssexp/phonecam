package com.orbssexp.phonecam.protocol

data class Size(val width: Int, val height: Int) {
    val area: Long get() = width.toLong() * height
}

data class Profile(val name: String, val width: Int, val height: Int, val fps: Int, val bitrateBps: Int)

object Profiles {
    val economy = Profile("economy", 1280, 720, 30, 5_000_000)
    val balanced = Profile("balanced", 1920, 1080, 30, 10_000_000)
    val quality = Profile("quality", 3840, 2160, 30, 30_000_000)
    val fps60 = Profile("fps60", 1920, 1080, 60, 16_000_000)

    fun byName(name: String): Profile? = when (name) {
        "economy" -> economy
        "balanced" -> balanced
        "quality" -> quality
        "fps60", "smooth" -> fps60
        else -> null
    }

    /**
     * Clamps [requested] to what the phone offers: the largest supported size not above the request (smallest
     * supported if all are above) and the highest supported fps not above the request. The bitrate scales down
     * with the pixel rate when the request was clamped. Never promises more than the phone does.
     */
    fun resolve(requested: Profile, supported: List<Size>, fpsRanges: List<IntRange>): Profile {
        require(supported.isNotEmpty()) { "camera reports no supported sizes for profile ${requested.name}" }
        val size = supported.filter { it.width <= requested.width && it.height <= requested.height }
            .maxByOrNull { it.area } ?: supported.minByOrNull { it.area }!!
        val uppers = fpsRanges.map { it.last }
        val fps = if (uppers.isEmpty()) requested.fps
        else uppers.filter { it <= requested.fps }.maxOrNull() ?: uppers.min()
        if (size.width == requested.width && size.height == requested.height && fps == requested.fps) return requested
        val ratio = (size.area.toDouble() * fps) / (requested.width.toLong() * requested.height * requested.fps)
        val bitrate = (requested.bitrateBps * minOf(1.0, ratio)).toInt().coerceAtLeast(500_000)
        return requested.copy(width = size.width, height = size.height, fps = fps, bitrateBps = minOf(bitrate, requested.bitrateBps))
    }
}

object Rot {
    const val LENS_FRONT = 0
    const val LENS_BACK = 1
}

/**
 * Clockwise quarter turns (0..3) the image needs to be upright.
 * [sensorOrientation] in degrees (SENSOR_ORIENTATION), [deviceRotation] as Surface.ROTATION_* (0..3), [lensFacing] as Camera2 (0 front, 1 back).
 */
fun rotFrom(sensorOrientation: Int, deviceRotation: Int, lensFacing: Int = Rot.LENS_BACK): Int {
    val dev = deviceRotation * 90
    val deg = if (lensFacing == Rot.LENS_FRONT) sensorOrientation + dev else sensorOrientation - dev
    return (((deg % 360) + 360) % 360) / 90
}
