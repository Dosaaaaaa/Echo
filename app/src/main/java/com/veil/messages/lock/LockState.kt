package com.veil.messages.lock

import com.veil.messages.data.ArchiveKey
import com.veil.messages.data.Hkdf
import com.veil.messages.data.MessageStore
import com.veil.messages.data.SecureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The "locker". Gates the app behind a PIN (and optional biometrics) — and, since S07, gates
 * the messages themselves.
 *
 * ## The passcode is the key now, not a gate in front of it
 *
 * It used to be that the PIN decided whether the *screen* opened. The archive was encrypted
 * under a key the Keystore handed to anything running as Echo's uid, so the PIN never entered
 * the derivation and its hash sat inside the store that key already opened. Now the passcode
 * derives a key-encryption key that unwraps the archive's data key ([ArchiveKey]), and that
 * data key exists in memory only between an unlock and the next lock.
 *
 * One PBKDF2 derivation per unlock produces a 256-bit master, and [Hkdf] expands it into the
 * key-encryption key. The master is never stored in any form.
 *
 * ## There is no stored passcode hash once the archive is protected
 *
 * The wrapped key *is* the verifier: AES-GCM authenticates, so a passcode either unwraps the
 * archive or does not. Keeping a hash beside it would be keeping a second offline target for
 * the same six digits — the argument `Backup` already makes for never exporting the PIN hash —
 * and would introduce the one state this design must not have, where the passcode that opens
 * the screen and the passcode that opens the messages disagree. [setPin] deletes the hash the
 * moment the wrapped key is written and proved.
 *
 * That also answers a sharp edge pinned in `LockStateTest` before this session: a damaged hash
 * used to mean either a crash loop on the passcode screen or being told the right passcode was
 * wrong, forever. On a protected install there is no hash left to damage. On one that has not
 * migrated yet, [fromHex] now returns null rather than throwing or silently decoding a
 * half-byte, and an unreadable hash is reported as a damaged locker instead of a wrong guess.
 *
 * Two older protections are unchanged: a configurable **auto-lock timeout**, and **attempt
 * throttling** with an escalating cooldown that survives a restart.
 */
object LockState {

    private const val HASH_KEY = "lock_pin_hash"
    private const val SALT_KEY = "lock_pin_salt"
    private const val KDF_KEY = "lock_pin_kdf"      // absent = legacy single-round SHA-256
    private const val TIMEOUT_KEY = "lock_timeout_ms"
    private const val ATTEMPTS_KEY = "lock_attempts"
    private const val LOCKOUT_UNTIL_KEY = "lock_lockout_until"

    private const val KDF_PBKDF2_V1 = "pbkdf2_v1"
    private const val PBKDF2_ITERATIONS = 210_000
    private const val PBKDF2_KEY_BITS = 256
    private const val SALT_BYTES = 16

    /** Separates the key-encryption key from the master, so neither can be derived from the other. */
    private const val KEK_INFO = "echo-archive-kek:v1"

    /** Wrong guesses allowed before the cooldown begins. */
    const val FREE_ATTEMPTS = 5

    private val _locked = MutableStateFlow(true)
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    /** Epoch millis until which passcode entry is blocked (0 = not locked out). */
    private val _lockoutUntil = MutableStateFlow(0L)
    val lockoutUntil: StateFlow<Long> = _lockoutUntil.asStateFlow()

    /** Consecutive failed attempts so far. */
    private val _attempts = MutableStateFlow(0)
    val attempts: StateFlow<Int> = _attempts.asStateFlow()

    /**
     * Set when the passcode cannot be checked at all, rather than checked and refused.
     *
     * The one way left in is a stored salt or hash that is not readable hex on an install that
     * predates S07 — where the passcode still has something to compare against. Saying "wrong
     * passcode" to someone typing the right one forever is the failure this exists to stop
     * being silent.
     */
    private val _damaged = MutableStateFlow(false)
    val damaged: StateFlow<Boolean> = _damaged.asStateFlow()

    /**
     * True while a passcode or a fingerprint is being checked and the archive read, which on a
     * long history is seconds. Here rather than on the lock screen, because the screen can be
     * recreated half way through and must come back knowing.
     */
    private val _opening = MutableStateFlow(false)
    val opening: StateFlow<Boolean> = _opening.asStateFlow()

