package com.veil.messages.data

/**
 * Applying a backup to this phone.
 *
 * **Merge, never clobber.** A restore is not a factory reset: it runs against a store that
 * may already hold messages this phone received on its own, and losing those to a file
 * written last month would be exactly the disaster backups exist to prevent. So nothing here
 * removes or overwrites anything — every store type gains what the backup has and keeps what
 * it already had. Restoring the same file twice is therefore a no-op the second time.
 *
 * The merge rule per store, and why:
 *
 * | Store | Rule |
 * | --- | --- |
 * | Messages | Added unless the same body, timestamp and direction is already in that thread. |
 * | Contacts | Added unless the number already matches a saved contact. |
 * | Pins | Set union. [Pins.toggle] would be wrong — a thread pinned in both places would come back *un*pinned. |
 * | Blocklist | Set union, like pins. A number unblocked here since the backup is blocked again. |
 * | Muted | Set union, likewise. |
 * | Archived | Only threads this phone did not have. One that is here may have come back to the inbox since. |
 * | Quick replies | Union, order preserved, this phone's first. |
 * | Drafts | Only for threads with nothing half-typed. A draft on the phone is newer than one in a file. |
 *
 * The decisions live in the `internal` helpers below rather than inside [apply], so they can
 * be tested without a `SecureStore` — which needs an Android context, and which at this point
 * holds the only copy of someone's history.
 */
object Restore {

    /** What a restore actually did, per store. */
    data class Result(
        val messagesAdded: Int = 0,
        val messagesSkipped: Int = 0,
        val contactsAdded: Int = 0,
        val pinsAdded: Int = 0,
        val blockedAdded: Int = 0,
        val mutedAdded: Int = 0,
        val archivedAdded: Int = 0,
        val quickRepliesAdded: Int = 0,
        val draftsAdded: Int = 0
    ) {
        /** True when the backup held nothing this phone didn't already have. */
        val addedNothing: Boolean
            get() = messagesAdded == 0 && contactsAdded == 0 && pinsAdded == 0 &&
                blockedAdded == 0 && mutedAdded == 0 && archivedAdded == 0 &&
                quickRepliesAdded == 0 && draftsAdded == 0

        /** One line for the user, naming only what actually changed. */
        val summary: String
            get() {
                if (addedNothing) {
                    return if (messagesSkipped > 0)
                        "Everything in that backup was already here — nothing changed."
                    else
                        "That backup was empty — nothing changed."
                }
                val parts = buildList {
                    if (messagesAdded > 0) add(plural(messagesAdded, "message"))
                    if (contactsAdded > 0) add(plural(contactsAdded, "contact"))
                    if (pinsAdded > 0) add(plural(pinsAdded, "pinned thread"))
                    if (blockedAdded > 0) add(plural(blockedAdded, "blocked number"))
                    if (mutedAdded > 0) add(plural(mutedAdded, "muted conversation"))
                    if (archivedAdded > 0) add(plural(archivedAdded, "archived conversation"))
                    if (quickRepliesAdded > 0) add(plural(quickRepliesAdded, "quick reply", "quick replies"))
                    if (draftsAdded > 0) add(plural(draftsAdded, "draft"))
                }
                val restored = "Restored " + joinNaturally(parts) + "."
                return if (messagesSkipped > 0)
                    "$restored Skipped $messagesSkipped already here."
                else restored
            }
    }

