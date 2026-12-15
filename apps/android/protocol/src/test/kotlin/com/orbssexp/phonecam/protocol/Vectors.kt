package com.orbssexp.phonecam.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long

/** Loads docs/android/protocol-vectors.json, copied onto the test classpath by Gradle. */
object Vectors {
    val root: JsonObject by lazy {
        val text = Vectors::class.java.getResourceAsStream("/protocol-vectors.json")!!
            .readBytes().toString(Charsets.UTF_8)
        Json.parseToJsonElement(text).jsonObject
    }

    fun str(key: String): String = root.getValue(key).jsonPrimitive.content
    val k: ByteArray get() = hex(str("k_hex"))
    val frames: List<JsonObject> get() = root.getValue("frames").jsonArray.map { it.jsonObject }
    fun frame(name: String): JsonObject = frames.first { it.getValue("name").jsonPrimitive.content == name }

    fun JsonObject.s(key: String): String = getValue(key).jsonPrimitive.content
    fun JsonObject.i(key: String): Int = getValue(key).jsonPrimitive.int
    fun JsonObject.l(key: String): Long = getValue(key).jsonPrimitive.long
    fun JsonObject.b(key: String): Boolean = getValue(key).jsonPrimitive.boolean

    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    fun toHex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
}
