package com.orbssexp.phonecam.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object Updates {
    class Release(val version: String, val apkUrl: String, val notes: String)

    private const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    private val TAG = Regex("""v?(\d+\.\d+\.\d+)""")
    private val VERSION = Regex("""(\d+)\.(\d+)\.(\d+)""")

    /** Latest GitHub release → version (tag without the "v") and first `.apk` asset; null if none or malformed. */
    fun parseLatest(githubReleaseJson: String): Release? {
        val root = try {
            Json.parseToJsonElement(githubReleaseJson) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: return null
        val tag = root.str("tag_name") ?: return null
        val version = TAG.matchEntire(tag)?.groupValues?.get(1) ?: return null
        val assets = root["assets"] as? JsonArray ?: return null
        val apkUrl = assets.asSequence()
            .mapNotNull { it as? JsonObject }
            .firstOrNull { it.str("name")?.endsWith(".apk") == true }
            ?.str("browser_download_url") ?: return null
        return Release(version, apkUrl, root.str("body") ?: "")
    }

    /** Numeric X.Y.Z comparison; anything malformed is not newer. */
    fun isNewer(installed: String, latest: String): Boolean {
        val a = parts(installed) ?: return false
        val b = parts(latest) ?: return false
        for (i in 0 until 3) {
            if (b[i] != a[i]) return b[i] > a[i]
        }
        return false
    }

    /** At most every 6 h (0 = never checked); a clock that went backwards also triggers a check. */
    fun shouldCheck(lastCheckMs: Long, nowMs: Long): Boolean =
        lastCheckMs <= 0L || nowMs < lastCheckMs || nowMs - lastCheckMs >= CHECK_INTERVAL_MS

    private fun parts(v: String): List<Long>? {
        val m = VERSION.matchEntire(v.trim()) ?: return null
        return m.groupValues.drop(1).map { it.toLongOrNull() ?: return null }
    }

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}
