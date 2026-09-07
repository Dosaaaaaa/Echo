package com.veil.messages.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * HKDF, checked against the numbers in RFC 5869 rather than against itself.
 *
 * Thirty lines of HMAC chaining is exactly the amount of code that looks obviously right and
 * quietly is not — a counter that starts at zero, a block boundary off by one, the previous
 * block left out of the second round. None of those would fail a "does it produce bytes" test,
 * and all of them would silently change the key-encryption key, which on a live install means
 * an archive that no passcode opens.
 */
class HkdfTest {

    /**
     * RFC 5869 Appendix A.1, the expand half: the published pseudorandom key and info, and the
     * 42 bytes of output the standard says they must produce.
     */
    @Test
    fun `it matches the RFC 5869 test vector`() {
        val prk = hex("077709362c2e32df0ddc3f0dc47bba63" + "90b6c73bb50f9c3122ec844ad7c2b3e5")
        val info = hex("f0f1f2f3f4f5f6f7f8f9")
        val expected = hex(
            "3cb25f25faacd57a90434f64d0362f2a" +
                "2d2d0a90cf1a5a4c5db02d56ecc4c5bf" +
                "34007208d5b887185865"
        )
        assertArrayEquals(expected, Hkdf.expand(prk, info, 42))
    }

    @Test
    fun `the default is 256 bits and it is deterministic`() {
        val secret = ByteArray(32) { it.toByte() }
        val first = Hkdf.expand(secret, "echo-test")
        assertEquals(32, first.size)
        assertArrayEquals(first, Hkdf.expand(secret, "echo-test"))
    }

    @Test
    fun `a different info gives an unrelated key`() {
        // This is the property both callers rely on. The archive's key-encryption key and
        // anything else ever derived from the same passcode must not be recoverable from
        // each other.
        val secret = ByteArray(32) { 5 }
        assertFalse(
            Hkdf.expand(secret, "echo-archive-kek:v1")
                .contentEquals(Hkdf.expand(secret, "echo-archive-kek:v2"))
        )
    }

    @Test
    fun `a longer output extends the shorter one rather than replacing it`() {
        // HKDF is defined so that the first n bytes of a longer derivation are the shorter
        // one. If block chaining were wrong, this is where it shows.
        val secret = ByteArray(32) { 3 }
        val long = Hkdf.expand(secret, "echo-test", 100)
        assertEquals(100, long.size)
        assertArrayEquals(Hkdf.expand(secret, "echo-test", 32), long.copyOf(32))
        assertArrayEquals(Hkdf.expand(secret, "echo-test", 64), long.copyOf(64))
    }

    private fun hex(s: String) = ByteArray(s.length / 2) {
        ((Character.digit(s[it * 2], 16) shl 4) or Character.digit(s[it * 2 + 1], 16)).toByte()
    }
}
