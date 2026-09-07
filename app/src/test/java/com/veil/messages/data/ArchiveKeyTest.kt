package com.veil.messages.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

/**
 * The wrapping that puts the archive behind the passcode.
 *
 * This is the highest-consequence code in the app: an archive whose key cannot be unwrapped is
 * an archive that is gone, and there is no second copy on the phone to fall back to. So the
 * wrap and unwrap are written as pure functions over bytes, and every case that could produce
 * a wrong answer is exercised here rather than on a device holding somebody's messages.
 *
 * The stateful half — reading and writing the preferences, deleting the Keystore-held copy
 * once the new one is proved — needs an Android context and is verified on the debug install.
 */
class ArchiveKeyTest {

    private val random = SecureRandom()

    private fun keys(dataByte: Byte = 7, saltByte: Byte = 9, saltSize: Int = 16) = ArchiveKey.Keys(
        data = RecordStore.keyOf(ByteArray(32) { dataByte }),
        nameSalt = ByteArray(saltSize) { saltByte }
    )

    private fun kek(seed: Byte = 1) = ByteArray(32) { seed }

    private fun salt() = ByteArray(16).also(random::nextBytes)

    // --- The round trip ---------------------------------------------------------------

    @Test
    fun `a wrapped key comes back exactly as it went in`() {
        val original = keys()
        val blob = ArchiveKey.wrap(kek(), original, salt())

        val opened = ArchiveKey.unwrap(kek(), blob)
        assertNotNull("the right key must unwrap", opened)
        assertArrayEquals(original.data.encoded, opened!!.data.encoded)
        assertArrayEquals(original.nameSalt, opened.nameSalt)
    }

    @Test
    fun `the blob carries the salt it was made with`() {
        // The whole reason opening the archive depends on the passcode and on nothing else in
        // the store: a damaged preferences entry elsewhere cannot make the messages unreadable.
        val salt = salt()
        val blob = ArchiveKey.wrap(kek(), keys(), salt)
        assertArrayEquals(salt, ArchiveKey.saltOf(blob))
    }

    @Test
    fun `a name salt of any length survives`() {
        // The length is written as two bytes and read back; an off-by-one here would hand back
        // record file names that address nothing, which reads exactly like an empty archive.
        listOf(0, 1, 15, 16, 17, 255, 256, 1000).forEach { size ->
            val original = keys(saltSize = size)
            val opened = ArchiveKey.unwrap(kek(), ArchiveKey.wrap(kek(), original, salt()))
            assertNotNull("name salt of $size bytes", opened)
            assertEquals("name salt of $size bytes", size, opened!!.nameSalt.size)
            assertArrayEquals(original.nameSalt, opened.nameSalt)
        }
    }

    // --- Wrong passcodes and damaged bytes --------------------------------------------

    @Test
    fun `the wrong passcode gives null, not an exception`() {
        // This is the passcode check itself now, and it runs on every unlock attempt. Throwing
        // here would put a stack trace on the passcode screen for an ordinary typo.
        val blob = ArchiveKey.wrap(kek(seed = 1), keys(), salt())
        assertNull(ArchiveKey.unwrap(kek(seed = 2), blob))
    }

    @Test
    fun `every single-byte change to the blob is refused`() {
        // GCM authenticates, so this should hold everywhere — including the salt and the
        // version byte, which sit outside the ciphertext. If a byte could be edited without
        // being noticed, so could the salt, and the wrong key would be derived in silence.
        val blob = ArchiveKey.wrap(kek(), keys(), salt())
        for (i in blob.indices) {
            val tampered = blob.copyOf()
            tampered[i] = (tampered[i] + 1).toByte()
            assertNull("byte $i went unnoticed", ArchiveKey.unwrap(kek(), tampered))
        }
    }

    @Test
    fun `a truncated blob is refused rather than half-read`() {
        val blob = ArchiveKey.wrap(kek(), keys(), salt())
        for (length in 0 until blob.size) {
            assertNull("length $length", ArchiveKey.unwrap(kek(), blob.copyOf(length)))
        }
        assertNotNull("but the whole thing opens", ArchiveKey.unwrap(kek(), blob))
    }

    @Test
    fun `a blob from a future format version is refused`() {
        // An old build must never half-read a new file — the same rule Backup follows.
        val blob = ArchiveKey.wrap(kek(), keys(), salt())
        blob[0] = 2
        assertNull(ArchiveKey.unwrap(kek(), blob))
    }

    // --- What the blob does not contain -----------------------------------------------

    @Test
    fun `the data key does not appear in the wrapped bytes`() {
        // Naive, and worth having: if the wrapping were ever reduced to a copy with a header,
        // this is the test that fails.
        val original = keys(dataByte = 0x5A)
        val blob = ArchiveKey.wrap(kek(), original, salt())
        assertFalse("the key is sitting in the blob", contains(blob, original.data.encoded))
        assertFalse("so is the name salt", contains(blob, original.nameSalt))
    }

    @Test
    fun `wrapping the same key twice gives different bytes`() {
        // A fresh nonce per write. Two identical blobs would say the nonce was reused, which
        // for GCM is the failure that loses the key rather than merely leaking a pattern.
        val original = keys()
        val salt = salt()
        val first = ArchiveKey.wrap(kek(), original, salt)
        val second = ArchiveKey.wrap(kek(), original, salt)
        assertFalse("nonce reuse", first.contentEquals(second))
        assertArrayEquals(
            ArchiveKey.unwrap(kek(), first)!!.data.encoded,
            ArchiveKey.unwrap(kek(), second)!!.data.encoded
        )
    }

    // --- The shared plaintext layout --------------------------------------------------

    @Test
    fun `the biometric wrapping and the passcode wrapping read the same bytes`() {
        // Both doors hold the same plaintext, produced and read by encodeKeys/decodeKeys. If
        // they ever drifted apart, one of the two would open an Echo with no messages in it.
        val original = keys(dataByte = 3, saltByte = 4, saltSize = 20)
        val plaintext = ArchiveKey.encodeKeys(original)
        val decoded = ArchiveKey.decodeKeys(plaintext)
        assertNotNull(decoded)
        assertArrayEquals(original.data.encoded, decoded!!.data.encoded)
        assertArrayEquals(original.nameSalt, decoded.nameSalt)

        // And the passcode path really is that same encoding, not a parallel one.
        assertArrayEquals(
            plaintext,
            ArchiveKey.encodeKeys(ArchiveKey.unwrap(kek(), ArchiveKey.wrap(kek(), original, salt()))!!)
        )
    }

    @Test
    fun `bytes that are not a key are refused`() {
        assertNull("empty", ArchiveKey.decodeKeys(ByteArray(0)))
        assertNull("too short for a key", ArchiveKey.decodeKeys(ByteArray(20)))
        assertNull("no room for the length", ArchiveKey.decodeKeys(ByteArray(33)))
        // A length field that claims more salt than is present.
        val lying = ArchiveKey.encodeKeys(keys(saltSize = 4)).copyOf(34)
        assertNull("a length that overruns", ArchiveKey.decodeKeys(lying))
    }

    @Test
    fun `a fresh install gets a full-strength key`() {
        assertEquals("AES-256", 32, RecordStore.newKey().encoded.size)
        assertTrue("a name salt", RecordStore.newNameSalt().isNotEmpty())
        assertFalse(
            "and not the same one twice",
            RecordStore.newKey().encoded.contentEquals(RecordStore.newKey().encoded)
        )
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (start in 0..haystack.size - needle.size) {
            for (i in needle.indices) if (haystack[start + i] != needle[i]) continue@outer
            return true
        }
        return false
    }
}
