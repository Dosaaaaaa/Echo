package com.veil.messages.ui

/** The kind of run [Linkify] found — decides the wording of the copy confirmation. */
enum class TokenKind { LINK, EMAIL, NUMBER }

/**
 * A copyable run inside a message body. [range] indexes into the original text (inclusive
 * on both ends) so the bubble can both style it and hit-test a tap against it.
 */
data class TextToken(val range: IntRange, val text: String, val kind: TokenKind) {
    val label: String
        get() = when (kind) {
            TokenKind.LINK -> "Link"
            TokenKind.EMAIL -> "Email"
            TokenKind.NUMBER -> "Number"
        }
}

/**
 * Finds the bits of a message worth lifting out on their own: links, email addresses and
 * runs of digits (one-time codes, phone numbers, account numbers). Deliberately hand-rolled
 * rather than `android.util.Patterns` so the rules are explicit, testable off-device, and
 * tuned for text messages — where a four-digit OTP matters more than a perfect URL grammar.
 */
object Linkify {

    /**
     * A copyable number needs an unbroken run of at least this many digits. Counting the
     * digits across separators instead would drag in every date — "15-08-26" carries six
     * digits but not a single four-digit run, and nobody wants to copy a date as a code.
     */
    private const val MIN_RUN = 4

    private val EMAIL = Regex(
        """[A-Za-z0-9._%+\-]+@[A-Za-z0-9\-]+(?:\.[A-Za-z0-9\-]+)*\.[A-Za-z]{2,}"""
    )

    // Either an explicit URL, or a bare domain that is unambiguous enough to be one: it
    // carries a path (bit.ly/x) or ends in a TLD people actually paste into messages. That
    // keeps "Mr. Smith" and "etc.so" out of it.
    private val URL = Regex(
        """(?:https?://|www\.)\S+""" +
            """|[A-Za-z0-9][A-Za-z0-9\-]*(?:\.[A-Za-z0-9\-]+)*\.(?:com|net|org|io|co|in|me|app|dev|gov|edu|info|xyz|ai|uk|us|ca|de|fr|it|es|au|jp|link|page|site|shop|ly|gl)(?:/\S*)?""",
        RegexOption.IGNORE_CASE
    )

    // A run of digits that may be spaced or punctuated the way phone numbers are. Starts and
    // ends on a digit, so no separator ever rides along at either edge.
    private val NUMBER = Regex("""\+?\d[\d\s()\-]*\d""")

    // A date that survived the run-length rule on the strength of its year ("15-08-2026").
    // It is still a date, so it is still not a code.
    private val DATE = Regex("""\d{1,2}-\d{1,2}-\d{2,4}|\d{4}-\d{1,2}-\d{1,2}""")

    /** Sentence punctuation that trails a link but was never part of it. */
    private const val TRAILING = ".,;:!?\"')]}>"

    /** Every copyable run in [text], in reading order and never overlapping. */
    fun tokens(text: String): List<TextToken> {
        val found = mutableListOf<TextToken>()

        fun collect(regex: Regex, kind: TokenKind, accept: (String) -> Boolean = { true }) {
            for (match in regex.findAll(text)) {
                val range = if (kind == TokenKind.NUMBER) match.range else trimTrailing(text, match.range)
                if (range.last < range.first) continue
                val value = text.substring(range.first, range.last + 1)
                if (!accept(value)) continue
                // Emails and links are matched first and win: the digits in a phone-shaped
                // order id inside a URL belong to the URL, not to a number of their own.
                if (found.any { it.range.first <= range.last && range.first <= it.range.last }) continue
                found += TextToken(range, value, kind)
            }
        }

        collect(EMAIL, TokenKind.EMAIL)
        collect(URL, TokenKind.LINK)
        collect(NUMBER, TokenKind.NUMBER) { longestDigitRun(it) >= MIN_RUN && !DATE.matches(it) }

        return found.sortedBy { it.range.first }
    }

    /**
     * The one-time code in [text], if there is exactly one thing that could be one.
     *
     * This exists because Echo *breaks* SMS autofill phone-wide. Autofill reads codes out of
     * the system SMS provider and Echo writes nothing to it, so a code that used to appear
     * above the keyboard now has to be read off the screen and typed by hand. The copy button
     * in the notification is the apology for that, and it is only worth offering when there is
     * no doubt about which run of digits is meant.
     *
     * Code-shaped is narrower than [tokens]' idea of a number: an unbroken run of **4 to 8
     * digits**, nothing else in it. That leaves phone numbers out (too long), account
     * references out (a 9-digit ref is not a code), amounts out (`2,450.00` has no run of
     * four), and dates out (they never had a four-run to begin with). So
     *
     * > *"Your OTP is 483920. Call 18001234567 for help"*
     *
     * still offers 483920, because the helpline is eleven digits and cannot be confused with
     * it — where a rule counting every digit run would give up on a very ordinary message.
     * Two code-shaped runs means the message is genuinely ambiguous and nothing is offered.
     *
     * Known and accepted: a bank alert saying *"a/c ending 4417"* offers 4417, which is not a
     * code. It is one extra button on a notification, and the alternative rules that exclude
     * it also exclude real OTPs.
     */
    fun code(text: String): String? {
        val candidates = tokens(text)
            .filter { it.kind == TokenKind.NUMBER && it.text.length in CODE_LENGTHS && it.text.all(Char::isDigit) }
        return candidates.singleOrNull()?.text
    }

    /** How long a run of digits has to be to read as a one-time code, and no longer. */
    private val CODE_LENGTHS = 4..8

    private fun longestDigitRun(value: String): Int {
        var longest = 0
        var run = 0
        for (c in value) {
            if (c.isDigit()) {
                run++
                if (run > longest) longest = run
            } else run = 0
        }
        return longest
    }

    private fun trimTrailing(text: String, range: IntRange): IntRange {
        var last = range.last
        while (last >= range.first && text[last] in TRAILING) last--
        return range.first..last
    }
}
