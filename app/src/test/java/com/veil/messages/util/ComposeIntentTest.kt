package com.veil.messages.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The manifest has accepted `sms:` intents since the app could be a default SMS app, but
 * nothing read them — tapping a number in a browser opened the inbox and dropped the number.
 * These pin the shapes that actually arrive, and in particular the two silent corruptions
 * worth being careful about: `+` in a phone number is a country code, and a stray `%` in a
 * shared message body must not throw.
 */
class ComposeIntentTest {

    @Test
    fun `a bare sms uri opens a composer to that number`() {
        val t = ComposeIntent.parse("sms:5551234", null)!!
        assertEquals(listOf("5551234"), t.addresses)
        assertNull(t.body)
    }

    @Test
    fun `every scheme the manifest accepts is handled`() {
        listOf("sms:", "smsto:", "mms:", "mmsto:").forEach { scheme ->
            val t = ComposeIntent.parse("$scheme+919900012345", null)
            assertEquals("$scheme should parse", listOf("+919900012345"), t?.addresses)
        }
    }

    @Test
    fun `a plus in a number is a country code, never a space`() {
        // URLDecoder would turn this into " 919900012345" and the message would go nowhere.
        val t = ComposeIntent.parse("sms:+919900012345", null)!!
        assertEquals(listOf("+919900012345"), t.addresses)
    }

    @Test
    fun `the double slash some senders add is ignored`() {
        assertEquals(listOf("5551234"), ComposeIntent.parse("smsto://5551234", null)?.addresses)
    }

    @Test
    fun `a body on the uri is decoded`() {
        val t = ComposeIntent.parse("sms:5551234?body=hello%20there", null)!!
        assertEquals(listOf("5551234"), t.addresses)
        assertEquals("hello there", t.body)
    }

    @Test
    fun `a plus in a query body really is a space`() {
        val t = ComposeIntent.parse("sms:5551234?body=hello+there", null)!!
        assertEquals("hello there", t.body)
    }

    @Test
    fun `several recipients are split`() {
        assertEquals(
            listOf("5551234", "5555678", "+919900012345"),
            ComposeIntent.parse("sms:5551234,5555678;+919900012345", null)?.addresses
        )
    }

    @Test
    fun `a share with only text opens an empty composer holding it`() {
        val t = ComposeIntent.parse(null, "look at this")!!
        assertTrue(t.addresses.isEmpty())
        assertEquals("look at this", t.body)
    }

    @Test
    fun `a uri body wins over shared text because it was aimed at this recipient`() {
        val t = ComposeIntent.parse("sms:5551234?body=from%20the%20uri", "from the share")!!
        assertEquals("from the uri", t.body)
    }

    @Test
    fun `a recipientless uri body still opens a composer`() {
        val t = ComposeIntent.parse("sms:?body=no%20one%20in%20particular", null)!!
        assertTrue(t.addresses.isEmpty())
        assertEquals("no one in particular", t.body)
    }

    @Test
    fun `nothing usable returns null`() {
        assertNull(ComposeIntent.parse(null, null))
        assertNull(ComposeIntent.parse(null, "   "))
        assertNull(ComposeIntent.parse("sms:", null))
        assertNull(ComposeIntent.parse("https://example.com", null))
    }

    @Test
    fun `a stray percent in a body does not throw`() {
        // URLDecoder.decode raises IllegalArgumentException here and would crash the launch.
        val t = ComposeIntent.parse("sms:5551234?body=100%25%20off%20today", null)!!
        assertEquals("100% off today", t.body)

        val trailing = ComposeIntent.parse("sms:5551234?body=discount%", null)!!
        assertEquals("discount%", trailing.body)
    }

    @Test
    fun `non-ascii bodies survive as UTF-8`() {
        val t = ComposeIntent.parse("sms:5551234?body=caf%C3%A9%20%F0%9F%99%82", null)!!
        assertEquals("café 🙂", t.body)
    }

    @Test
    fun `formatting inside a number is preserved for the sender to normalise`() {
        // PhoneNumbers.key does the collapsing later; this must not mangle it first.
        val t = ComposeIntent.parse("sms:%2B91%2098765%2043210", null)!!
        assertEquals(listOf("+91 98765 43210"), t.addresses)
    }
}
