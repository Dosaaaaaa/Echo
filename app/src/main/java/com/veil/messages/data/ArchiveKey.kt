package com.veil.messages.data

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The key the message archive is encrypted with, and the passcode that now holds it.
 *
 * Until this existed the archive's key was 32 random bytes sitting in the encrypted
 * preferences, which meant it was protected by the Keystore master key and nothing else —
 * and that key is handed to anything running as Echo's uid, passcode or no passcode. The PIN
 * gated the *screen*; it never touched the data. This is what closes that.
 *
 * ## Re-wrap, never re-key
 *
 * The records are encrypted under a data key that is itself wrapped. Turning on passcode
 * protection therefore unwraps 32 bytes and wraps them again — no message is re-encrypted, so
 * there is no way for the change to half-finish across an archive of thousands. That
 * indirection was put in during S06 for exactly this session; it is the reason the riskiest
 * item in the plan costs one write.
 *
 * ## What the wrapped blob looks like
 *
 * ```
 * byte  0        format version (1)
 * bytes 1..16    PBKDF2 salt — the one the key-encryption key was derived with
 * bytes 17..28   GCM nonce
 * bytes 29..     AES-256-GCM ciphertext, 16-byte tag appended, of:
 *                   32 bytes  the archive data key
 *                    2 bytes  big-endian length of the record-name salt
 *                    n bytes  the record-name salt
 * ```
 *
 * **The blob carries the salt it was made with**, so opening the archive depends on the
 * passcode and on nothing else in the store. A damaged preferences entry elsewhere cannot
 * make the messages unreadable, which is the one failure this file exists to rule out.
 *
 * **The record-name salt travels with the key.** File names in the archive are
 * `SHA-256(salt ‖ conversation id)`; left in the clear, that salt lets anyone holding the
 * directory ask "does this person have a thread with +91 99000 12345" and get an answer. It
 * is the same secret as the messages, so it is kept the same way.
 *
 * ## The blob is the passcode verifier
 *
 * There is no stored hash of the passcode once this is in place — [com.veil.messages.lock.LockState]
 * deletes it. GCM authenticates, so a passcode either unwraps the key or does not, and that is
 * a stronger check than a hash comparison in three ways: it cannot disagree with whether the
 * archive actually opens; it is not a second offline target for the same six digits (the same
 * argument [Backup] makes for never exporting the PIN hash); and a corrupt hash can no longer
 * lock someone out of a store that would have opened perfectly well.
 *
 * ## What this does and does not buy
 *
 * Pulling the data directory off the phone now yields nothing at all: the blob lives inside
 * the Keystore-backed encrypted preferences, so it cannot even be read off the device, and the
 * records are encrypted under a key that is not in the directory in any form.
 *
 * Root on the live device is the honest limit. It can read the blob, and from there a
 * six-digit passcode is a million candidates against PBKDF2 — slow per guess, but PBKDF2 is
 * cheap to run in parallel and a million is not a large number. What that costs an attacker is
 * real work on hardware they have to bring; what it cost before was a single Keystore call.
 * Closing it properly wants a memory-hard KDF, which is a dependency, which is S08.
 */
object ArchiveKey {

    /**
     * The Keystore-wrapped data key from before this session. Deleted once the blob exists.
     * Internal rather than private only so the debug rig can put it back and make the
     * migration run again; nothing in `src/main` writes it except [openIfUnprotected].
     */
    internal const val LEGACY_KEY = "archive_key_v1"

    /** The Keystore-wrapped record-name salt from before this session. Deleted with it. */
    internal const val LEGACY_NAME_SALT = "archive_name_salt_v1"

    /** The passcode-wrapped data key. Its presence is what "the archive is protected" means. */
    internal const val WRAPPED_KEY = "archive_key_wrapped_v1"

    private const val VERSION = 1
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32

    /**
     * Binds a blob to this format *and to the salt in its own header*.
     *
     * The salt sits outside the ciphertext, because the key that decrypts the ciphertext is
     * derived from it — so without this it would be the one part of the blob that could be
     * edited without the tag noticing, and an edited salt derives a different key-encryption
     * key. The passcode would then be refused as wrong when it was not. Authenticating it
     * makes the whole blob one thing that either checks out or does not.
     */
    private fun aad(salt: ByteArray): ByteArray =
        "echo-archive-key:v$VERSION:".toByteArray(Charsets.UTF_8) + salt