    /** One way in at a time. [lock] never waits for it. */
    private val entry = Any()

    /** Makes "locked" and "the archive is closed" change together. */
    private val gate = Any()

    private inline fun <T> opening(work: () -> T): T = synchronized(entry) {
        _opening.value = true
        try { work() } finally { _opening.value = false }
    }

    private var backgroundedAt = 0L

    /**
     * While set in the future, auto-lock is suppressed. Used to wrap *intentional* in-app
     * excursions that briefly background the process — the system contact reader, the
     * permission dialogs, the default-SMS chooser — so returning from them doesn't slam the
     * user back to the passcode screen. Capped in time so a crashed flow can't disable the lock.
     */
    private var trustedUntil = 0L

    /** Call right before launching a trusted system dialog/activity from inside the app. */
    fun beginTrustedExcursion() { trustedUntil = System.currentTimeMillis() + 120_000L }

    private fun inTrustedExcursion(): Boolean = System.currentTimeMillis() < trustedUntil

    fun hasPin(): Boolean = SecureStore.contains(HASH_KEY) || ArchiveKey.isProtected()

    /**
     * Locks the app and closes the archive.
     *
     * Both halves matter and they are deliberately the same call: the key going away is what
     * protects the disk, and dropping the decrypted conversations is what protects the process.
     * A phone that showed the passcode screen while holding eight thousand readable messages in
     * its heap would be doing the older, weaker thing under a new name.
     */
    fun lock() {
        synchronized(gate) {
            _locked.value = true
            MessageStore.onLocked()
        }
    }

    /**
     * Reads the archive, whose key has just been opened, and then shows the app. In that order:
     * the other way round is an inbox saying "No messages yet" for as long as the reading takes.
     *
     * Echo can be locked again while this is running. The lock wins, whichever finishes last.
     */
    private fun unlock() {
        val read = MessageStore.onUnlocked()
        synchronized(gate) { if (read && ArchiveKey.isOpen) _locked.value = false }
    }

    /**
     * Opens the app with something other than a passcode. [openKey] opens the archive's key and
     * says whether it did. Call off the main thread, like [verifyPin].
     */
    fun unlockWith(openKey: () -> Boolean): Boolean = opening {
        openKey().also { if (it) unlock() }
    }

    /** Reloads throttle state from storage. Call once after [SecureStore] is ready. */
    fun refreshSecurity() {
        val stored = SecureStore.getString(LOCKOUT_UNTIL_KEY)?.toLongOrNull() ?: 0L
        _lockoutUntil.value = clampLockout(stored, System.currentTimeMillis())
        _attempts.value = SecureStore.getString(ATTEMPTS_KEY)?.toIntOrNull() ?: 0
        // A hash left behind by a migration whose deletions did not survive the process. It
        // is read by nothing once the archive is protected, and it is a second offline target
        // for the same six digits — so it is cleared here rather than left to sit.
        if (ArchiveKey.isProtected()) dropStoredHash()
    }

    /**
     * Removes the stored passcode hash. Committed rather than queued: the point of it is to
     * stop existing, and a write that never flushed would leave exactly what was deleted.
     */
    private fun dropStoredHash() {
        if (SecureStore.contains(HASH_KEY)) SecureStore.removeNow(HASH_KEY)
        if (SecureStore.contains(SALT_KEY)) SecureStore.removeNow(SALT_KEY)
        if (SecureStore.contains(KDF_KEY)) SecureStore.removeNow(KDF_KEY)
    }

    /**
     * A stored lockout deadline, bounded to something the app could actually have written.
     *
     * A deadline can never legitimately sit more than the longest cooldown in the future, so
     * anything beyond that means the wall clock moved — either the user rolled it back to
     * escape a cooldown, or forward, leaving a deadline decades away that would lock them out
     * of their own messages permanently. Both are answered by capping it.
     */
    internal fun clampLockout(stored: Long, now: Long): Long = minOf(stored, now + MAX_COOLDOWN_MS)

    // --- Auto-lock timeout ---

