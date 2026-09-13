package com.veil.messages.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The key the preferences are encrypted with — the one the *device* holds, as opposed to the
 * one the passcode holds ([ArchiveKey]).
 *
 * This is what `androidx.security`'s `MasterKey` was doing until S08, and it is arranged the
 * same way for the same reason: a random 32-byte data key, wrapped by an AES-GCM key that
 * lives inside the Android Keystore and can never be read out of it. Copying the data
 * directory off the phone therefore yields nothing, because the wrapping key is not in the
 * directory in any form; root on the running phone can still ask the Keystore to unwrap it,
 * which is exactly the boundary `SecureStore` documents and the reason the archive is behind
 * the passcode instead.
 *
 * ## Why a wrapped data key rather than the Keystore key directly
 *
 * Two reasons, and the first is not a preference:
 *
 * - A Keystore AES key built the safe way refuses a caller-supplied IV — the platform insists
 *   on generating its own, and hands it back afterwards. Encrypting the records directly would
 *   mean either turning that off (`setRandomizedEncryptionRequired(false)`, which is the
 *   footgun it looks like) or a second, different record format for the same bytes.
 * - Every `Cipher.init` on a Keystore key is a round trip to the keystore daemon. One unwrap at
 *   startup costs one; encrypting each record directly would cost one per read and per write,
 *   on the main thread, for a store that is read at launch and written on every draft.
 *
 * It is also the shape S06 already chose for the archive, and the shape that made S07 cost one
 * write: a wrapped data key can be re-wrapped without touching a byte of what it encrypts.
 *
 * ## Refusing to re-key over records it cannot read
 *
 * [load] hands back null rather than quietly generating a fresh key whenever there is any
 * chance that records already exist under an older one — the wrapped key is on disk but will
 * not unwrap, or it is missing while the directory still holds records. Generating a new key
 * there would not just orphan the preferences: `archive_key_wrapped_v1` lives in them, so an
 * empty preferences store looks to [ArchiveKey] like a phone that has never had a passcode,
 * and the next thing it would do is mint a *new* archive key over eight thousand readable
 * messages. Null means "stop", and [SecureStore] treats it as one.
 *
 * There is no unit test here: every line of it is Android Keystore, which does not exist in a
 * JVM. The format below is deliberately trivial for that reason — the part with judgement in it
 * is [SecureStore]'s handling of the null, and that is where the tests are.
 */
internal object DeviceKey {

    private const val ALIAS = "echo_prefs_v1"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_FILE = "key.bin"

    private const val VERSION = 1
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val TAG_BITS = 128
    private const val KEY_BYTES = 32

    /**
     * The data key for the preferences directory, creating one on a first run.
     *
     * Null means the key could not be recovered and must not be replaced. See the note above.
     */
    fun load(dir: File): SecretKey? {
        val file = File(dir, KEY_FILE)

        if (file.isFile) {
            val wrapper = keystoreKey(create = false) ?: return null
            val raw = runCatching { file.readBytes() }.getOrNull() ?: return null
            return unwrap(wrapper, raw)?.let(RecordStore::keyOf)
        }

        // No wrapped key, but records under one: the key has been lost, not never created.
        if (dir.listFiles()?.any { it.name.endsWith(RecordStore.SUFFIX) } == true) return null

        val wrapper = keystoreKey(create = true) ?: return null
        val fresh = ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }
        val wrapped = runCatching { wrap(wrapper, fresh) }.getOrNull() ?: return null
        if (!writeAtomically(file, wrapped)) return null
        return RecordStore.keyOf(fresh)
    }

    // --- The Keystore entry ----------------------------------------------------------------

    private fun keystoreKey(create: Boolean): SecretKey? = runCatching {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        if (!create) return null
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setKeySize(KEY_BYTES * 8)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    // No setUserAuthenticationRequired: a text arriving with the phone locked
                    // has to reach the spool, and the receiver that writes it runs before
                    // anyone has authenticated to anything. The passcode is the answer to
                    // "who is holding the phone", and it is one directory along.
                    .build()
            )
        }.generateKey()
    }.getOrNull()

    // --- The wrapped key file ----------------------------------------------------------------

    /**
     * ```
     * byte  0     format version (1)
     * byte  1     length of the IV the Keystore chose
     * bytes 2..   that IV, then AES-256-GCM ciphertext with its 16-byte tag
     * ```
     *
     * The IV is read back off the `Cipher` rather than supplied: a Keystore key created without
     * `setRandomizedEncryptionRequired(false)` generates its own and rejects one that is
     * offered. Its length is written down rather than assumed, because the 12 bytes GCM uses
     * today are a property of the platform's implementation and not of this file.
     */
    private fun wrap(wrapper: SecretKey, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, wrapper) }
        val ciphertext = cipher.doFinal(plaintext)
        val iv = cipher.iv
        require(iv.size in 1..0xFF) { "unexpected IV length ${iv.size}" }
        return ByteBuffer.allocate(2 + iv.size + ciphertext.size)
            .put(VERSION.toByte())
            .put(iv.size.toByte())
            .put(iv)
            .put(ciphertext)
            .array()
    }

    private fun unwrap(wrapper: SecretKey, raw: ByteArray): ByteArray? {
        if (raw.size < 2) return null
        if (raw[0].toInt() != VERSION) return null
        val ivLength = raw[1].toInt() and 0xFF
        val offset = 2 + ivLength
        if (raw.size <= offset) return null
        return runCatching {
            Cipher.getInstance(CIPHER).apply {
                init(
                    Cipher.DECRYPT_MODE, wrapper,
                    GCMParameterSpec(TAG_BITS, raw, 2, ivLength)
                )
            }.doFinal(raw, offset, raw.size - offset)
        }.getOrNull()?.takeIf { it.size == KEY_BYTES }
    }

    /**
     * Write-then-rename with the bytes flushed to the platter first, so this file is either the
     * old one or the new one. It is written exactly once in the life of an install, and every
     * record in the directory is unreadable without it.
     */
    private fun writeAtomically(file: File, bytes: ByteArray): Boolean = runCatching {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(bytes)
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(file)) { tmp.delete(); return false }
        true
    }.getOrDefault(false)
}
