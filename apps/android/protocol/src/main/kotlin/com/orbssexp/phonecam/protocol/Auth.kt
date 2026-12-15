package com.orbssexp.phonecam.protocol

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class ProtocolError(message: String) : Exception(message)

object Auth {
    private const val ID_PREFIX = "phonecam-id-v1"
    private const val PHONE_LABEL = "phonecam-native-v1|phone|"
    private const val DESKTOP_LABEL = "phonecam-native-v1|desktop|"
    private val KEY_HEX = Regex("[0-9a-fA-F]{64}")

    /** First 16 hex chars of SHA-256("phonecam-id-v1" || k). */
    fun serviceId(k: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(ID_PREFIX.toByteArray(Charsets.UTF_8))
        md.update(k)
        return toHex(md.digest()).substring(0, 16)
    }

    fun newNonce(random: SecureRandom = SecureRandom()): String {
        val b = ByteArray(16)
        random.nextBytes(b)
        return toHex(b)
    }

    fun phoneProof(k: ByteArray, pcNonce: String, phoneNonce: String): String =
        hmacHex(k, PHONE_LABEL + pcNonce + phoneNonce)

    fun desktopProof(k: ByteArray, phoneNonce: String, pcNonce: String): String =
        hmacHex(k, DESKTOP_LABEL + phoneNonce + pcNonce)

    fun verifyDesktopProof(k: ByteArray, phoneNonce: String, pcNonce: String, candidate: String): Boolean {
        val expected = desktopProof(k, phoneNonce, pcNonce).toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(expected, candidate.toByteArray(Charsets.UTF_8))
    }

    /** Extracts k=<64 hex> from a pairing link (`...#room=..&k=..`) or a bare fragment/`k=...`; null if malformed. */
    fun parsePairingLink(text: String): ByteArray? {
        val trimmed = text.trim()
        val fragment = trimmed.substringAfter('#', trimmed)
        val value = fragment.split('&')
            .firstOrNull { it.startsWith("k=") }
            ?.substring(2) ?: return null
        if (!KEY_HEX.matches(value)) return null
        return ByteArray(32) { value.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun hmacHex(k: ByteArray, message: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(k, "HmacSHA256"))
        return toHex(mac.doFinal(message.toByteArray(Charsets.UTF_8)))
    }

    private fun toHex(b: ByteArray): String {
        val sb = StringBuilder(b.size * 2)
        for (x in b) {
            val v = x.toInt() and 0xff
            sb.append("0123456789abcdef"[v ushr 4]).append("0123456789abcdef"[v and 0xf])
        }
        return sb.toString()
    }
}