    /** Background grace period before re-locking, in millis. 0 = lock immediately. */
    fun getTimeoutMs(): Long = SecureStore.getString(TIMEOUT_KEY)?.toLongOrNull() ?: 0L

    fun setTimeoutMs(ms: Long) = SecureStore.putString(TIMEOUT_KEY, ms.toString())

    /** Called when the app goes to the background. */
    fun onBackground() {
        if (!hasPin()) return
        if (inTrustedExcursion()) return   // intentional in-app flow — keep the app unlocked
        backgroundedAt = System.currentTimeMillis()
        if (getTimeoutMs() <= 0L) lock()
    }

    /** Called when the app returns to the foreground; re-locks if the grace period elapsed. */
    fun lockIfTimedOut() {
        if (!hasPin()) return
        if (inTrustedExcursion()) { trustedUntil = 0L; return }  // returned from a trusted excursion
        val timeout = getTimeoutMs()
        if (timeout <= 0L) { lock(); return }
        if (backgroundedAt > 0L && System.currentTimeMillis() - backgroundedAt >= timeout) lock()
    }

    // --- PIN management ---

    /**
     * Sets or changes the passcode, and re-wraps the archive key under it.
     *
     * **A passcode change re-wraps 32 bytes; it never re-encrypts a message.** That is what
     * makes changing it safe on an archive of thousands — there is no long operation here to
     * be interrupted half way through, and [ArchiveKey.protect] proves the new wrapping opens
     * before anything else is written.
     *
     * Returns false only when an already-protected archive could not be re-wrapped, in which
     * case nothing changed and the old passcode is still the passcode. A *first* passcode on a
     * phone whose archive could not be wrapped is still set, in the shape Echo used before this
     * session: refusing to let someone lock their phone because a write failed would be the
     * wrong trade, and the archive is no worse off than it was a moment earlier.
     *
     * Slow; call off the main thread.
     */
    fun setPin(pin: String): Boolean = opening { applyPin(pin) }

    private fun applyPin(pin: String): Boolean {
        val salt = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }
        val master = pbkdf2(pin, salt)

        if (ArchiveKey.protect(kekOf(master), salt)) {
            // The wrapped key is now the verifier, so the hash is not just unnecessary — it is
            // a second thing to attack. See the note on this object.
            dropStoredHash()
            _damaged.value = false
            resetThrottle()
            unlock()
            return true
        }

        if (ArchiveKey.isProtected()) return false   // leave the working passcode alone

