package com.orbssexp.phonecam.protocol

import com.orbssexp.phonecam.protocol.Vectors.s
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ControlTest {
    private fun obj(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    private fun roundTrip(c: Control) {
        assertEquals(c, Control.parse(Control.toJson(c)))
    }

    private val lenses = listOf(Control.Lens("0", "Wide"), Control.Lens("2", "Ultra-wide"))

    @Test fun every_type_round_trips() {
        roundTrip(Control.Caps(lenses, "0", 1f, 8f, true, 1, 1920, 1080, 30f))
        roundTrip(Control.Caps(lenses, "0", 0.5f, 4f, false, null, null, null, null))
        roundTrip(Control.Set("fps60", 2.5f, true, "2"))
        roundTrip(Control.Set(null, null, null, null))
        roundTrip(Control.Ping(123456789012L))
        roundTrip(Control.Pong(42L, 0.8f, true))
        roundTrip(Control.Pong(42L, null, null))
        roundTrip(Control.Keyframe)
        roundTrip(Control.Paused("call"))
        roundTrip(Control.Resumed)
    }

    @Test fun tags_and_snake_case_field_names() {
        val caps = obj(Control.toJson(Control.Caps(lenses, "0", 1f, 8f, true, 1, 1920, 1080, 30f)))
        assertEquals("caps", caps.s("type"))
        for (key in listOf("lenses", "current", "zoom_min", "zoom_max", "torch", "rotation", "width", "height", "fps")) {
            assertTrue(key in caps, key)
        }
        assertFalse("zoomMin" in caps)
        assertEquals("keyframe", obj(Control.toJson(Control.Keyframe)).s("type"))
        assertEquals("resumed", obj(Control.toJson(Control.Resumed)).s("type"))
        assertEquals("call", obj(Control.toJson(Control.Paused("call"))).s("reason"))
        assertEquals("pong", obj(Control.toJson(Control.Pong(1, 0.5f, false))).s("type"))
    }

    @Test fun caps_omits_null_optionals() {
        val caps = obj(Control.toJson(Control.Caps(lenses, "0", 1f, 8f, false, null, null, null, null)))
        for (key in listOf("rotation", "width", "height", "fps")) assertFalse(key in caps, key)
        val pong = obj(Control.toJson(Control.Pong(1, null, null)))
        assertFalse("battery" in pong)
        assertFalse("charging" in pong)
        val set = obj(Control.toJson(Control.Set("economy", null, null, null)))
        assertEquals(setOf("type", "profile"), set.keys)
    }

    @Test fun parses_partial_set() {
        assertEquals(
            Control.Set(profile = "fps60", zoom = null, torch = null, lens = null),
            Control.parse("""{"type":"set","profile":"fps60"}"""),
        )
    }

    @Test fun parses_full_set() {
        assertEquals(
            Control.Set("quality", 3f, false, "1"),
            Control.parse("""{"type":"set","profile":"quality","zoom":3,"torch":false,"lens":"1"}"""),
        )
    }

    @Test fun unknown_type_and_garbage_parse_to_null() {
        assertNull(Control.parse("""{"type":"teleport"}"""))
        assertNull(Control.parse("""{"nope":1}"""))
        assertNull(Control.parse("not json"))
        assertNull(Control.parse("[1,2]"))
    }

    @Test fun unknown_fields_are_ignored() {
        assertEquals(Control.Ping(7), Control.parse("""{"type":"ping","t":7,"extra":{"a":1}}"""))
        assertEquals(Control.Keyframe, Control.parse("""{"type":"keyframe","whatever":true}"""))
    }

    @Test fun hello_from_vectors_parses() {
        val hello = Handshake.parse(Vectors.frame("hello").s("payload_utf8"))
        assertEquals(Handshake.Hello(1, "000102030405060708090a0b0c0d0e0f"), hello)
    }

    @Test fun auth_json_equals_vector_payload() {
        val f = Vectors.frame("auth")
        val json = Handshake.toJson(Handshake.AuthReply(Vectors.str("phone_nonce"), Vectors.str("phone_proof")))
        assertEquals(f.s("payload_utf8"), json)
    }

    @Test fun auth_ok_from_vectors_parses_and_round_trips() {
        val f = Vectors.frame("auth_ok")
        val m = Handshake.parse(f.s("payload_utf8"))
        assertEquals(Handshake.AuthOk(Vectors.str("desktop_proof")), m)
        assertEquals(f.s("payload_utf8"), Handshake.toJson(m!!))
    }

    @Test fun hello_round_trips_to_vector_payload() {
        val f = Vectors.frame("hello")
        assertEquals(f.s("payload_utf8"), Handshake.toJson(Handshake.Hello(1, "000102030405060708090a0b0c0d0e0f")))
    }

    @Test fun handshake_rejects_garbage() {
        assertNull(Handshake.parse("nope"))
        assertNull(Handshake.parse("""{"t":"mystery"}"""))
        assertNull(Handshake.parse("""{"t":"hello","v":1}"""))
        assertNull(Handshake.parse("""{"type":"ping","t":1}"""))
    }
}
