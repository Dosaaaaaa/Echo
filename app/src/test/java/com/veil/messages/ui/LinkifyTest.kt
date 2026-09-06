package com.veil.messages.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkifyTest {

    private fun tokens(text: String) = Linkify.tokens(text).map { it.kind to it.text }

    @Test
    fun `finds a one-time code`() {
        assertEquals(
            listOf(TokenKind.NUMBER to "482913"),
            tokens("Your OTP is 482913. Do not share it.")
        )
    }

    @Test
    fun `ignores runs shorter than four digits`() {
        assertEquals(emptyList<Pair<TokenKind, String>>(), tokens("See you in 3 days, room 12B"))
    }

    @Test
    fun `a dashed date is not a code`() {
        // Found on-device: "15-08-26" was being offered as "Copy number". Six digits, but
        // no four-digit run — and a date is never what someone reaches for.
        assertEquals(emptyList<Pair<TokenKind, String>>(), tokens("Txn on 15-08-26 at ATM"))
    }

    @Test
    fun `a dashed date with a full year is not a code either`() {
        assertEquals(emptyList<Pair<TokenKind, String>>(), tokens("Valid upto 15-08-2026"))
        assertEquals(emptyList<Pair<TokenKind, String>>(), tokens("Dated 2026-08-15"))
    }

    @Test
    fun `a code alongside a date keeps only the code`() {
        assertEquals(
            listOf(TokenKind.NUMBER to "079241"),
            tokens("Your OTP is:079241 valid upto 02:57:27 PM on 08-08-2026")
        )
    }

    @Test
    fun `digits scattered as single characters are not a code`() {
        assertEquals(emptyList<Pair<TokenKind, String>>(), tokens("rooms 1 2 3 4 are free"))
    }

    @Test
    fun `long reference numbers still count`() {
        assertEquals(
            listOf(TokenKind.NUMBER to "958121464084"),
            tokens("UPI Ref 958121464084")
        )
    }

    @Test
    fun `keeps a spaced phone number in one piece`() {
        assertEquals(
            listOf(TokenKind.NUMBER to "+91 98765 43210"),
            tokens("Call me on +91 98765 43210 tonight")
        )
    }

    @Test
    fun `finds a link and drops the sentence's full stop`() {
        assertEquals(
            listOf(TokenKind.LINK to "https://example.com/track/9910"),
            tokens("Track it at https://example.com/track/9910.")
        )
    }

    @Test
    fun `digits inside a link stay part of the link`() {
        val found = Linkify.tokens("Order 5591 at bit.ly/4472xy")
        assertEquals(
            listOf(TokenKind.NUMBER to "5591", TokenKind.LINK to "bit.ly/4472xy"),
            found.map { it.kind to it.text }
        )
    }

    @Test
    fun `an email is one token, not a domain plus digits`() {
        assertEquals(
            listOf(TokenKind.EMAIL to "billing2024@example.com"),
            tokens("Write to billing2024@example.com")
        )
    }

    @Test
    fun `ordinary prose yields nothing`() {
        assertEquals(emptyList<Pair<TokenKind, String>>(), tokens("Hey, are we still on for dinner?"))
    }

    @Test
    fun `ranges line up with the original text`() {
        val body = "Code 774512 expires soon"
        val token = Linkify.tokens(body).single()
        assertEquals(token.text, body.substring(token.range.first, token.range.last + 1))
    }

    @Test
    fun `tokens never overlap and stay in reading order`() {
        val body = "Pay 4500 to acct 9988776655 or open https://bank.example.com/pay?ref=8812"
        val found = Linkify.tokens(body)
        found.zipWithNext().forEach { (a, b) ->
            assertTrue("$a overlaps $b", a.range.last < b.range.first)
        }
    }

    // --- One-time codes -----------------------------------------------------------------

    @Test
    fun `a plain OTP message offers its code`() {
        assertEquals("483920", Linkify.code("483920 is your one-time code. It expires in 10 minutes."))
        assertEquals("771204", Linkify.code("Your OTP is 771204. Do not share it with anyone."))
    }

    @Test
    fun `a helpline number does not make the code ambiguous`() {
        // The case a rule counting every digit run gets wrong, and it is an extremely ordinary
        // message: eleven digits cannot be confused with a six-digit code.
        assertEquals("483920", Linkify.code("Your OTP is 483920. Call 18001234567 for help"))
    }

    @Test
    fun `two code-shaped runs are genuinely ambiguous`() {
        assertNull(Linkify.code("Codes 1234 and 5678 were both sent"))
    }

    @Test
    fun `a message with no code offers nothing`() {
        assertNull(Linkify.code("are we still on for tomorrow?"))
        assertNull(Linkify.code("Meet at 7"))
    }

    @Test
    fun `a phone number is not a code`() {
        assertNull(Linkify.code("Call me on +91 99000 12345"))
        assertNull(Linkify.code("9900012345"))
    }

    @Test
    fun `a nine-digit reference is not a code`() {
        assertNull(Linkify.code("Your reference is 908812334"))
    }

    @Test
    fun `an amount is not a code`() {
        // "2,450.00" has no run of four digits, so it never became a token at all.
        assertNull(Linkify.code("Rs.2,450.00 was debited"))
    }

    @Test
    fun `a date is not a code`() {
        assertNull(Linkify.code("Due on 15-08-2026"))
    }

    @Test
    fun `digits inside a link belong to the link`() {
        assertNull(Linkify.code("Track it at example.com/order/48392011"))
    }

    @Test
    fun `the bank alert offers its last four, which is known and accepted`() {
        // Not a code, but the rules that exclude it exclude real OTPs too. Pinned so the
        // trade-off is a decision rather than a surprise.
        assertEquals(
            "4417",
            Linkify.code(
                "Rs.2,450.00 debited from a/c ending 4417 on 28-08-26. Ref 908812334. " +
                    "Not you? Report at hdfcbank.com/report"
            )
        )
    }

    @Test
    fun `the boundaries are four and eight digits`() {
        assertNull("three digits is not a code", Linkify.code("code 123"))
        assertEquals("1234", Linkify.code("code 1234"))
        assertEquals("12345678", Linkify.code("code 12345678"))
        assertNull("nine digits is too long", Linkify.code("code 123456789"))
    }
}
