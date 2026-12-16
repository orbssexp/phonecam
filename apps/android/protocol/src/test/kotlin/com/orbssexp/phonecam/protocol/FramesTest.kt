package com.orbssexp.phonecam.protocol

import com.orbssexp.phonecam.protocol.Vectors.b
import com.orbssexp.phonecam.protocol.Vectors.hex
import com.orbssexp.phonecam.protocol.Vectors.i
import com.orbssexp.phonecam.protocol.Vectors.l
import com.orbssexp.phonecam.protocol.Vectors.s
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class FramesTest {
    private fun header(n: Int) =
        byteArrayOf((n ushr 24).toByte(), (n ushr 16).toByte(), (n ushr 8).toByte(), n.toByte(), 1)

    @Test fun control_frames_match_vectors() {
        for (name in listOf("hello", "auth", "auth_ok")) {
            val f = Vectors.frame(name)
            val got = Frames.encode(Frames.TYPE_CONTROL, f.s("payload_utf8").toByteArray(Charsets.UTF_8))
            assertEquals(f.s("frame_hex"), Vectors.toHex(got), name)
        }
    }

    @Test fun video_frames_match_vectors() {
        for (name in listOf("video_key", "video_delta")) {
            val f = Vectors.frame(name)
            val payload = Frames.videoPayload(f.l("pts_us"), f.b("keyframe"), f.i("rot"), hex(f.s("annexb_hex")))
            assertEquals(f.s("frame_hex"), Vectors.toHex(Frames.encode(Frames.TYPE_VIDEO, payload)), name)
        }
    }

    @Test fun decoder_parses_every_vector_frame() {
        for (f in Vectors.frames) {
            val d = Frames.Decoder()
            val bytes = hex(f.s("frame_hex"))
            d.feed(bytes, bytes.size)
            val fr = d.next()
            assertNotNull(fr)
            assertEquals(f.i("type"), fr!!.type)
            assertNull(d.next())
        }
    }

    @Test fun decoder_handles_any_split_point() {
        val a = hex(Vectors.frame("auth").s("frame_hex"))
        val v = hex(Vectors.frame("video_key").s("frame_hex"))
        val all = a + v
        for (split in 0..all.size) {
            val d = Frames.Decoder()
            val out = mutableListOf<Frames.Frame>()
            d.feed(all.copyOfRange(0, split), split)
            while (true) out += d.next() ?: break
            d.feed(all.copyOfRange(split, all.size), all.size - split)
            while (true) out += d.next() ?: break
            assertEquals(2, out.size, "split=$split")
            assertEquals(Frames.TYPE_CONTROL, out[0].type)
            assertEquals(Frames.TYPE_VIDEO, out[1].type)
        }
    }

    @Test fun decoder_handles_one_byte_chunks() {
        val all = hex(Vectors.frame("video_delta").s("frame_hex"))
        val d = Frames.Decoder()
        var got: Frames.Frame? = null
        for (byte in all) {
            d.feed(byteArrayOf(byte), 1)
            got = got ?: d.next()
        }
        assertNotNull(got)
        assertEquals(Frames.TYPE_VIDEO, got!!.type)
    }

    @Test fun decoder_returns_two_frames_from_one_chunk() {
        val all = hex(Vectors.frame("hello").s("frame_hex")) + hex(Vectors.frame("auth_ok").s("frame_hex"))
        val d = Frames.Decoder()
        d.feed(all, all.size)
        val f1 = d.next()!!
        val f2 = d.next()!!
        assertNull(d.next())
        assertArrayEquals(Vectors.frame("hello").s("payload_utf8").toByteArray(), f1.payload)
        assertArrayEquals(Vectors.frame("auth_ok").s("payload_utf8").toByteArray(), f2.payload)
    }

    @Test fun decoder_respects_len_argument() {
        val a = hex(Vectors.frame("hello").s("frame_hex"))
        val d = Frames.Decoder()
        d.feed(a + ByteArray(10) { 9 }, a.size)
        assertNotNull(d.next())
        assertNull(d.next())
    }

    @Test fun decoder_rejects_length_zero() {
        val d = Frames.Decoder()
        d.feed(header(0), 5)
        assertThrows(ProtocolError::class.java) { d.next() }
    }

    @Test fun decoder_rejects_oversize() {
        val d = Frames.Decoder()
        d.feed(header(Frames.MAX_FRAME + 1), 5)
        assertThrows(ProtocolError::class.java) { d.next() }
    }

    @Test fun decoder_accepts_exactly_max_frame_header() {
        val d = Frames.Decoder()
        d.feed(header(Frames.MAX_FRAME), 5)
        assertNull(d.next())
    }
}
