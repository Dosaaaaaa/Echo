package com.veil.vault.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * AES-256 encrypted-at-rest key/value storage. Backs the entire address book and
 * the app-lock PIN. The master key lives in the Android Keystore (hardware-backed
 * where available) and never leaves the device. Nothing here is ever synced or
 * backed up (see the manifest's data-extraction rules).
 */
object SecureStore {

    private const val FILE = "vault_secure_store"
    private lateinit var prefs: SharedPreferences

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        prefs = EncryptedSharedPreferences.create(
            context.applicationContext,
            FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun getString(key: String, default: String? = null): String? = prefs.getString(key, default)
    fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun contains(key: String): Boolean = prefs.contains(key)
    fun remove(key: String) = prefs.edit().remove(key).apply()

    /** Wipes everything in the encrypted store (used by "delete all data"). */
    fun clear() = prefs.edit().clear().apply()
}