    /** Everything needed to read and write the archive. Held only while the app is unlocked. */
    class Keys(val data: SecretKey, val nameSalt: ByteArray)

    /**
     * Null while the archive is locked. Volatile because a broadcast receiver reads this on a
     * binder thread while the UI thread is unlocking.
     */
    @Volatile
    private var open: Keys? = null

    /** The keys, or null if the archive is locked. [RecordStore] asks this on every call. */
    fun keys(): Keys? = open

    val isOpen: Boolean get() = open != null

    /** Whether the passcode holds the archive key. False on an install that predates S07. */
    fun isProtected(): Boolean = SecureStore.contains(WRAPPED_KEY)

    /**
     * Opens the archive if the passcode has never been put in front of it.
     *
     * An install with no passcode-wrapped blob is either brand new or one that predates this
     * session, and in both cases the data key is the one in the preferences — generated here
     * on a first run, exactly as [SecureStore] used to do. The archive is then as open as it
     * always was, which is the truth: a passcode that has not been set protects nothing.
     * [protect] is what changes that, at the moment a passcode is created.
     */
    internal fun openIfUnprotected() {
        if (isProtected()) {
            // A deletion in [protect] that did not survive the process leaves the old key
            // beside the new one — the front door still open behind the new lock, and nothing
            // that would ever notice. Cheap to check, and it is only ever true once.
            dropLegacy()
            return
        }
        open = Keys(
            data = RecordStore.keyOf(legacy(LEGACY_KEY) { RecordStore.newKey().encoded }),
            nameSalt = legacy(LEGACY_NAME_SALT) { RecordStore.newNameSalt() }
        )
    }

    /** Forgets the keys. Called when the app locks; the records stay exactly as they are. */
    fun lock() { open = null }

    /**
     * Opens the archive with a key-encryption key derived from a passcode.
     *
     * Returns false when the passcode is wrong — which is the same thing as the GCM tag not
     * checking out, and is what [com.veil.messages.lock.LockState] treats as a failed attempt.
     */
    fun unlock(kek: ByteArray): Boolean {
        val blob = readBlob() ?: return false
        val keys = unwrap(kek, blob) ?: return false
        open = keys
        return true
    }

    /** The salt the stored blob was wrapped with, so a caller can derive the same key. */
    fun wrappedSalt(): ByteArray? = readBlob()?.let { saltOf(it) }

    /**
     * Puts the archive behind [kek], and takes the old key out of the preferences.
     *
     * Used both by the one-shot migration at the first successful passcode entry and by every
     * later passcode change — they are the same operation, because a passcode change re-wraps
     * the data key and never touches a message.
     *
     * The order is the same rule the S06 migration turns on: **write the new copy, read it
     * back, prove it opens, and only then delete the old one.** A failure anywhere returns
     * false with the previous arrangement intact, so the caller can leave the passcode alone
     * rather than leaving a phone whose archive no key opens.
     */
    fun protect(kek: ByteArray, salt: ByteArray): Boolean {
        val keys = open ?: return false
        val blob = runCatching { wrap(kek, keys, salt) }.getOrNull() ?: return false

        // commit(), not apply(): what follows deletes the only other copy of this key, and a
        // write still queued when the process died would take the archive with it.
        if (!SecureStore.putStringNow(WRAPPED_KEY, Base64.getEncoder().encodeToString(blob))) return false

        val readBack = readBlob()?.let { unwrap(kek, it) } ?: return false
        if (!readBack.data.encoded.contentEquals(keys.data.encoded) ||
            !readBack.nameSalt.contentEquals(keys.nameSalt)
        ) return false

        // Only now. Leaving these behind would be leaving the front door open behind the new
        // lock: either one is the whole archive, protected by a Keystore key that asks for no
        // passcode at all.
        dropLegacy()
        return true
    }

    /** Removes the Keystore-held copy of the key, if it is still there. */
    private fun dropLegacy() {
        if (SecureStore.contains(LEGACY_KEY)) SecureStore.removeNow(LEGACY_KEY)
        if (SecureStore.contains(LEGACY_NAME_SALT)) SecureStore.removeNow(LEGACY_NAME_SALT)
    }

