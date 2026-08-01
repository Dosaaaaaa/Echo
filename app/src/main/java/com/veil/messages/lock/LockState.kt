package com.veil.messages.lock

import com.veil.messages.data.SecureStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * The "locker". Gates the entire app behind a PIN (and optional biometrics).
 * The PIN is never stored — only a salted SHA-256 hash, inside the already
 * encrypted [SecureStore].
 *
 * Adds two protections: a configurable **auto-lock timeout** (how long the app may
 * sit in the background before it re-locks) and **passcode attempt throttling** (an
 * escalating cooldown after repeated wrong guesses, persisted so it survives a restart).
 */
object LockState {

    private const val HASH_KEY = "lock_pin_hash"
    private const val SALT_KEY = "lock_pin_salt"
    private const val TIMEOUT_KEY = "lock_timeout_ms"
    private const val ATTEMPTS_KEY = "lock_attempts"
    private const val LOCKOUT_UNTIL_KEY = "lock_lockout_until"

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
        _lockoutUntil.value = SecureStore.getString(LOCKOUT_UNTIL_KEY)?.toLongOrNull() ?: 0L
        _attempts.value = SecureStore.getString(ATTEMPTS_KEY)?.toIntOrNull() ?: 0
    }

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
        SecureStore.putString(HASH_KEY, hash(pin, salt))
        resetThrottle()
        unlock()
    }

    fun verifyPin(pin: String): Boolean {
        // Refuse while a cooldown is in effect.
        if (System.currentTimeMillis() < _lockoutUntil.value) return false

        val salt = SecureStore.getString(SALT_KEY)?.fromHex() ?: return false
        val stored = SecureStore.getString(HASH_KEY) ?: return false
        val ok = constantTimeEquals(hash(pin, salt), stored)
        if (ok) {
            resetThrottle()
            unlock()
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

    /** Escalating cooldown once the free attempts are used up. */
    private fun cooldownFor(failCount: Int): Long = when (failCount - FREE_ATTEMPTS) {
        in Int.MIN_VALUE..0 -> 0L
        1 -> 30_000L
        2 -> 60_000L
        3 -> 5 * 60_000L
        else -> 15 * 60_000L
    }

    private fun hash(pin: String, salt: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt)
        return md.digest(pin.toByteArray()).toHex()
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var r = 0
        for (i in a.indices) r = r or (a[i].code xor b[i].code)
        return r == 0
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
    private fun String.fromHex(): ByteArray =
        chunked(2).map { it.toInt(16).toByte() }.toByteArray()
}
