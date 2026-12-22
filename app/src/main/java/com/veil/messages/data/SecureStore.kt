package com.veil.messages.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import java.io.File

/**
 * AES-256 encrypted-at-rest storage, in three shapes.
 *
 * [getString] and friends are a key/value store for the small things — pins, drafts, quick
 * replies, contacts, the one-time setup flags, the wrapped archive key — where rewriting the
 * whole value on every change costs nothing. Since S08 it is one encrypted file per key under a
 * data key the Android Keystore wraps ([DeviceKey], [RecordPrefs]); before that it was
 * `androidx.security`'s `EncryptedSharedPreferences`, and [openPrefs] is what carries an
 * install across.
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
 * its own. It is written down in `PLAN.md` rather than left to be discovered. S08 changed which
 * code holds that boundary, not where the boundary is.
 */
object SecureStore {

    private const val FILE = "veil_secure_store"
    private const val ARCHIVE_DIR = "archive"
    private const val SPOOL_DIR = "spool"
    private const val TRASH_DIR = "trash"
    private const val PREFS_DIR = "prefs"

    private lateinit var prefs: Prefs

    /**
     * The conversation archive. Available after [init], which every entry point into the app
     * calls — including each broadcast receiver, since those can run in a cold process. It
     * reads as empty and refuses writes while the app is locked; [spool] is where a write
     * goes then.
     */
    lateinit var records: RecordStore
        private set

    /** What was deleted from [records] lately, under the same key. See [Trash]. */
    lateinit var trash: RecordStore
        private set

    /** Arrivals and shade actions from while the archive was locked, waiting for an unlock. */
    lateinit var spool: Spool
        private set

