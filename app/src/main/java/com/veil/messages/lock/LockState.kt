package com.veil.messages.lock

import com.veil.messages.data.SecureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * The "locker". Gates the entire app behind a PIN (and optional biometrics).
 * The PIN is never stored — only a salted PBKDF2-HMAC-SHA256 hash, inside the
 * already encrypted [SecureStore]. A slow KDF matters here: a 6-digit PIN has
 * only a million candidates, so a fast hash would fall to an offline brute
 * force in under a second if the store were ever extracted.
 *
 * Adds two protections: a configurable **auto-lock timeout** (how long the app may
 * sit in the background before it re-locks) and **passcode attempt throttling** (an
 * escalating cooldown after repeated wrong guesses, persisted so it survives a restart).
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

    fun hasPin(): Boolean = SecureStore.contains(HASH_KEY)

    fun lock() { _locked.value = true }

    fun unlock() { _locked.value = false }

    /** Reloads throttle state from storage. Call once after [SecureStore] is ready. */
    fun refreshSecurity() {
        val stored = SecureStore.getString(LOCKOUT_UNTIL_KEY)?.toLongOrNull() ?: 0L
        _lockoutUntil.value = clampLockout(stored, System.currentTimeMillis())
        _attempts.value = SecureStore.getString(ATTEMPTS_KEY)?.toIntOrNull() ?: 0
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

    fun setPin(pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        SecureStore.putString(SALT_KEY, salt.toHex())
        SecureStore.putString(HASH_KEY, pbkdf2(pin, salt).toHex())
        SecureStore.putString(KDF_KEY, KDF_PBKDF2_V1)
        resetThrottle()
        unlock()
    }

    fun verifyPin(pin: String): Boolean {
        // Refuse while a cooldown is in effect.
        if (System.currentTimeMillis() < _lockoutUntil.value) return false

        val salt = SecureStore.getString(SALT_KEY)?.fromHex() ?: return false
        val stored = SecureStore.getString(HASH_KEY)?.fromHex() ?: return false
        val legacy = SecureStore.getString(KDF_KEY) != KDF_PBKDF2_V1
        val candidate = if (legacy) legacyHash(pin, salt) else pbkdf2(pin, salt)
        val ok = MessageDigest.isEqual(candidate, stored)
        if (ok) {
            // PINs saved before the strong KDF re-hash themselves on first successful unlock.
            if (legacy) setPin(pin) else { resetThrottle(); unlock() }
        } else {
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
        return ok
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

    /** The pre-migration hash, kept only to verify (then upgrade) PINs saved by old builds. */
    internal fun legacyHash(pin: String, salt: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(pin.toByteArray())
    }

    internal fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    internal fun String.fromHex(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
