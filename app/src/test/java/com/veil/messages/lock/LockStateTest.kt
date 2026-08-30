package com.veil.messages.lock

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest

/**
 * The locker's behaviour, pinned **before S07 rewrites it**.
 *
 * S07 changes how the passcode turns into a key — deriving the store's data key from the PIN
 * instead of leaving it to a Keystore key the PIN never touches. That is the right change and
 * it is also the riskiest in the plan: a mistake there is an unopenable archive. These tests
 * exist so that whatever S07 alters, the properties below either still hold or fail loudly.
 *
 * Only the pure parts are reachable: everything stateful goes through `SecureStore`, which
 * needs an Android context. The KDF, the legacy hash it migrates from, the hex encoding of
 * both, the cooldown schedule and the clock-tamper clamp are all pure, and are the parts worth
 * protecting.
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
    fun `corrupt hex fails two different ways, and neither is caught`() = with(LockState) {
        // Pinning a sharp edge rather than endorsing it. `fromHex` handles damage
        // inconsistently, and `verifyPin` guards against neither outcome:
        //
        //   - invalid characters throw NumberFormatException, which propagates straight out
        //     of verifyPin and crashes the passcode screen — a corrupted store becomes a
        //     crash loop with no way back in;
        //   - an odd number of characters throws nothing at all. It decodes the trailing
        //     nibble as a whole byte, silently producing the wrong salt or hash, and the user
        //     is simply told their passcode is wrong forever.
        //
        // S07 rewrites this area and should give both cases one answer. See PLAN.md.

        var threw = false
        try {
            "zz".fromHex()
        } catch (e: NumberFormatException) {
            threw = true
        }
        assertTrue("invalid characters throw", threw)

        // Odd length: three hex characters quietly become two bytes.
        assertArrayEquals(byteArrayOf(0xAB.toByte(), 0x0C), "abc".fromHex())
        assertArrayEquals(byteArrayOf(0x0F), "f".fromHex())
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
