package com.veil.messages.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who counts as the same person.
 *
 * Everything that has to recognise someone runs through here — which thread a message joins,
 * whether a favourite is pinned, whether a notification's "mark as read" finds the right
 * conversation, and the blocklist arriving in S09. It has been covered only indirectly, via
 * [MessageStoreMergeTest], even though getting it wrong has already caused one real bug: a
 * person ending up with a separate thread per spelling of their number.
 */
class PhoneNumbersTest {

    // --- digits ------------------------------------------------------------------------

    @Test
    fun `digits keeps only digits`() {
        assertEquals("15551234567", PhoneNumbers.digits("+1 (555) 123-4567"))
        assertEquals("5551234567", PhoneNumbers.digits("555.123.4567"))
        assertEquals("", PhoneNumbers.digits("VM-ALERTS"))
        assertEquals("", PhoneNumbers.digits(""))
    }

    // --- isNumber: whether there is anywhere to reply to --------------------------------

    @Test
    fun `a text can be sent to a number, however it is written, and to a short code`() {
        listOf("+91 98765 43210", "(555) 123-4567", "57575").forEach {
            assertTrue("'$it' can be replied to", PhoneNumbers.isNumber(it))
        }
    }

    @Test
    fun `a name is not somewhere a text can be sent, with digits in it or without`() {
        listOf("VM-ALERTS", "AX-650025", "JD-BANK24", "", " ").forEach {
            assertFalse("'$it' can't be replied to", PhoneNumbers.isNumber(it))
        }
    }

    // --- key: the identity used as a map key -------------------------------------------

    @Test
    fun `one person spelled every way shares one key`() {
        val canonical = PhoneNumbers.key("+919876543210")
        listOf(
            "9876543210",
            "+91 98765 43210",
            "098765 43210",
            "+91-98765-43210",
            "  +919876543210  "
        ).forEach {
            assertEquals("'$it' should be the same person", canonical, PhoneNumbers.key(it))
        }
    }

    @Test
    fun `the key is the last ten digits, so a country code never splits someone`() {
        assertEquals("9876543210", PhoneNumbers.key("+919876543210"))
        assertEquals("9876543210", PhoneNumbers.key("9876543210"))
    }

    @Test
    fun `alphanumeric senders fall back to their text, lowercased`() {
        assertEquals("vm-alerts", PhoneNumbers.key("VM-ALERTS"))
        assertEquals("vm-alerts", PhoneNumbers.key("vm-alerts"))
        assertEquals("hdfc-bk", PhoneNumbers.key("  HDFC-BK  "))
    }

    @Test
    fun `short codes stay distinct from each other`() {
        // Under seven digits there is no country code to strip, so they compare as written.
        assertEquals("12345", PhoneNumbers.key("12345"))
        assertFalse(PhoneNumbers.key("12345") == PhoneNumbers.key("54321"))
    }

    @Test
    fun `two genuinely different people do not collide`() {
        assertFalse(PhoneNumbers.key("+919876543210") == PhoneNumbers.key("+919876543211"))
        assertFalse(PhoneNumbers.key("VM-ALERTS") == PhoneNumbers.key("VM-ALERT"))
    }

    // --- matches: the looser comparison used for lookups --------------------------------

    @Test
    fun `matches ignores formatting`() {
        assertTrue(PhoneNumbers.matches("+1 (555) 123-4567", "15551234567"))
        assertTrue(PhoneNumbers.matches("555-123-4567", "5551234567"))
    }

    @Test
    fun `matches tolerates a missing country code`() {
        assertTrue(PhoneNumbers.matches("+919876543210", "9876543210"))
        assertTrue(PhoneNumbers.matches("9876543210", "+919876543210"))
    }

    @Test
    fun `matches refuses to guess from too few digits`() {
        // A shared six-digit tail is coincidence, not identity. Requiring seven is what stops
        // two unrelated short codes being treated as the same person.
        assertFalse(PhoneNumbers.matches("123456", "999123456"))
        assertTrue(PhoneNumbers.matches("1234567", "9991234567"))
    }

    @Test
    fun `matches never matches on no digits at all`() {
        assertFalse("two short codes are not one person", PhoneNumbers.matches("VM-ALERTS", "VM-ALERTS"))
        assertFalse(PhoneNumbers.matches("", ""))
        assertFalse(PhoneNumbers.matches("VM-ALERTS", "+919876543210"))
    }

    @Test
    fun `matches is symmetric`() {
        val pairs = listOf(
            "+919876543210" to "9876543210",
            "+1 (555) 123-4567" to "15551234567",
            "123456" to "999123456",
            "5551234567" to "5559999999"
        )
        pairs.forEach { (a, b) ->
            assertEquals("'$a' vs '$b'", PhoneNumbers.matches(a, b), PhoneNumbers.matches(b, a))
        }
    }

    @Test
    fun `key and matches agree about ordinary phone numbers`() {
        // These two are used interchangeably across the app — key for storage, matches for
        // lookups — so where both have enough digits to judge, they must not disagree.
        val numbers = listOf("+919876543210", "9876543210", "+1 (555) 123-4567", "15551234567")
        for (a in numbers) for (b in numbers) {
            if (PhoneNumbers.key(a) == PhoneNumbers.key(b)) {
                assertTrue("key says same but matches says different: '$a' vs '$b'",
                    PhoneNumbers.matches(a, b))
            }
        }
    }
}
