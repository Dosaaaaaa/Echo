package com.veil.messages.lock

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * The locker's behaviour. Written before S07 rewrote it, and kept through the rewrite — which
 * is the point: the KDF, the legacy hash it migrates from, the hex encoding, the cooldown
 * schedule and the clock-tamper clamp all still hold, and the one test that pinned a *bug*
 * now pins its answer instead.
 *
 * Only the pure parts are reachable: everything stateful goes through `SecureStore`, which
 * needs an Android context. What the passcode now does with the archive key lives in
 * `ArchiveKeyTest`, which is pure for exactly that reason.
 */
class LockStateTest {

    private val salt = ByteArray(16) { it.toByte() }

    // --- The KDF ----------------------------------------------------------------------

    @Test
    fun `the KDF is deterministic and 256 bits`() {
        val a = LockState.pbkdf2("123456", salt)
        val b = LockState.pbkdf2("123456", salt)
        assertArrayEquals("same pin and salt must give the same key", a, b)
        assertEquals("256 bits", 32, a.size)
    }

    @Test
    fun `a different pin or a different salt gives a different key`() {
        val base = LockState.pbkdf2("123456", salt)
        assertFalse(
            "a different pin must not collide",
            MessageDigest.isEqual(base, LockState.pbkdf2("123457", salt))
        )
        assertFalse(
            "a different salt must not collide",
            MessageDigest.isEqual(base, LockState.pbkdf2("123456", ByteArray(16) { 9 }))
        )
    }

    @Test
    fun `the strong KDF and the legacy hash disagree`() {
        // If these ever matched, the migration in verifyPin would be a no-op and every
        // pre-migration passcode would silently stay on a single round of SHA-256.
        assertFalse(
            MessageDigest.isEqual(
                LockState.pbkdf2("123456", salt),
                LockState.legacyHash("123456", salt)
            )
        )
    }

    @Test
    fun `the legacy hash is still exactly salt-then-pin SHA-256`() {
        // This is not a design endorsement — it is the format already sitting in real installs.
        // verifyPin has to keep reproducing it to recognise an old passcode and upgrade it, so
        // it must not drift.
        val expected = MessageDigest.getInstance("SHA-256").apply { update(salt) }
            .digest("123456".toByteArray())
        assertArrayEquals(expected, LockState.legacyHash("123456", salt))
    }

    @Test
    fun `the KDF is slow enough to be worth it`() {
        // A six-digit PIN is a million candidates. The whole reason for PBKDF2 here is that a
        // fast hash would fall to an offline sweep in about a second if the store were lifted.
        // Not a benchmark — just a floor, so nobody drops the iteration count without noticing.
        val started = System.nanoTime()
        LockState.pbkdf2("123456", salt)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("one derivation took ${elapsedMs}ms; expected >= 10ms", elapsedMs >= 10)
    }

    // --- Hex encoding -----------------------------------------------------------------

    @Test
    fun `hex round trips every byte value`() = with(LockState) {
        val all = ByteArray(256) { it.toByte() }
        assertArrayEquals(all, all.toHex().fromHex())
        assertEquals("high bytes must not lose their sign", "ff", byteArrayOf(-1).toHex())
        assertEquals(512, all.toHex().length)
    }

    @Test
    fun `corrupt hex has one answer now, and it is null`() = with(LockState) {
        // This test used to pin two different wrong behaviours, which is why it was written:
        //
        //   - invalid characters threw NumberFormatException straight out of verifyPin and
        //     crashed the passcode screen, so a damaged store was a crash loop with no way in;
        //   - an odd number of characters threw nothing and decoded the trailing nibble as a
        //     whole byte, handing back a plausible wrong array — so the user was told the
        //     right passcode was wrong, forever.
        //
        // Both are the same failure, and it is not "wrong passcode": it is "this cannot be
        // checked". Returning null is what lets verifyPin say so.
        assertNull("invalid characters", "zz".fromHex())
        assertNull("a stray character mid-string", "ab0zcd".fromHex())
        assertNull("odd length", "abc".fromHex())
        assertNull("a single nibble", "f".fromHex())
        assertNull("unicode that isn't hex", "ab¾".fromHex())

        // Uppercase is still hex. Nothing writes it, but refusing to read it would turn a
        // store written by hand during a repair into an unopenable one.
        assertArrayEquals(byteArrayOf(0xAB.toByte(), 0xCD.toByte()), "ABcd".fromHex())
        assertArrayEquals(ByteArray(0), "".fromHex())
    }

