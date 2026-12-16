package com.orbssexp.phonecam.protocol

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class RedactTest {
    private val hex64 = "0123456789abcdef".repeat(4)

    @Test
    fun sixtyFourHexIsRedacted() {
        val out = Redact.line("key is $hex64 ok")
        assertEquals("key is *** ok", out)
    }

    @Test
    fun uppercaseHexIsRedacted() {
        assertFalse(Redact.line(hex64.uppercase()).contains("ABCDEF"))
    }

    @Test
    fun kValueInUrlIsRedacted() {
        val out = Redact.line("https://x.example/p#room=abc&k=SECRETVALUE&z=1")
        assertEquals("https://x.example/p#room=abc&k=***&z=1", out)
    }

    @Test
    fun kValueAtStartIsRedacted() {
        assertEquals("k=***", Redact.line("k=whatever"))
    }

    @Test
    fun kValueStopsAtWhitespace() {
        assertEquals("pair k=*** done", Redact.line("pair k=abc123 done"))
    }

    @Test
    fun normalLinesAreUnchanged() {
        val s = "[native] live 1920x1080 fps=30 id=0123456789abcdef"
        assertEquals(s, Redact.line(s))
        assertEquals("task=work ok", Redact.line("task=work ok"))
    }
}
