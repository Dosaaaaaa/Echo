package com.veil.messages.lock

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.veil.messages.data.ArchiveKey
import com.veil.messages.data.SecureStore
import java.security.KeyFactory
import java.security.KeyStore
import java.security.KeyPairGenerator
import java.security.spec.MGF1ParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource

/**
 * The second way into the archive: a fingerprint.
 *
 * Before S07 the biometric button only flipped a boolean — the archive's key came from the
 * Keystore regardless, so "unlocked by biometrics" and "unlocked by passcode" were the same
 * thing to the data. Now the passcode *is* the key, and a fingerprint has no passcode to
 * offer. Without this, unlocking by fingerprint would open an Echo with no messages in it,
 * which looks exactly like the disaster this session is supposed to prevent.
 *
 * So the archive's keys are wrapped a second time, under a key that lives in the Android
 * Keystore and is marked as requiring user authentication. The wrapping is asymmetric on
 * purpose: **the public half encrypts without any authentication at all**, which is what lets
 * Echo re-arm this silently at the end of an ordinary passcode unlock, while the private half
 * will not perform a single operation until the platform's own biometric prompt has said who
 * is holding the phone. The unwrapped bytes are the same layout the passcode blob holds
 * ([ArchiveKey.encodeKeys]), so the two can never come to mean different things.
 *
 * What that buys, and what it costs:
 *
 * - The key is generated in the Keystore and cannot be extracted, so this second door does not
 *   weaken the first: it cannot be attacked off the device at all, where the passcode blob can.
 * - `setInvalidatedByBiometricEnrollment` means enrolling a new fingerprint destroys the key.
 *   Someone who adds their own finger to a phone they have taken gets a key that no longer
 *   exists, not a way in. Echo notices, drops the blob, and asks for the passcode.
 * - It does mean anyone already enrolled on the device can open the archive. That was already
 *   true of the lock screen; it is now true of the messages, which is worth saying plainly
 *   rather than leaving to be inferred.
 *
 * Every call here is guarded and every failure is the same failure: biometrics quietly stop
 * being offered and the passcode still works. There is no state this file can get into that
 * costs a message — the passcode blob is written first and is never touched from here.
 */
object BiometricKey {

    private const val ALIAS = "echo_archive_bio_v1"
    private const val BLOB = "archive_key_biometric_v1"
    private const val KEYSTORE = "AndroidKeyStore"

    /**
     * OAEP with SHA-256 — and MGF1 with SHA-1, which is not a typo.
     *
     * The Keystore's RSA implementation uses SHA-1 inside MGF1 whatever digest the key was
     * created with, so a `Cipher` initialised with the plain string transform would encrypt
     * with SHA-1/SHA-256 on one side and SHA-256/SHA-256 on the other, and every decrypt would
     * fail. Naming the parameters explicitly on both sides is the documented way through it.
     */
    private const val TRANSFORM = "RSA/ECB/OAEPWithSHA-256AndMGF1Padding"

    private fun oaep() = OAEPParameterSpec(
        "SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT
    )

    private fun keyStore(): KeyStore? = runCatching {
        KeyStore.getInstance(KEYSTORE).apply { load(null) }
    }.getOrNull()

    /**
     * Whether Echo has a fingerprint copy of the archive's keys at all. Cheap enough to ask
     * while drawing the lock screen, and it cannot tell whether that copy still opens: see
     * [stillWorks].
     */
    fun isArmed(): Boolean =
        SecureStore.contains(BLOB) && keyStore()?.containsAlias(ALIAS) == true

    /**
     * Whether a fingerprint can open the archive right now, asked of the Keystore.
     *
     * Enrolling a new fingerprint destroys the key and leaves its name behind, so [isArmed]
     * goes on saying yes about a key that will never work again. Both places that trusted it
     * were wrong for the same reason: the lock screen offered a button that did nothing when
     * pressed, and [arm] saw nothing to repair. A key that turns out to be gone is disarmed on
     * the way past, which is what makes the next passcode unlock arm a fresh one.
     */
    fun stillWorks(): Boolean = unwrapCipher() != null

    /**
     * Wraps the open archive keys under a fresh biometric-bound Keystore key.
     *
     * Called after every successful passcode unlock, so that the two ways in stay in step and
     * a key invalidated by a new fingerprint enrollment repairs itself the next time the
     * passcode is used. Does nothing, and says nothing, if the platform refuses — a phone with
     * no biometric hardware simply never arms.
     */
    fun arm() {
        val plaintext = ArchiveKey.exportKeys() ?: return
        if (stillWorks()) return
        runCatching {
            val store = keyStore() ?: return
            if (store.containsAlias(ALIAS)) store.deleteEntry(ALIAS)
            generate()

            // The certificate's public key carries the Keystore's own restrictions with it,
            // including the authentication requirement; re-importing it through the default
            // provider is what makes encrypting possible without a prompt.
            val stored = store.getCertificate(ALIAS)?.publicKey ?: return
            val publicKey = KeyFactory.getInstance(stored.algorithm)
                .generatePublic(X509EncodedKeySpec(stored.encoded))

            val sealed = Cipher.getInstance(TRANSFORM).apply {
                init(Cipher.ENCRYPT_MODE, publicKey, oaep())
            }.doFinal(plaintext)
            SecureStore.putString(BLOB, Base64.getEncoder().encodeToString(sealed))
        }.onFailure { disarm() }
    }

    /** Forgets the biometric copy. The passcode is untouched, and remains the way in. */
    fun disarm() {
        SecureStore.remove(BLOB)
        runCatching { keyStore()?.deleteEntry(ALIAS) }
    }

    /**
     * A `Cipher` ready to unwrap, for `BiometricPrompt.CryptoObject`.
     *
     * Initialising it is the moment the Keystore checks whether the key still exists — a new
     * fingerprint enrollment will have destroyed it — so a null here is also how Echo finds
     * out that it should stop offering the button.
     */
    fun unwrapCipher(): Cipher? {
        if (!isArmed()) return null
        return runCatching {
            val store = keyStore() ?: return null
            val privateKey = store.getKey(ALIAS, null) ?: return null
            Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, privateKey, oaep()) }
        }.getOrElse {
            // KeyPermanentlyInvalidatedException, or a Keystore that has lost the entry.
            disarm()
            null
        }
    }

    /**
     * Opens the archive with a cipher the biometric prompt has just authorised. Returns false
     * if the wrapped bytes are missing or not ours, in which case the passcode is still the
     * way in and nothing has changed.
     */
    fun open(cipher: Cipher): Boolean {
        val sealed = SecureStore.getString(BLOB)
            ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return false
        val plaintext = runCatching { cipher.doFinal(sealed) }.getOrNull() ?: return false
        return ArchiveKey.openWith(plaintext)
    }

    private fun generate() {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val builder = KeyGenParameterSpec.Builder(ALIAS, purposes)
            .setKeySize(2048)
            // SHA-1 is here for MGF1 alone — see [TRANSFORM]. Nothing is hashed with it.
            .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA1)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Every use needs its own authentication, and only a strong biometric counts —
            // the same bar the prompt itself is built with in MainActivity.
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE)
            .apply { initialize(builder.build()) }
            .generateKeyPair()
    }
}