    // --- The key-encryption key -------------------------------------------------------

    @Test
    fun `the key-encryption key is derived from the master, never equal to it`() {
        // The master is what a pre-S07 install stored as its passcode hash. If the KEK were
        // the master itself, that stored hash would have been the archive key sitting in the
        // preferences in plain sight — which is the whole thing this session removes.
        val master = LockState.pbkdf2("123456", salt)
        val kek = LockState.kekOf(master)
        assertEquals("256 bits", 32, kek.size)
        assertFalse("the KEK must not be the master", MessageDigest.isEqual(master, kek))
        assertArrayEquals("and it must be deterministic", kek, LockState.kekOf(master))
    }

    @Test
    fun `a different passcode gives a different key-encryption key`() {
        assertFalse(
            MessageDigest.isEqual(
                LockState.kekOf(LockState.pbkdf2("123456", salt)),
                LockState.kekOf(LockState.pbkdf2("123457", salt))
            )
        )
    }

    // --- The cooldown schedule --------------------------------------------------------

    @Test
    fun `the first five wrong guesses cost nothing`() {
        (0..LockState.FREE_ATTEMPTS).forEach { n ->
            assertEquals("attempt $n should not lock out", 0L, LockState.cooldownFor(n))
        }
    }

    @Test
    fun `the cooldown escalates and then holds at fifteen minutes`() {
        assertEquals(30_000L, LockState.cooldownFor(6))
        assertEquals(60_000L, LockState.cooldownFor(7))
        assertEquals(5 * 60_000L, LockState.cooldownFor(8))
        assertEquals(LockState.MAX_COOLDOWN_MS, LockState.cooldownFor(9))

        // And never grows beyond the cap, however long someone keeps trying — the ceiling is
        // what keeps a forgotten passcode from becoming a permanent lockout.
        listOf(10, 50, 5_000, Int.MAX_VALUE).forEach {
            assertEquals("attempt $it", LockState.MAX_COOLDOWN_MS, LockState.cooldownFor(it))
        }
    }

    @Test
    fun `the schedule never goes backwards`() {
        var previous = 0L
        (0..20).forEach { n ->
            val cooldown = LockState.cooldownFor(n)
            assertTrue("attempt $n eased the cooldown", cooldown >= previous)
            previous = cooldown
        }
    }

    // --- The clock-tamper clamp -------------------------------------------------------

    @Test
    fun `an ordinary pending lockout is left alone`() {
        val now = 1_756_000_000_000L
        val soon = now + 30_000L
        assertEquals(soon, LockState.clampLockout(soon, now))
    }

    @Test
    fun `a deadline further out than the longest cooldown is capped`() {
        // Setting the clock back a decade would otherwise leave a deadline ten years away and
        // lock someone out of their own messages for good.
        val now = 1_756_000_000_000L
        val absurd = now + 10L * 365 * 24 * 60 * 60 * 1000
        assertEquals(now + LockState.MAX_COOLDOWN_MS, LockState.clampLockout(absurd, now))
    }

    @Test
    fun `an elapsed deadline stays in the past`() {
        // Nothing here revives an expired cooldown; verifyPin compares against the wall clock.
        val now = 1_756_000_000_000L
        assertEquals(now - 5_000L, LockState.clampLockout(now - 5_000L, now))
        assertEquals(0L, LockState.clampLockout(0L, now))
    }

    @Test
    fun `the cap is exactly the longest cooldown, so a real lockout survives a restart`() {
        // The clamp must not shorten a legitimately-issued maximum cooldown — otherwise
        // restarting the app would be a way to shave time off it.
        val now = 1_756_000_000_000L
        val longest = now + LockState.MAX_COOLDOWN_MS
        assertEquals(longest, LockState.clampLockout(longest, now))
        assertNotEquals(0L, LockState.clampLockout(longest, now))
    }
}
