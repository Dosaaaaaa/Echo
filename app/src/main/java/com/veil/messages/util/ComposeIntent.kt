package com.veil.messages.util

/**
 * Turning an incoming intent into a pre-filled composer.
 *
 * The manifest has always accepted `SEND`, `SENDTO` and the `sms:` / `smsto:` / `mms:` /
 * `mmsto:` schemes — it has to, to be eligible as the default SMS app — but nothing ever read
 * the intent, so tapping a phone number in a browser opened Echo on the inbox and threw the
 * number away.
 *
 * Parsing is kept here, away from Android's `Uri` and `Intent`, so the rules can be tested off
 * device. That matters more than it looks: `Uri.getSchemeSpecificPart` and `URLDecoder` both
 * have opinions about `+` that are wrong for phone numbers, and the failure is silent —
 * "+919900012345" quietly becoming " 919900012345".
 */
object ComposeIntent {

    /** What a launching app asked for: who to write to, and optionally what to say. */
    data class Target(val addresses: List<String>, val body: String?) {
        val isEmpty: Boolean get() = addresses.isEmpty() && body.isNullOrBlank()
    }

    private val SCHEMES = listOf("smsto:", "mmsto:", "sms:", "mms:")

    /**
     * Reads [dataString] (the intent's data URI, as text) and [extraText] (`Intent.EXTRA_TEXT`)
     * into a [Target], or null if there is nothing usable to open a composer with.
     *
     * Handles the shapes that actually turn up: `sms:5551234`, `smsto://5551234`,
     * `sms:5551234?body=hello%20there`, several recipients separated by `,` or `;`, a bare
     * `sms:?body=…` with no recipient, and a plain share carrying only text.
     */
    fun parse(dataString: String?, extraText: String?): Target? {
        val uri = dataString?.trim().orEmpty()
        val scheme = SCHEMES.firstOrNull { uri.startsWith(it, ignoreCase = true) }

        var addresses = emptyList<String>()
        var body = extraText?.takeIf { it.isNotBlank() }

        if (scheme != null) {
            // Strip the scheme, and the "//" that some senders add even though these are not
            // hierarchical URIs.
            val rest = uri.substring(scheme.length).removePrefix("//")
            val queryAt = rest.indexOf('?')
            val recipients = if (queryAt >= 0) rest.substring(0, queryAt) else rest
            val query = if (queryAt >= 0) rest.substring(queryAt + 1) else ""

            addresses = recipients
                .split(',', ';')
                // Percent-escapes only. A '+' here is a country code, never a space.
                .map { percentDecode(it, plusIsSpace = false).trim() }
                .filter { it.isNotEmpty() }

            // A body on the URI wins over EXTRA_TEXT: it was aimed at this recipient.
            queryValue(query, "body")?.let { body = it }
        }

        val target = Target(addresses, body?.takeIf { it.isNotBlank() })
        return if (target.isEmpty) null else target
    }

    /** The value of [key] from a `a=1&b=2` query string, decoded, or null. */
    private fun queryValue(query: String, key: String): String? =
        query.split('&')
            .firstOrNull { it.startsWith("$key=", ignoreCase = true) }
            ?.substringAfter('=')
            // In a query string '+' really does mean space, unlike in the recipient list.
            ?.let { percentDecode(it, plusIsSpace = true) }
            ?.takeIf { it.isNotEmpty() }

    /**
     * Decodes `%XX` escapes as UTF-8. Hand-rolled rather than `URLDecoder.decode`, which
     * throws on a stray `%` — common in a shared message body — and unconditionally turns
     * `+` into a space, which silently corrupts every international phone number.
     */
    private fun percentDecode(text: String, plusIsSpace: Boolean): String {
        if (!text.contains('%') && !(plusIsSpace && text.contains('+'))) return text
        val out = java.io.ByteArrayOutputStream(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '%' && i + 2 < text.length -> {
                    val hex = text.substring(i + 1, i + 3).toIntOrNull(16)
                    if (hex != null) {
                        out.write(hex)
                        i += 3
                    } else {
                        // A literal '%' that was never an escape. Keep it rather than throwing.
                        out.write(c.code)
                        i++
                    }
                }
                plusIsSpace && c == '+' -> { out.write(' '.code); i++ }
                else -> {
                    out.write(text.substring(i, i + 1).toByteArray(Charsets.UTF_8))
                    i++
                }
            }
        }
        return out.toString(Charsets.UTF_8.name())
    }
}
