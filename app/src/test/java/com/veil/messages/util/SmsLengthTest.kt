package com.veil.messages.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the composer counter promises. These matter because the number decides what someone is
 * charged: a message that reads as "just under the limit" but silently costs four is exactly
 * the surprise the counter exists to prevent.
 *
 * The boundaries below are GSM 03.38 and match what `SmsManager.divideMessage` does on device.
 */
class SmsLengthTest {

    @Test
    fun `plain text stays on the 7-bit alphabet`() {
        val m = SmsLength.of("Hello, are we still on for tomorrow?")
        assertFalse(m.unicode)
        assertEquals(36, m.units)
        assertEquals(1, m.parts)
        assertEquals(160 - 36, m.remaining)
    }

    @Test
    fun `an empty composer is one message, not zero`() {
        val m = SmsLength.of("")
        assertEquals(0, m.units)
        assertEquals(1, m.parts)
        assertEquals(160, m.remaining)
    }

    @Test
    fun `the 7-bit single-part boundary is 160`() {
        assertEquals(1, SmsLength.of("a".repeat(160)).parts)
        assertEquals(0, SmsLength.of("a".repeat(160)).remaining)
        assertEquals("161 characters needs a second part", 2, SmsLength.of("a".repeat(161)).parts)
    }

    @Test
    fun `multipart 7-bit messages give up six units per part to a header`() {
        // Not 320: two parts carry 153 each, because each one spends units saying which it is.
        assertEquals(2, SmsLength.of("a".repeat(306)).parts)
        assertEquals(0, SmsLength.of("a".repeat(306)).remaining)
        assertEquals(3, SmsLength.of("a".repeat(307)).parts)
    }

    @Test
    fun `one emoji collapses the whole message to UCS-2`() {
        val plain = SmsLength.of("a".repeat(100))
        assertEquals(1, plain.parts)

        val withEmoji = SmsLength.of("a".repeat(100) + "🙂")
        assertTrue("one emoji switches the encoding", withEmoji.unicode)
        // 100 characters plus a surrogate pair, against a 70-unit single-part limit.
        assertEquals(102, withEmoji.units)
        assertEquals("the same text now costs two messages", 2, withEmoji.parts)
    }

    @Test
    fun `the UCS-2 boundaries are 70 and 67`() {
        val seventy = "é".repeat(69) + "中"   // one non-GSM char forces UCS-2
        assertTrue(SmsLength.of(seventy).unicode)
        assertEquals(70, SmsLength.of(seventy).units)
        assertEquals(1, SmsLength.of(seventy).parts)

        val seventyOne = "é".repeat(70) + "中"
        assertEquals(2, SmsLength.of(seventyOne).parts)
    }

    @Test
    fun `accented characters in the GSM set do not force unicode`() {
        // All of these sit in GSM 03.38, so they stay cheap.
        val m = SmsLength.of("Voilà! Grüße, æøå ÄÖÑÜ ¿verdad? ßÉ")
        assertFalse("these are in the 7-bit alphabet", m.unicode)
        assertEquals(1, m.parts)
    }

    @Test
    fun `the GSM alphabet has capital C-cedilla but not lowercase`() {
        // A real and thoroughly surprising hole in GSM 03.38, and the reason a French or
        // Turkish message can cost double for no visible reason: 'Ç' is at 0x09, 'ç' is
        // simply absent, so one lowercase cedilla drags the whole message to UCS-2.
        assertFalse("Ç is in the alphabet", SmsLength.of("ÇA VA").unicode)
        assertTrue("ç is not", SmsLength.of("ça va").unicode)

        // Which is worth seeing in the composer: the same sentence, half the allowance.
        assertEquals(160, SmsLength.of("").remaining)
        assertEquals(70 - 5, SmsLength.of("ça va").remaining)
    }

    @Test
    fun `extension-set characters cost two units each`() {
        // '€' and the brackets are sendable in 7-bit, but each one is escaped.
        assertEquals(2, SmsLength.of("€").units)
        assertEquals(2, SmsLength.of("{").units)
        assertFalse(SmsLength.of("€{}[]").unicode)
        assertEquals(10, SmsLength.of("€{}[]").units)

        // Which means they reach the limit at half the rate.
        assertEquals(1, SmsLength.of("€".repeat(80)).parts)
        assertEquals(2, SmsLength.of("€".repeat(81)).parts)
    }

    @Test
    fun `newlines are ordinary 7-bit characters`() {
        val m = SmsLength.of("line one\nline two")
        assertFalse(m.unicode)
        assertEquals(17, m.units)
    }

    @Test
    fun `a long unicode message reports a plausible part count`() {
        val m = SmsLength.of("中".repeat(200))
        assertTrue(m.unicode)
        assertEquals(200, m.units)
        assertEquals(3, m.parts)                 // ceil(200 / 67)
        assertEquals(3 * 67 - 200, m.remaining)  // one more character still fits
    }
}
