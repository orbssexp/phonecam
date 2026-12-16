package com.orbssexp.phonecam

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

@Suppress("DEPRECATION")
/** Keeps the pairing secret `k` encrypted at rest. Never log or display the value. */
class PairingStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val app = context.applicationContext
        val master = MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            app,
            FILE,
            master,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    fun save(k: ByteArray) {
        prefs.edit().putString(KEY, k.joinToString("") { "%02x".format(it) }).apply()
    }

    fun load(): ByteArray? {
        val hex = prefs.getString(KEY, null) ?: return null
        if (hex.length != 64) return null
        return try {
            ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        } catch (e: NumberFormatException) {
            null
        }
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val FILE = "phonecam_pairing"
        const val KEY = "k"
    }
}
