package com.veil.messages.util

/**
 * How much of a text message you have actually written.
 *
 * A text is not measured in characters but in *units* of a 7-bit alphabet dating to 1985, and
 * the moment one character falls outside that alphabet the whole message switches to UCS-2 and
 * the limit drops from 160 to 70. A single emoji can therefore turn a comfortable one-parter
 * into four billed messages without changing a visible thing. The composer shows this because
 * the alternative is finding out from the bill.
 *
 * Deliberately hand-rolled rather than calling `SmsManager.divideMessage`: that needs a device,
 * which puts the rule that decides what the user is charged beyond the reach of a unit test.
 * The split points here match GSM 03.38 and are what `divideMessage` implements.
 */
object SmsLength {

    /**
     * The GSM 03.38 basic alphabet — one unit each. Ordered by code point in the standard;
     * `ESC` (0x1B) is omitted because it is not a character, it introduces the extension set.
     */
    private const val GSM_BASIC =
        "@£\$¥èéùìòÇ\nØø\rÅåΔ_ΦΓΛΩΠΨΣΘΞÆæßÉ !\"#¤%&'()*+,-./0123456789:;<=>?" +
            "¡ABCDEFGHIJKLMNOPQRSTUVWXYZÄÖÑÜ§" +
            "¿abcdefghijklmnopqrstuvwxyzäöñüà"

    /**
     * The GSM extension set. Still sendable in a 7-bit message, but each one costs **two**
     * units because it is transmitted as ESC followed by the character. The euro sign is the
     * one people actually hit; the brackets and braces catch anyone pasting code.
     */
    private const val GSM_EXTENDED = "^{}\\[~]|€"

    private val basic: Set<Char> = GSM_BASIC.toSet()
    private val extended: Set<Char> = GSM_EXTENDED.toSet()

    /** Units available in a message that fits in one part. */
    private const val GSM_SINGLE = 160
    private const val UCS2_SINGLE = 70

    /**
     * Units per part once a message has to be split. Each part gives up six units to a header
     * saying which part it is, which is why the limit drops rather than simply multiplying.
     */
    private const val GSM_MULTI = 153
    private const val UCS2_MULTI = 67

    /**
     * @param units      length in billable units, not characters
     * @param parts      how many separate messages this will be sent as
     * @param remaining  units left before another part is started
     * @param unicode    true once something forced the message off the 7-bit alphabet
     */
    data class Measure(
        val units: Int,
        val parts: Int,
        val remaining: Int,
        val unicode: Boolean
    )

    fun of(text: String): Measure {
        val unicode = !isGsm(text)
        val units = if (unicode) ucs2Units(text) else gsmUnits(text)

        val single = if (unicode) UCS2_SINGLE else GSM_SINGLE
        val multi = if (unicode) UCS2_MULTI else GSM_MULTI

        // An empty composer is one (unsent) message, not zero.
        val parts = when {
            units <= single -> 1
            else -> (units + multi - 1) / multi
        }
        val capacity = if (parts == 1) single else parts * multi

        return Measure(units = units, parts = parts, remaining = capacity - units, unicode = unicode)
    }

    /** Whether every character can be carried by the 7-bit alphabet. */
    private fun isGsm(text: String): Boolean =
        text.all { it in basic || it in extended }

    private fun gsmUnits(text: String): Int =
        text.fold(0) { total, c -> total + if (c in extended) 2 else 1 }

    /**
     * UCS-2 counts 16-bit code units, not characters — so anything outside the Basic
     * Multilingual Plane (most emoji, which arrive as a surrogate pair) costs two, and a
     * flag or a skin-toned emoji costs more still. [String.length] is already a count of
     * code units, so it is exactly the right answer here.
     */
    private fun ucs2Units(text: String): Int = text.length
}
