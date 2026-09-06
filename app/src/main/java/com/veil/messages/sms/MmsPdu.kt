package com.veil.messages.sms

/**
 * Just enough of an MMS notification to say who it is from.
 *
 * When a picture message arrives, the carrier does not send the picture — it sends a WAP push
 * carrying an `M-Notification.ind`, a short binary header saying "there is a message waiting,
 * fetch it from this URL". Echo cannot fetch it yet (that is S14), but it holds the MMS role,
 * so if it says nothing the message vanishes with no trace at all. Reading the sender out of
 * this header is what lets the notice name a person instead of shrugging.
 *
 * **Deliberately partial.** The full WSP/MMS encoding (OMA-TS-MMS_ENC) is a large spec and
 * S14 will need a real parser; this walks the handful of header fields that come before
 * `From` in practice and gives up the moment it meets anything it does not recognise.
 * Returning null is a normal outcome, not a failure — the caller still posts the notice, just
 * without a name. It is kept free of Android classes so it can be tested against a byte array.
 *
 * Encoding rules used here, from WAP-230-WSP §8.4.2:
 *
 * - A header field starts with its code with the high bit set (`0x8C` is X-Mms-Message-Type).
 * - A byte `< 0x1F` is a **value length**: that many bytes of value follow.
 * - A byte `0x80..0xFF` is a **short integer**, its own value with the high bit cleared.
 * - Anything else begins a **text string**, running to a NUL.
 * - `From` (`0x89`) is a value-length, then either `0x80` "address present" followed by an
 *   encoded string, or `0x81` "insert address" — the sender asking the network to fill in
 *   their own number, which means the header does not carry it and null is the honest answer.
 */
object MmsPdu {

    private const val FIELD_FROM = 0x89
    private const val ADDRESS_PRESENT = 0x80
    private const val SHORT_LENGTH_MAX = 0x1F
    private const val LENGTH_QUOTE = 0x1F

    /** The number an `M-Notification.ind` came from, or null if it does not plainly say. */
    fun senderOf(pdu: ByteArray): String? = runCatching { parseFrom(pdu) }.getOrNull()

    private fun parseFrom(pdu: ByteArray): String? {
        var i = 0
        while (i < pdu.size) {
            val field = pdu[i].toInt() and 0xFF
            // Header fields are the only thing at this level; anything else means we have lost
            // our place, and guessing from here would produce a plausible wrong number.
            if (field < 0x80) return null
            i++
            if (field == FIELD_FROM) return readFrom(pdu, i)
            i = skipValue(pdu, i) ?: return null
        }
        return null
    }

    /** The From value: a length, an address-present token, then the address itself. */
    private fun readFrom(pdu: ByteArray, start: Int): String? {
        var i = start
        val length = readValueLength(pdu, i) ?: return null
        i = length.second
        val end = i + length.first
        if (end > pdu.size || i >= pdu.size) return null
        // 0x81 (insert-address-token) says the network fills the number in, so there is
        // nothing here to read. Anything other than the two tokens is not a From we know.
        if ((pdu[i].toInt() and 0xFF) != ADDRESS_PRESENT) return null
        i++
        return readEncodedString(pdu, i, end)?.let(::stripAddressType)
    }

    /**
     * An encoded-string-value: either a bare text string, or a length and a charset followed
     * by one. The charset is skipped — MMS addresses are ASCII digits and a `/TYPE=` suffix.
     */
    private fun readEncodedString(pdu: ByteArray, start: Int, end: Int): String? {
        var i = start
        if (i >= end) return null
        val first = pdu[i].toInt() and 0xFF
        if (first <= SHORT_LENGTH_MAX) {
            val length = readValueLength(pdu, i) ?: return null
            i = length.second
            // Skip the charset, which is a short integer or a longer multi-byte value.
            val charsetEnd = skipValue(pdu, i) ?: return null
            return text(pdu, charsetEnd, minOf(end, i + length.first))
        }
        return text(pdu, i, end)
    }

    /** A NUL-terminated text string, minus the quote byte a string may be escaped with. */
    private fun text(pdu: ByteArray, start: Int, end: Int): String? {
        var i = start
        // 0x7F quotes a string whose first character would otherwise look like a length.
        if (i < end && (pdu[i].toInt() and 0xFF) == 0x7F) i++
        val stop = (i until minOf(end, pdu.size)).firstOrNull { pdu[it].toInt() == 0 } ?: end
        if (stop <= i) return null
        return String(pdu, i, stop - i, Charsets.UTF_8).takeIf { it.isNotBlank() }
    }

    /** `+919900012345/TYPE=PLMN` is how MMS spells a phone number. The suffix is not part of it. */
    private fun stripAddressType(address: String): String =
        address.substringBefore("/TYPE=").trim().takeIf { it.isNotEmpty() } ?: address

    /** A value length: a short one in a single byte, or `0x1F` then a multi-byte integer. */
    private fun readValueLength(pdu: ByteArray, start: Int): Pair<Int, Int>? {
        if (start >= pdu.size) return null
        val first = pdu[start].toInt() and 0xFF
        if (first < LENGTH_QUOTE) return first to start + 1
        if (first != LENGTH_QUOTE) return null
        var i = start + 1
        var value = 0
        while (i < pdu.size) {
            val b = pdu[i].toInt() and 0xFF
            value = (value shl 7) or (b and 0x7F)
            i++
            if (b and 0x80 == 0) return value to i
        }
        return null
    }

    /** Steps over a field value we do not care about, returning where the next field starts. */
    private fun skipValue(pdu: ByteArray, start: Int): Int? {
        if (start >= pdu.size) return null
        val first = pdu[start].toInt() and 0xFF
        return when {
            first >= 0x80 -> start + 1                                    // short integer
            first <= SHORT_LENGTH_MAX -> readValueLength(pdu, start)      // length-prefixed
                ?.let { (length, after) -> (after + length).takeIf { it <= pdu.size } }
            else -> {                                                     // text string
                val stop = (start until pdu.size).firstOrNull { pdu[it].toInt() == 0 } ?: return null
                stop + 1
            }
        }
    }
}
