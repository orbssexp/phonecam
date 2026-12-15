package com.orbssexp.phonecam.protocol

import com.orbssexp.phonecam.protocol.Vectors.hex
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AuthTest {
    private val k = Vectors.k
    private val pc = Vectors.str("pc_nonce")
    private val phone = Vectors.str("phone_nonce")
    private val hex64 = Vectors.str("k_hex")

    @Test fun service_id_matches_vector() {
        assertEquals(Vectors.str("service_id"), Auth.serviceId(k))
    }

    @Test fun phone_proof_matches_vector() {
        assertEquals(Vectors.str("phone_proof"), Auth.phoneProof(k, pc, phone))
    }

    @Test fun desktop_proof_matches_vector() {
        assertEquals(Vectors.str("desktop_proof"), Auth.desktopProof(k, phone, pc))
    }

    @Test fun verify_desktop_proof_accepts_vector_and_rejects_tampering() {
        val good = Vectors.str("desktop_proof")
        assertTrue(Auth.verifyDesktopProof(k, phone, pc, good))
        val bad = (if (good[0] == '0') "1" else "0") + good.substring(1)
        assertFalse(Auth.verifyDesktopProof(k, phone, pc, bad))
        assertFalse(Auth.verifyDesktopProof(k, phone, pc, good.dropLast(2)))
        assertFalse(Auth.verifyDesktopProof(k, phone, pc, ""))
        assertFalse(Auth.verifyDesktopProof(k, pc, phone, good))
    }

    @Test fun new_nonce_is_32_lowercase_hex_and_differs() {
        val a = Auth.newNonce()
        val b = Auth.newNonce()
        assertTrue(Regex("[0-9a-f]{32}").matches(a))
        assertNotEquals(a, b)
    }

    @Test fun parse_pairing_link_accepts_full_link() {
        val link = "https://phonecam.example/p/index.html#room=abc123&relay=wss%3A%2F%2Fr.example&k=$hex64"
        assertArrayEquals(hex(hex64), Auth.parsePairingLink(link))
    }

    @Test fun parse_pairing_link_accepts_bare_fragment_and_k() {
        assertArrayEquals(hex(hex64), Auth.parsePairingLink("k=$hex64"))
        assertArrayEquals(hex(hex64), Auth.parsePairingLink("#room=x&k=$hex64"))
        assertArrayEquals(hex(hex64), Auth.parsePairingLink("  k=$hex64\n"))
    }

    @Test fun parse_pairing_link_rejects_malformed() {
        assertNull(Auth.parsePairingLink("k=" + hex64.dropLast(1)))
        assertNull(Auth.parsePairingLink("k=${hex64}0"))
        assertNull(Auth.parsePairingLink("k=" + "z".repeat(64)))
        assertNull(Auth.parsePairingLink("https://x.example/#room=abc"))
        assertNull(Auth.parsePairingLink(""))
    }
}
