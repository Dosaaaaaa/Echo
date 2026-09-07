package com.veil.messages.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File

/**
 * AES-256 encrypted-at-rest storage, in three shapes.
 *
 * [getString] and friends are a key/value store for the small things — pins, drafts, quick
 * replies, contacts, the one-time setup flags — where rewriting the whole value on every
 * change costs nothing. The master key lives in the Android Keystore (hardware-backed where
 * available) and never leaves the device.
 *
 * [records] is the archive: a directory of independently encrypted files, one per
 * conversation, because the messages are the one thing here big enough that rewriting all of
 * them to record one arriving text is a real cost. See [RecordStore].
 *
 * [spool] is where an arriving text goes while the archive is locked. See [Spool].
 *
 * ## What the passcode covers, and what it does not
 *
 * Since S07 the archive's key is wrapped by the passcode ([ArchiveKey]) and exists in memory
 * only while Echo is unlocked. The messages are therefore behind the PIN in the way people
 * assume a PIN works — a rooted device can read the wrapped key and must then guess six digits
 * against PBKDF2, where before the Keystore simply handed the archive over.
 *
 * **The preferences above are still Keystore-only.** Contacts, pins, drafts and quick replies
 * are not covered by the passcode; they cannot be read off a copied data directory, because the
 * Keystore master key is not in it, but root on the running phone can still open them. That is
 * a smaller store and a smaller loss than the archive, and moving it behind the passcode means
 * deciding what a locked Echo does when a receiver needs a contact name — which is a session of
 * its own. It is written down in `PLAN.md` rather than left to be discovered.
 */
object SecureStore {

    private const val FILE = "veil_secure_store"
    private const val ARCHIVE_DIR = "archive"
    private const val SPOOL_DIR = "spool"

    private lateinit var prefs: SharedPreferences

    /**
     * The conversation archive. Available after [init], which every entry point into the app
     * calls — including each broadcast receiver, since those can run in a cold process. It
     * reads as empty and refuses writes while the app is locked; [spool] is where a write
     * goes then.
     */
    lateinit var records: RecordStore
        private set

    /** Arrivals and shade actions from while the archive was locked, waiting for an unlock. */
    lateinit var spool: Spool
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
        // Both under no_backup rather than files: cloud backup and device transfer are already
        // switched off in the manifest and in data_extraction_rules.xml, and this is a third
        // place saying the same thing about the two directories it matters most for.
        records = RecordStore(File(app.noBackupFilesDir, ARCHIVE_DIR), ArchiveKey::keys)
        spool = Spool(File(app.noBackupFilesDir, SPOOL_DIR))
        // An install with no passcode in front of the archive is one that has none yet, or one
        // from before S07: it opens here exactly as it always did. Setting a passcode is what
        // closes it — see ArchiveKey.protect.
        ArchiveKey.openIfUnprotected()
        // The spool's keypair has to exist before the first text arrives with the phone
        // locked, and its private half can only be written while the archive is open — which,
        // on an install upgrading into S07, is right now and not again until a passcode is
        // entered. Cheap and idempotent once it is there.
        SpoolKeys.ensure()
    }

    fun getString(key: String, default: String? = null): String? = prefs.getString(key, default)
    fun putString(key: String, value: String) = prefs.edit().putString(key, value).apply()
    fun contains(key: String): Boolean = prefs.contains(key)
    fun remove(key: String) = prefs.edit().remove(key).apply()

    /**
     * A write that has reached the file before it returns, and says whether it did.
     *
     * For the handful of values where the next thing to happen deletes the only other copy —
     * the wrapped archive key, the spool's keypair. A write still queued in [putString]'s
     * background flush when the process died would leave a phone whose messages nothing opens.
     */
    fun putStringNow(key: String, value: String): Boolean = prefs.edit().putString(key, value).commit()

    /**
     * A removal that has reached the file before it returns.
     *
     * For the entries whose whole point is to stop existing — the Keystore-held archive key
     * once the passcode holds it, and the passcode hash once the wrapped key is the verifier.
     * A queued [remove] that never flushed would leave exactly the thing that was meant to be
     * deleted, silently, and nothing later would notice.
     */
    fun removeNow(key: String): Boolean = prefs.edit().remove(key).commit()
}
