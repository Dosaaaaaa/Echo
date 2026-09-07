package com.veil.messages.data

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * HKDF-SHA256 (RFC 5869), used wherever one secret has to become several independent ones.
 *
 * There are two of those in Echo and they are both places where getting it wrong is quiet:
 * the passcode's PBKDF2 output becomes the key-encryption key, and the spool's ECDH shared
 * secret becomes a per-message AES key. Using the raw secret directly in either place would
 * mean anything that ever learns one use of it learns the other — which is exactly the bug
 * this exists to make impossible, since [expand] is one-way.
 *
 * Written out rather than pulled in: `javax.crypto.Mac` is in the platform on every API level
 * Echo supports and in the JVM the tests run on, and a dependency for thirty lines of HMAC
 * would be a dependency in the one part of the app that must not surprise anyone.
 */
internal object Hkdf {

    private const val ALGORITHM = "HmacSHA256"
    private const val HASH_BYTES = 32

    /**
     * Derives [length] bytes from [secret], bound to [info].
     *
     * The extract step is skipped deliberately — both callers pass a secret that is already
     * uniformly random (a PBKDF2 output, an ECDH shared secret run through a hash), which is
     * the condition RFC 5869 §3.3 gives for using expand on its own.
     */
    fun expand(secret: ByteArray, info: String, length: Int = 32): ByteArray =
        expand(secret, info.toByteArray(Charsets.UTF_8), length)

    /** The same, for an [info] that is bytes rather than a label — which is what the RFC's own vectors are. */
    fun expand(secret: ByteArray, infoBytes: ByteArray, length: Int): ByteArray {
        require(length in 1..(255 * HASH_BYTES)) { "cannot expand to $length bytes" }
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(secret, ALGORITHM))

        val out = ByteArray(length)
        var previous = ByteArray(0)
        var written = 0
        var counter = 1
        while (written < length) {
            mac.reset()
            mac.update(previous)
            mac.update(infoBytes)
            mac.update(counter.toByte())
            previous = mac.doFinal()
            val take = minOf(HASH_BYTES, length - written)
            System.arraycopy(previous, 0, out, written, take)
            written += take
            counter++
        }
        return out
    }
}