    // --- The blob ----------------------------------------------------------------------

    private val random = SecureRandom()

    private fun readBlob(): ByteArray? = SecureStore.getString(WRAPPED_KEY)
        ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }

    /** The bytes stored under [key], generating and saving them with [create] on first run. */
    private fun legacy(key: String, create: () -> ByteArray): ByteArray {
        SecureStore.getString(key)
            ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
            ?.let { return it }
        val fresh = create()
        SecureStore.putStringNow(key, Base64.getEncoder().encodeToString(fresh))
        return fresh
    }

    /** The PBKDF2 salt in a wrapped blob, or null if the bytes are not one of ours. */
    internal fun saltOf(blob: ByteArray): ByteArray? {
        if (blob.size <= 1 + SALT_BYTES + NONCE_BYTES) return null
        if (blob[0].toInt() != VERSION) return null
        return blob.copyOfRange(1, 1 + SALT_BYTES)
    }

    internal fun wrap(kek: ByteArray, keys: Keys, salt: ByteArray): ByteArray {
        require(salt.size == SALT_BYTES) { "salt must be $SALT_BYTES bytes" }
        val plaintext = encodeKeys(keys)

        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val ciphertext = Cipher.getInstance(CIPHER).apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(aad(salt))
        }.doFinal(plaintext)

        return ByteBuffer.allocate(1 + SALT_BYTES + NONCE_BYTES + ciphertext.size)
            .put(VERSION.toByte())
            .put(salt)
            .put(nonce)
            .put(ciphertext)
            .array()
    }

    /** The keys inside a blob, or null for a wrong passcode or bytes we cannot read. */
    internal fun unwrap(kek: ByteArray, blob: ByteArray): Keys? {
        val salt = saltOf(blob) ?: return null
        val offset = 1 + SALT_BYTES + NONCE_BYTES
        val plaintext = runCatching {
            Cipher.getInstance(CIPHER).apply {
                init(
                    Cipher.DECRYPT_MODE, SecretKeySpec(kek, "AES"),
                    GCMParameterSpec(TAG_BITS, blob.copyOfRange(1 + SALT_BYTES, offset))
                )
                updateAAD(aad(salt))
            }.doFinal(blob, offset, blob.size - offset)
        }.getOrNull() ?: return null

        return decodeKeys(plaintext)
    }

    /**
     * The keys as bytes, in the layout every wrapping of them shares: the data key, then the
     * length of the record-name salt, then the salt. The passcode wraps this, and so does the
     * biometric key in `lock/BiometricKey.kt` — one layout, so the two can never disagree about
     * what they are holding.
     */
    internal fun encodeKeys(keys: Keys): ByteArray {
        val data = keys.data.encoded
        require(data.size == KEY_BYTES) { "data key must be $KEY_BYTES bytes" }
        require(keys.nameSalt.size <= 0xFFFF) { "name salt is too long" }
        return ByteBuffer.allocate(data.size + 2 + keys.nameSalt.size)
            .put(data)
            .putShort(keys.nameSalt.size.toShort())
            .put(keys.nameSalt)
            .array()
    }

    internal fun decodeKeys(plaintext: ByteArray): Keys? {
        if (plaintext.size < KEY_BYTES + 2) return null
        val nameSaltLength = ByteBuffer.wrap(plaintext, KEY_BYTES, 2).short.toInt() and 0xFFFF
        if (KEY_BYTES + 2 + nameSaltLength != plaintext.size) return null
        return Keys(
            data = RecordStore.keyOf(plaintext.copyOfRange(0, KEY_BYTES)),
            nameSalt = plaintext.copyOfRange(KEY_BYTES + 2, plaintext.size)
        )
    }

    /** The open keys as bytes, for something else to wrap. Null while the archive is locked. */
    fun exportKeys(): ByteArray? = open?.let { encodeKeys(it) }

    /** Opens the archive from bytes another wrapping produced. Returns false if they are not ours. */
    fun openWith(plaintext: ByteArray): Boolean {
        val keys = decodeKeys(plaintext) ?: return false
        open = keys
        return true
    }
}