    /**
     * Merges [payload] into the live stores and reports what changed.
     *
     * Writes to every store, so call it off the main thread and only after the user has seen
     * what the file contains and agreed to it.
     */
    fun apply(payload: BackupPayload): Result {
        // Asked before the messages go in, while "did this phone have it" still has an answer.
        val toArchive = archivesToAdd(MessageStore.conversations.value.map { it.id }, payload)
        val items = toImportItems(payload.conversations)
        val messagesAdded = MessageStore.importBatch(items)

        val contactsAdded = ContactStore.importMany(payload.contacts.map { it.name to it.number })
        val pinsAdded = Pins.merge(payload.pinned)
        val blockedAdded = Blocklist.merge(payload.blocked)
        val mutedAdded = Muted.merge(payload.muted)
        val archivedAdded = Archived.merge(toArchive)

        val currentReplies = QuickReplies.current()
        val mergedReplies = mergeQuickReplies(currentReplies, payload.quickReplies)
        val repliesAdded = mergedReplies.size - tidy(currentReplies).size
        if (repliesAdded > 0) QuickReplies.save(mergedReplies)

        val newDrafts = draftsToAdd(Drafts.drafts.value, payload.drafts)
        newDrafts.forEach { (conversationId, text) -> Drafts.set(conversationId, text) }

        return Result(
            messagesAdded = messagesAdded,
            messagesSkipped = items.size - messagesAdded,
            contactsAdded = contactsAdded,
            pinsAdded = pinsAdded,
            blockedAdded = blockedAdded,
            mutedAdded = mutedAdded,
            archivedAdded = archivedAdded,
            quickRepliesAdded = repliesAdded,
            draftsAdded = newDrafts.size
        )
    }

    // --- The decisions, kept pure so they can be proven --------------------------------

    /**
     * Flattens backed-up threads into the import items [MessageStore.importBatch] merges.
     *
     * Addressed with the *thread's* channel and title rather than each message's own, so a
     * restored message lands in the thread it came from even if the phone spells that
     * person's number differently — the same identity rule the rest of the app uses.
     * Delivery state and the read flag ride along, which is why [ImportItem] carries them.
     *
     * **The subscription id deliberately does not.** It names a SIM slot on the phone that
     * wrote the file, and the platform reassigns those — a different handset, or the same one
     * after a SIM was taken out and put back, gives the same number a different id. Carried
     * across, it would send replies down a line the user never chose, or one that no longer
     * exists. A restored thread starts with no SIM recorded and picks one up again from the
     * next message that actually arrives.
     */
    internal fun toImportItems(conversations: List<Conversation>): List<ImportItem> =
        conversations.flatMap { convo ->
            convo.messages.map { msg ->
                ImportItem(
                    channel = convo.channel,
                    address = convo.title,
                    body = msg.body,
                    timestamp = msg.timestamp,
                    incoming = msg.incoming,
                    status = msg.status,
                    read = msg.read,
                    starred = msg.starred
                )
            }
        }

    /** Union, this phone's replies first, blanks and repeats dropped. */
    internal fun mergeQuickReplies(current: List<String>, incoming: List<String>): List<String> =
        tidy(current + incoming)

    /**
     * The drafts worth restoring: those for threads where nothing is currently half-typed.
     * Anything waiting in a composer on this phone is newer than a file, and overwriting it
     * would throw away the one thing a draft exists to protect.
     */
    internal fun draftsToAdd(
        current: Map<String, String>,
        incoming: Map<String, String>
    ): Map<String, String> =
        incoming.filter { (id, text) -> text.isNotBlank() && current[id].isNullOrBlank() }

    /**
     * The threads to put away again: archived in the backup, and new to this phone. One already
     * here is in the inbox because someone wrote, or because it was wanted there.
     */
    internal fun archivesToAdd(here: Collection<String>, payload: BackupPayload): List<String> {
        val present = here.toSet()
        val restored = payload.conversations.map { it.id }.toSet()
        return payload.archived.filter { it in restored && it !in present }
    }

    private fun tidy(list: List<String>): List<String> =
        list.map { it.trim() }.filter { it.isNotEmpty() }.distinct()

    private fun plural(n: Int, one: String, many: String = one + "s"): String =
        "$n " + if (n == 1) one else many

    private fun joinNaturally(parts: List<String>): String = when (parts.size) {
        0 -> ""
        1 -> parts[0]
        2 -> parts[0] + " and " + parts[1]
        else -> parts.dropLast(1).joinToString(", ") + " and " + parts.last()
    }
}
