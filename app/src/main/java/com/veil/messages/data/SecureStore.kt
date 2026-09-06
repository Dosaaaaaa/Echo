package com.veil.messages.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File
import java.util.Base64

/**
 * AES-256 encrypted-at-rest storage, in two shapes.
 *
 * [getString] and friends are a key/value store for the small things — the passcode hash,
 * pins, drafts, quick replies, the one-time setup flags — where rewriting the whole value on
 * every change costs nothing. The master key lives in the Android Keystore (hardware-backed
 * where available) and never leaves the device.
 *
 * [records] is the archive: a directory of independently encrypted files, one per
 * conversation, because the messages are the one thing here big enough that rewriting all of
 * them to record one arriving text is a real cost. See [RecordStore].
 *
 * ## Where the archive's key lives, and why that is the next session's problem
 *
 * The record key is 32 random bytes generated on first run and kept under [ARCHIVE_KEY] in
 * the preferences above — so it is encrypted by the Keystore master key, exactly as the
 * messages themselves were before they moved out into files. Nothing about the *strength* of
 * the archive changed here: the Keystore hands that master key to anything running as Echo's
 * uid, which is precisely the hole S07 exists to close.
 *
 * What did change is that closing it is now a re-wrap instead of a rewrite. When the key
 * becomes one derived from the passcode, S07 unwraps these 32 bytes and wraps them again
 * under the new key: the records themselves are never touched, so a re-key cannot half-finish
 * across an archive of thousands of messages. That was the largest risk in the plan and this
 * layout is what removes it.
 */
object SecureStore {

    private const val FILE = "veil_secure_store"
    private const val ARCHIVE_DIR = "archive"
    private const val ARCHIVE_KEY = "archive_key_v1"
    private const val ARCHIVE_NAME_SALT = "archive_name_salt_v1"

    private lateinit var prefs: SharedPreferences

    /**
     * The conversation archive. Available after [init], which every entry point into the app
     * calls — including each broadcast receiver, since those can run in a cold process.
     */
    lateinit var records: RecordStore
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val app = context.applicationContext
        val masterKey = MasterKey.Builder(app)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        prefs = EncryptedSharedPreferences.create(
            app,
            FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
        // Under no_backup rather than files: cloud backup and device transfer are already
        // switched off in the manifest and in data_extraction_rules.xml, and this is a third
        // place saying the same thing about the one directory it matters most for.
        records = RecordStore(
            dir = File(app.noBackupFilesDir, ARCHIVE_DIR),
            key = RecordStore.keyOf(secret(ARCHIVE_KEY) { RecordStore.newKey().encoded }),
            nameSalt = secret(ARCHIVE_NAME_SALT) { RecordStore.newNameSalt() }
        )
    }

    /** The bytes stored under [key], generating and saving them with [create] on first run. */
    private fun secret(key: String, create: () -> ByteArray): ByteArray {
        prefs.getString(key, null)
            ?.let { stored -> runCatching { Base64.getDecoder().decode(stored) }.getOrNull() }
            ?.let { return it }
        val fresh = create()
        // commit(), not apply(): the first record is encrypted with this the moment init()
        // returns, and a key that was still queued for writing when the process died would
        // leave a directory full of files nothing can open.
        prefs.edit().putString(key, Base64.getEncoder().encodeToString(fresh)).commit()
        return fresh
    }

    fun getString(key: String, default: String? = null): String? = prefs.getString(key, default)
    fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun contains(key: String): Boolean = prefs.contains(key)
    fun remove(key: String) = prefs.edit().remove(key).apply()
}
