package com.veil.messages.data

/**
 * The inbox, Spam and the archive: one list of threads, split by whether the sender is blocked
 * and whether the thread has been put away.
 *
 * Worked out each time rather than stored, so the stored threads stay exactly as they were.
 * Blocking writes one key to [Blocklist] and moves no message, and there is no "in Spam" flag
 * to get out of step with the list it is supposed to follow.
 */
data class Folders(
    val inbox: List<Conversation>,
    val spam: List<Conversation>,
    val archived: List<Conversation> = emptyList()
) {

    companion object {
        /**
         * [blocked] is every blocked key, Echo's and the phone's alike. A local note has no
         * sender to block, so it is never Spam, whatever its title happens to be.
         *
         * [archived] is conversation ids. Spam comes first: a blocked thread that was put away
         * has to be where a blocked sender's texts are looked for.
         */
        fun of(
            conversations: List<Conversation>,
            blocked: Set<String>,
            archived: Set<String> = emptySet()
        ): Folders {
            if (blocked.isEmpty() && archived.isEmpty()) return Folders(conversations, emptyList())
            val (spam, wanted) = conversations.partition {
                it.channel == Channel.SMS && PhoneNumbers.key(it.title) in blocked
            }
            val (away, inbox) = wanted.partition { it.id in archived }
            return Folders(inbox, spam, away)
        }
    }
}

/**
 * Who blocked a number, which decides who can unblock it: Echo can take back its own blocks,
 * but only reads the phone's list.
 */
enum class BlockedBy {
    ECHO, PHONE;

    companion object {
        /** Echo's own block wins where both hold one: it is the one Echo can do something about. */
        fun of(address: String, echo: Set<String>, phone: Set<String>): BlockedBy? {
            val key = PhoneNumbers.key(address)
            return when {
                key.isEmpty() -> null
                key in echo -> ECHO
                key in phone -> PHONE
                else -> null
            }
        }
    }
}