    /**
     * Synchronized because every broadcast receiver calls this defensively on a binder thread
     * and any of them can be the one that starts the process. The guard alone was enough while
     * this only opened a preferences file; since S08 the first call can be running a migration,
     * and two of those racing would be two attempts to write and then delete the same store.
     */
    @Synchronized
    fun init(context: Context) {
        if (::prefs.isInitialized) return
        val app = context.applicationContext
        prefs = openPrefs(app)
        // All under no_backup rather than files: cloud backup and device transfer are already
        // switched off in the manifest and in data_extraction_rules.xml, and this is a third
        // place saying the same thing about the directories it matters most for.
        records = RecordStore(File(app.noBackupFilesDir, ARCHIVE_DIR), ArchiveKey::keys)
        trash = RecordStore(File(app.noBackupFilesDir, TRASH_DIR), ArchiveKey::keys)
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

    fun getString(key: String, default: String? = null): String? = prefs.get(key) ?: default
    fun putString(key: String, value: String) { prefs.put(key, value) }
    fun contains(key: String): Boolean = prefs.contains(key)
    fun remove(key: String) { prefs.remove(key) }

    /**
     * A write that has reached the file before it returns, and says whether it did.
     *
     * For the handful of values where the next thing to happen deletes the only other copy —
     * the wrapped archive key, the spool's keypair. Since S08 every write is durable, so this
     * differs from [putString] only in reporting the failure rather than swallowing it; the
     * call sites that need the answer are the ones that read it back afterwards.
     */
    fun putStringNow(key: String, value: String): Boolean = prefs.put(key, value)

    /**
     * A removal that has reached the file before it returns.
     *
     * For the entries whose whole point is to stop existing — the Keystore-held archive key
     * once the passcode holds it, and the passcode hash once the wrapped key is the verifier.
     * A queued [remove] that never flushed would leave exactly the thing that was meant to be
     * deleted, silently, and nothing later would notice.
     */
    fun removeNow(key: String): Boolean = prefs.remove(key)

    // --- Which preferences store, and getting off the old one -----------------------------

    /**
     * Opens the key/value store, moving an install off `EncryptedSharedPreferences` the first
     * time it launches into S08. The order of the branches below is the whole of the safety
     * argument; [PrefsMigration] holds the rest of it.
     *
     * Throwing is reserved for the one state that must not be papered over: no readable
     * preferences key *and* no old store to fall back to. Carrying on there would present an
     * empty store to [ArchiveKey], which reads an absent `archive_key_wrapped_v1` as a phone
     * that has never had a passcode — and mints a fresh archive key over messages that were
     * perfectly readable a moment ago. A crash at launch is recoverable; that is not. It is
     * also what an unreadable store did before this session, when `EncryptedSharedPreferences`
     * threw out of `create()`.
     */
    private fun openPrefs(app: Context): Prefs {
        val dir = File(app.noBackupFilesDir, PREFS_DIR)
        val store = openRecordPrefs(dir)

        if (store != null && PrefsMigration.isDone(store)) {
            // A legacy file that outlived a successful migration — the delete below can fail
            // without the migration having failed. It is bytes nobody reads; drop it.
            if (legacyFile(app).exists()) app.deleteSharedPreferences(FILE)
            return RecordPrefs(store)
        }

        // No old file: a fresh install, or one whose migration completed and whose marker did
        // not. Either way there is nothing to carry, and nothing here ever loads the library.
        if (!legacyFile(app).exists()) {
            val fresh = store ?: unreadable()
            PrefsMigration.markDone(fresh)
            return RecordPrefs(fresh)
        }

        // An install from before S08. Until the copy below has been proved, the old store is
        // the one holding everything — so it is what every uncertain path returns.
        val legacy = LegacyPrefs(runCatching { openLegacy(app) }.getOrNull() ?: unreadable())
        if (store == null) return legacy

        val carried = legacy.all() ?: return legacy
        if (!PrefsMigration.run(carried, store) { openRecordPrefs(dir) }) return legacy

        app.deleteSharedPreferences(FILE)
        // The `_androidx_security_master_key_` Keystore entry is left where it is. It unwrapped
        // the keysets that lived inside the file just deleted, so it now opens nothing at all,
        // and deleting a Keystore alias is not a thing to do on the strength of a hunch.
        return RecordPrefs(store)
    }

    /**
     * Puts the preferences back in `EncryptedSharedPreferences`, so that the next launch runs
     * the S08 migration for real. Returns how many entries went back, or null if the old store
     * could not be written — in which case nothing changed.
     *
     * Internal only so the debug rig can reach it, the same arrangement `MessageStore`'s legacy
     * keys have. The migration is the risky half of moving off the library and it is the half a
     * unit test can only half-answer: `PrefsMigrationTest` proves the copy is faithful, but not
     * that it happens on a phone, against a store someone has been using, with the wrapped
     * archive key inside it. Without this, seeing it run means having been on yesterday's build,
     * which is one chance per install.
     *
     * Same order as everything else here: write the old store, read it back, and only then
     * clear the new one. The live [prefs] is switched over too, so the running app carries on
     * reading the store it will migrate from rather than an empty one.
     */
    internal fun demotePreferences(app: Context): Int? {
        val dir = File(app.noBackupFilesDir, PREFS_DIR)
        val store = openRecordPrefs(dir) ?: return null
        val current = store.readAll().records
            .filterKeys { it != PrefsMigration.MARKER }
            .mapValues { (_, bytes) -> bytes.toString(Charsets.UTF_8) }

        val legacy = LegacyPrefs(runCatching { openLegacy(app) }.getOrNull() ?: return null)
        current.forEach { (key, value) -> if (!legacy.put(key, value)) return null }
        if (current.any { (key, value) -> legacy.get(key) != value }) return null

        store.clear()
        prefs = legacy
        return current.size
    }

    /**
     * Neither store can be read. Echo does not start.
     *
     * This is deliberate and it is the safe half of the choice. Carrying on would hand
     * [ArchiveKey] an empty store, and an absent `archive_key_wrapped_v1` reads there as a phone
     * that has never had a passcode — so the very next thing Echo would do is mint a fresh
     * archive key over messages that were perfectly readable a moment ago. A launch that fails
     * is recoverable; that is not. It is also what happened before this session, when
     * `EncryptedSharedPreferences.create` threw.
     */
    private fun unreadable(): Nothing =
        throw IllegalStateException("Echo cannot open its preferences: no readable key")

    private fun openRecordPrefs(dir: File): RecordStore? =
        DeviceKey.load(dir)?.let { RecordStore(dir, it, ByteArray(0)) }

    private fun legacyFile(app: Context) = File(app.dataDir, "shared_prefs/$FILE.xml")

    private fun openLegacy(app: Context) = EncryptedSharedPreferences.create(
        app,
        FILE,
        MasterKey.Builder(app).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
}
