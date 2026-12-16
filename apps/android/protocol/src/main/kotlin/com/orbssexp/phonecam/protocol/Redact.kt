package com.orbssexp.phonecam.protocol

/** Strips pairing secrets from log lines: any 64-hex run and any `k=` value become `***`. */
object Redact {
    private val HEX_KEY = Regex("[0-9a-fA-F]{64,}")
    private val K_PARAM = Regex("""(?<![A-Za-z0-9_])k=[^&\s#]*""")

    fun line(s: String): String = K_PARAM.replace(HEX_KEY.replace(s, "***"), "k=***")
}