        SecureStore.putString(SALT_KEY, salt.toHex())
        SecureStore.putString(HASH_KEY, master.toHex())
        SecureStore.putString(KDF_KEY, KDF_PBKDF2_V1)
        _damaged.value = false
        resetThrottle()
        unlock()
        return true
    }

    /**
     * Checks [pin] and, if it is right, opens the archive with it.
     *
     * Two paths, and which one runs is decided by whether the archive has been put behind the
     * passcode yet:
     *
     *  - **Protected**: the answer is whether the passcode unwraps the archive key. Nothing
     *    else is consulted.
     *  - **Not yet**: the stored hash is checked, exactly as before — including recognising a
     *    passcode saved by a build older than the strong KDF. A correct passcode then runs the
     *    one-shot migration through [applyPin], which wraps the data key, proves it opens, and
     *    deletes the Keystore-held copy. Same shape as the legacy re-hash it replaces: the
     *    upgrade happens at the one moment the passcode is known.
     *
     * Slow; call off the main thread.
     */
    fun verifyPin(pin: String): Boolean = opening { check(pin) }

    private fun check(pin: String): Boolean {
        // Refuse while a cooldown is in effect.
        if (System.currentTimeMillis() < _lockoutUntil.value) return false

        val ok = if (ArchiveKey.isProtected()) unwrapWith(pin) else verifyStoredHash(pin)
        if (ok) resetThrottle() else countFailure()
        return ok
    }

    /** The protected path: the archive key's GCM tag is the whole answer. */
    private fun unwrapWith(pin: String): Boolean {
        val salt = ArchiveKey.wrappedSalt() ?: run { _damaged.value = true; return false }
        if (!ArchiveKey.unlock(kekOf(pbkdf2(pin, salt)))) return false
        _damaged.value = false
        unlock()
        return true
    }

    /**
     * The pre-S07 path. A correct passcode migrates the archive on its way in; if that write
     * fails, the passcode still opens the app and the migration is tried again next time.
     */
    private fun verifyStoredHash(pin: String): Boolean {
        val salt = SecureStore.getString(SALT_KEY)?.fromHex()
        val stored = SecureStore.getString(HASH_KEY)?.fromHex()
        if (salt == null || stored == null) {
            // Not a wrong passcode — an unreadable one. Distinguishing the two is the whole
            // point: the first is answered by trying again, the second never can be.
            _damaged.value = true
            return false
        }
        val legacy = SecureStore.getString(KDF_KEY) != KDF_PBKDF2_V1
        val candidate = if (legacy) legacyHash(pin, salt) else pbkdf2(pin, salt)
        if (!MessageDigest.isEqual(candidate, stored)) return false

        _damaged.value = false
        // Auto-lock may have closed the key already: set to *Immediately*, it does so on the way
        // into the very first launch after the update, before anyone has typed anything. The
        // passcode does not hold the key yet, so it cannot bring it back either, and Echo opened
        // on an empty inbox every time while the whole archive sat on disk behind it. Until
        // applyPin has moved the key it is still where it always was.
        if (!ArchiveKey.isOpen) ArchiveKey.openIfUnprotected()
        // applyPin unlocks on success, in either of its branches.
        if (!applyPin(pin)) unlock()
        return true
    }

    private fun countFailure() {
        val n = _attempts.value + 1
        _attempts.value = n
        SecureStore.putString(ATTEMPTS_KEY, n.toString())
        val cooldown = cooldownFor(n)
        if (cooldown > 0L) {
            val until = System.currentTimeMillis() + cooldown
            _lockoutUntil.value = until
            SecureStore.putString(LOCKOUT_UNTIL_KEY, until.toString())
        }
    }

    private fun resetThrottle() {
        _attempts.value = 0
        _lockoutUntil.value = 0L
        SecureStore.remove(ATTEMPTS_KEY)
        SecureStore.remove(LOCKOUT_UNTIL_KEY)
    }

    internal const val MAX_COOLDOWN_MS = 15 * 60_000L

    /** Escalating cooldown once the free attempts are used up. */
    internal fun cooldownFor(failCount: Int): Long = when (failCount - FREE_ATTEMPTS) {
        in Int.MIN_VALUE..0 -> 0L
        1 -> 30_000L
        2 -> 60_000L
        3 -> 5 * 60_000L
        else -> MAX_COOLDOWN_MS
    }

    internal fun pbkdf2(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
    }

    /**
     * The key the archive's data key is wrapped under.
     *
     * Expanded from the PBKDF2 master rather than being it, so that a build which ever does
     * store something derived from the passcode cannot be storing the key-encryption key by
     * accident. One derivation, two independent secrets, and only the expensive half is run
     * per unlock.
     */
    internal fun kekOf(master: ByteArray): ByteArray = Hkdf.expand(master, KEK_INFO)

    /** The pre-migration hash, kept only to verify (then upgrade) PINs saved by old builds. */
    internal fun legacyHash(pin: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(pin.toByteArray())
    }

    internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    /**
     * Hex back to bytes, or null if the text is not hex.
     *
     * Both of the ways this used to go wrong were found by the tests written for S07 and are
     * answered here rather than at every call site: an odd number of characters used to decode
     * the trailing nibble as a whole byte and hand back a plausible, wrong array, and an
     * invalid character used to throw `NumberFormatException` out onto the passcode screen —
     * turning a damaged store into a crash loop with no way back into the app.
     */
    internal fun String.fromHex(): ByteArray? {
        if (length % 2 != 0) return null
        val out = ByteArray(length / 2)
        for (i in out.indices) {
            val high = Character.digit(this[i * 2], 16)
            val low = Character.digit(this[i * 2 + 1], 16)
            if (high < 0 || low < 0) return null
            out[i] = ((high shl 4) or low).toByte()
        }
        return out
    }
}
