package com.veil.messages.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * One conversation as a text file anyone can read, which is its use and its danger: unlike a
 * backup it is not encrypted, and the screen that offers it says so. Reactions are left as the
 * texts they were, because this is a record of what was sent.
 */
object Transcript {

    fun of(thread: Conversation, name: String, you: String, locale: Locale = Locale.getDefault()): String {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", locale)
        return buildString {
            appendLine(if (name == thread.title) name else "$name (${thread.title})")
            appendLine()
            for (m in thread.messages.sortedBy { it.timestamp }) {
                append('[').append(stamp.format(Date(m.timestamp))).append("] ")
                append(if (m.incoming) name else you)
                if (m.status == MsgStatus.FAILED) append(" (not sent)")
                // Later lines are indented, so that a message cannot pass itself off as another.
                append(": ").appendLine(m.body.replace("\n", "\n    "))
            }
        }
    }

    /** A file name for it, with nothing in it that a file name may not hold. */
    fun fileName(name: String): String =
        name.map { if (it.isLetterOrDigit() || it == '+') it else '-' }.joinToString("")
            .trim('-').ifEmpty { "conversation" }.take(40) + ".txt"
}
