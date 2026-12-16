package com.orbssexp.phonecam.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Control messages (frame type 1): JSON tagged by `"type"`, snake_case, unknown fields ignored, nulls omitted. */
sealed interface Control {
    data class Lens(val id: String, val label: String)

    data class Caps(
        val lenses: List<Lens>,
        val current: String,
        val zoomMin: Float,
        val zoomMax: Float,
        val torch: Boolean,
        val rotation: Int?,
        val width: Int?,
        val height: Int?,
        val fps: Float?,
    ) : Control

    data class Set(val profile: String?, val zoom: Float?, val torch: Boolean?, val lens: String?) : Control
    data class Ping(val t: Long) : Control
    data class Pong(val t: Long, val battery: Float?, val charging: Boolean?) : Control
    object Keyframe : Control
    data class Paused(val reason: String) : Control // "call" | "background" | "locked" | "unknown"
    object Resumed : Control

    companion object {
        /** Null for unknown types, malformed JSON, or messages missing required fields. */
        fun parse(json: String): Control? {
            val o = JsonCodec.parseObject(json) ?: return null
            return when (o.str("type")) {
                "caps" -> {
                    val lensArr = o["lenses"] as? JsonArray ?: return null
                    val lenses = lensArr.map {
                        val lo = it as? JsonObject ?: return null
                        Lens(lo.str("id") ?: return null, lo.str("label") ?: return null)
                    }
                    Caps(
                        lenses = lenses,
                        current = o.str("current") ?: return null,
                        zoomMin = o.float("zoom_min") ?: return null,
                        zoomMax = o.float("zoom_max") ?: return null,
                        torch = o.bool("torch") ?: return null,
                        rotation = o.int("rotation"),
                        width = o.int("width"),
                        height = o.int("height"),
                        fps = o.float("fps"),
                    )
                }
                "set" -> Set(o.str("profile"), o.float("zoom"), o.bool("torch"), o.str("lens"))
                "ping" -> Ping(o.long("t") ?: return null)
                "pong" -> Pong(o.long("t") ?: return null, o.float("battery"), o.bool("charging"))
                "keyframe" -> Keyframe
                "paused" -> Paused(o.str("reason") ?: "unknown")
                "resumed" -> Resumed
                else -> null
            }
        }

        fun toJson(c: Control): String {
            val fields = LinkedHashMap<String, JsonElement>()
            fun put(key: String, v: JsonElement?) {
                if (v != null && v !is JsonNull) fields[key] = v
            }
            when (c) {
                is Caps -> {
                    fields["type"] = JsonPrimitive("caps")
                    fields["lenses"] = JsonArray(
                        c.lenses.map { JsonObject(mapOf("id" to JsonPrimitive(it.id), "label" to JsonPrimitive(it.label))) },
                    )
                    fields["current"] = JsonPrimitive(c.current)
                    fields["zoom_min"] = JsonPrimitive(c.zoomMin)
                    fields["zoom_max"] = JsonPrimitive(c.zoomMax)
                    fields["torch"] = JsonPrimitive(c.torch)
                    put("rotation", c.rotation?.let { JsonPrimitive(it) })
                    put("width", c.width?.let { JsonPrimitive(it) })
                    put("height", c.height?.let { JsonPrimitive(it) })
                    put("fps", c.fps?.let { JsonPrimitive(it) })
                }
                is Set -> {
                    fields["type"] = JsonPrimitive("set")
                    put("profile", c.profile?.let { JsonPrimitive(it) })
                    put("zoom", c.zoom?.let { JsonPrimitive(it) })
                    put("torch", c.torch?.let { JsonPrimitive(it) })
                    put("lens", c.lens?.let { JsonPrimitive(it) })
                }
                is Ping -> {
                    fields["type"] = JsonPrimitive("ping")
                    fields["t"] = JsonPrimitive(c.t)
                }
                is Pong -> {
                    fields["type"] = JsonPrimitive("pong")
                    fields["t"] = JsonPrimitive(c.t)
                    put("battery", c.battery?.let { JsonPrimitive(it) })
                    put("charging", c.charging?.let { JsonPrimitive(it) })
                }
                Keyframe -> fields["type"] = JsonPrimitive("keyframe")
                is Paused -> {
                    fields["type"] = JsonPrimitive("paused")
                    fields["reason"] = JsonPrimitive(c.reason)
                }
                Resumed -> fields["type"] = JsonPrimitive("resumed")
            }
            return JsonObject(fields).toString()
        }
    }
}

/** Handshake messages (frame type 1): JSON tagged by `"t"`, keys emitted in alphabetical order like the desktop. */
object Handshake {
    sealed interface Message
    data class Hello(val v: Int, val nonce: String) : Message
    data class AuthReply(val nonce: String, val proof: String) : Message
    data class AuthOk(val proof: String) : Message

    /** Null for malformed JSON, unknown tags, or missing fields. */
    fun parse(json: String): Message? {
        val o = JsonCodec.parseObject(json) ?: return null
        return when (o.str("t")) {
            "hello" -> Hello(o.int("v") ?: return null, o.str("nonce") ?: return null)
            "auth" -> AuthReply(o.str("nonce") ?: return null, o.str("proof") ?: return null)
            "auth_ok" -> AuthOk(o.str("proof") ?: return null)
            else -> null
        }
    }

    fun toJson(m: Message): String = when (m) {
        is Hello -> JsonObject(
            mapOf("nonce" to JsonPrimitive(m.nonce), "t" to JsonPrimitive("hello"), "v" to JsonPrimitive(m.v)),
        )
        is AuthReply -> JsonObject(
            mapOf("nonce" to JsonPrimitive(m.nonce), "proof" to JsonPrimitive(m.proof), "t" to JsonPrimitive("auth")),
        )
        is AuthOk -> JsonObject(mapOf("proof" to JsonPrimitive(m.proof), "t" to JsonPrimitive("auth_ok")))
    }.toString()
}

private object JsonCodec {
    fun parseObject(json: String): JsonObject? =
        try {
            Json.parseToJsonElement(json) as? JsonObject
        } catch (e: Exception) {
            null
        }
}

private fun JsonObject.prim(key: String): JsonPrimitive? = this[key] as? JsonPrimitive
private fun JsonObject.str(key: String): String? = prim(key)?.takeIf { it.isString }?.contentOrNull
private fun JsonObject.bool(key: String): Boolean? = prim(key)?.takeIf { !it.isString }?.booleanOrNull
private fun JsonObject.int(key: String): Int? = prim(key)?.takeIf { !it.isString }?.intOrNull
private fun JsonObject.long(key: String): Long? = prim(key)?.takeIf { !it.isString }?.longOrNull
private fun JsonObject.float(key: String): Float? = prim(key)?.takeIf { !it.isString }?.floatOrNull
