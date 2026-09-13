package com.veil.messages.data

import android.content.SharedPreferences

/**
 * The small key/value half of [SecureStore], behind an interface, because for one release
 * there are two of them: the [RecordStore]-backed one Echo now writes, and the
 * `EncryptedSharedPreferences` one every install before S08 is still holding.
 *
 * Values are strings. Everything in here is small — the wrapped archive key, the spool's
 * keypair, contacts, pins, drafts, quick replies, the lock throttle, the setup flags — and the
 * archive itself lives in [SecureStore.records], which is a different shape for a different
 * reason (see the note on [RecordStore]).
 */
internal interface Prefs {
    fun get(key: String): String?
    fun contains(key: String): Boolean
    /** True when the value has reached the disk. */
    fun put(key: String, value: String): Boolean
    /** True when the removal has reached the disk. */
    fun remove(key: String): Boolean
}

/**
 * The store Echo writes from S08 onwards: one encrypted file per key, under a data key the
 * Android Keystore wraps ([DeviceKey]).
 *
 * Every write is durable — written to a temporary file, flushed, then renamed over the old
 * one — where `SharedPreferences.apply()` was a queued write that a dying process could lose.
 * S07 had to add `putStringNow` for the two values where that mattered; here it is the only
 * behaviour, and the cost is an `fsync` of a few hundred bytes on a store that is written when
 * someone leaves a thread with a draft in it or pins a conversation.
 *
 * Reads are not cached, deliberately. `ArchiveKey.protect` writes the wrapped key and then
 * reads it back to prove it opens before deleting the only other copy; served out of memory
 * that check proves nothing about the disk, which is the thing that has to be right.
 */
internal class RecordPrefs(private val records: RecordStore) : Prefs {
    override fun get(key: String): String? = records.read(key)?.toString(Charsets.UTF_8)
    override fun contains(key: String): Boolean = records.read(key) != null
    override fun put(key: String, value: String): Boolean =
        runCatching { records.write(key, value.toByteArray(Charsets.UTF_8)) }.isSuccess
    override fun remove(key: String): Boolean = runCatching { records.delete(key) }.isSuccess
}

/**
 * `androidx.security`'s `EncryptedSharedPreferences`, which is what every Echo install before
 * S08 stores its preferences in.
 *
 * This is the only thing left in the app that touches an unmaintained alpha library, and it is
 * read-only in practice: [PrefsMigration] copies the contents into a [RecordPrefs] at the first
 * launch after upgrading and this stops being used. It still implements the writes, because a
 * migration that could not complete leaves Echo running on the old store — working exactly as
 * it did yesterday — rather than refusing to start.
 */
internal class LegacyPrefs(private val prefs: SharedPreferences) : Prefs {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun contains(key: String): Boolean = prefs.contains(key)
    override fun put(key: String, value: String): Boolean = prefs.edit().putString(key, value).commit()
    override fun remove(key: String): Boolean = prefs.edit().remove(key).commit()

    /** Everything in the store, or null if it cannot be read. See [PrefsMigration.run]. */
    fun all(): Map<String, String>? = runCatching {
        prefs.all.mapNotNull { (key, value) -> (value as? String)?.let { key to it } }.toMap()
    }.getOrNull()
}

/**
 * Moving the preferences out of `androidx.security:security-crypto` and into Echo's own
 * [RecordStore].
 *
 * ## Why this is worth a migration at all
 *
 * `security-crypto` never left alpha, has not been maintained for years, and is now formally
 * deprecated. When `PLAN.md` wrote this session down it said "the whole archive lives in it" —
 * S06 and S07 have since moved the archive out into [SecureStore.records] and put it behind the
 * passcode, so what is left here is the small stuff. But the small stuff includes
 * `archive_key_wrapped_v1`, and that is the 32 bytes without which none of the messages open.
 * Nothing that load-bearing should sit in a library nobody is fixing.
 *
 * The replacement is not new code: it is the record store the archive has used since S06, with
 * a different key. One encrypted-storage format in the app instead of two, and the one that
 * stays is the one with the tests.
 *
 * ## The order, which is the same rule as S06 and S07
 *
 * **The single copy of something is never deleted until a second, readable copy has been
 * proved to exist.**
 *
 *  1. Write every legacy entry into the record store. An interrupted attempt leaves a partial
 *     directory, but the marker is not set, so the next launch starts over from the old store —
 *     which is still there, and is still the one Echo is reading and writing meanwhile.
 *  2. Re-open the directory *from disk*, through a fresh Keystore unwrap of the data key, and
 *     check every value came back. Reusing the open store would prove only that this process
 *     can still remember what it just wrote.
 *  3. Only then set the marker, and only then delete the old file.
 *
 * A failure anywhere returns false, and Echo carries on with `EncryptedSharedPreferences`
 * exactly as it did the day before. That is also the answer to the one part of this that cannot
 * be defended against — `getAll()` throwing on a damaged entry and taking the whole store with
 * it: nothing is lost, the migration simply does not happen, and the retry is the next launch.
 *
 * ## Every entry is written, every time
 *
 * A resumed attempt overwrites what the last one managed rather than skipping it. That sounds
 * wasteful and is not: the whole store is a handful of small files, and the alternative makes
 * step 2 unable to say anything. If a key already present were left alone, the check would have
 * to accept whatever value happened to be there, and "the new store holds exactly what the old
 * one did" would stop being what is proved before the old one is deleted.
 *
 * Overwriting can never undo a real write, because until this returns true Echo is still
 * reading and writing the *legacy* store — the only thing that can have put a record here is
 * an earlier attempt at this same copy.
 */
internal object PrefsMigration {

    /** Set once the record store holds everything the old one did. Lives in the record store. */
    internal const val MARKER = "prefs_schema"
    private const val RECORDS = "records_v1"

    /** Whether the record store is the authoritative preferences store on this install. */
    fun isDone(target: RecordStore): Boolean =
        target.read(MARKER)?.toString(Charsets.UTF_8) == RECORDS

    /** Marks a store authoritative with nothing to carry into it — a fresh install. */
    fun markDone(target: RecordStore): Boolean =
        runCatching { target.write(MARKER, RECORDS.toByteArray(Charsets.UTF_8)) }.isSuccess

    /**
     * Copies [carried] into [target] and proves it landed. True means the old store can go.
     *
     * [reopen] hands back a *fresh* view of the same directory — a new [RecordStore] over a
     * data key unwrapped again from the Keystore — which is what makes step 2 above a check on
     * the disk rather than on this process's memory. Returning null from it fails the
     * migration, since being unable to re-open the store is exactly the state in which the old
     * one must not be deleted.
     */
    fun run(carried: Map<String, String>, target: RecordStore, reopen: () -> RecordStore?): Boolean {
        // No Echo build has ever written a preference under this name, and if one somehow had,
        // copying it across would put the marker in the store before the copy was proved — and
        // then be overwritten by the marker anyway, losing the value in silence. Refusing is
        // the only outcome here that cannot cost anything.
        if (carried.containsKey(MARKER)) return false

        val written = runCatching {
            for ((key, value) in carried) target.write(key, value.toByteArray(Charsets.UTF_8))
        }.isSuccess
        if (!written) return false

        val proof = reopen() ?: return false
        for ((key, value) in carried) {
            if (proof.read(key)?.toString(Charsets.UTF_8) != value) return false
        }

        return markDone(target)
    }
}
