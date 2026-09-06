package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * In-memory + encrypted-on-disk repository of all conversations. Safe to call
 * from the UI thread, a coroutine, or a BroadcastReceiver — writes are synchronized
 * and persisted to [SecureStore] as encrypted JSON. Every mutation produces fresh
 * immutable objects so Compose reliably recomposes.
 *
 * ## One file per conversation
 *
 * Everything used to live as a single JSON string under one preferences key, which meant
 * every arriving text, every delivery report and every read-flag flip re-encrypted and
 * rewrote the entire archive — 8 375 messages on the install this is developed against, to
 * record one. Threads now sit in [SecureStore.records], one encrypted file each, so a write
 * costs the size of the thread it changed.
 *
 * The whole archive is still held in memory and still handed to the UI as one
 * [StateFlow] of [Conversation]; only what reaches the disk on a change is different. That
 * was deliberate — a lazily-loaded store would have rippled through every screen, and the
 * cost being paid was the writing, not the holding.
 *
 * Migration from the old single blob happens once, in [load], and is described there.
 */
object MessageStore {

    /**
     * The old single-blob archive. Read once by [load], then deleted — see [migrate].
     * Internal rather than private only so the debug rig can put a v1 store back and make
     * the migration run again; nothing in `src/main` writes it except [persist].
     */
    internal const val LEGACY_KEY = "conversations_v1"

    /**
     * Which layout the archive on this phone is in. Absent means the single blob above;
     * [SCHEMA_RECORDS] means one file per conversation in [SecureStore.records].
     */
    internal const val SCHEMA_KEY = "archive_schema"
    private const val SCHEMA_RECORDS = "records_v1"

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val lock = Any()

    /** Guards against a second [load]. See the note there. */
    private var loaded = false

    /**
     * Whether writes go to [SecureStore.records] or back to the old single blob. False until
     * a migration has proved itself, which is the only reason the old path still exists.
     */
    private var writesRecords = false

    /**
     * Reads the archive into memory. Called from `VeilApp.onCreate`, which the platform runs
     * before any activity or receiver in the process, and defensively from each of those.
     *
     * **Only the first call does anything.** Every receiver used to re-read the whole store
     * from disk on every broadcast, overwriting the in-memory state that the UI and the other
     * receivers were sharing — harmless while it was one atomic blob read on the main thread,
     * and no longer worth relying on now that a read is a directory walk.
     *
     * ### The migration
     *
     * Runs at most once per install, and is arranged so that being killed part-way through
     * costs nothing:
     *
     *  1. Records are written from the old blob. An interrupted attempt leaves a partial
     *     directory, but the marker is not set, so the next launch starts over from the blob —
     *     which is still there.
     *  2. The directory is read back and checked against what went in.
     *  3. Only then is the marker set and the old blob deleted.
     *
     * If the check fails — a full disk is the realistic way — Echo keeps writing the old blob
     * and tries again next launch. The rule is that the single copy of someone's history is
     * never deleted until a second, readable copy has been proven to exist.
     */
    fun load() {
        synchronized(lock) {
            if (loaded) return
            loaded = true

            if (SecureStore.getString(SCHEMA_KEY) == SCHEMA_RECORDS) {
                writesRecords = true
                _conversations.value = readAll(SecureStore.records)
                return
            }

            val legacy = SecureStore.getString(LEGACY_KEY)
            if (legacy == null) {
                // A fresh install, or one whose records survived but whose marker did not.
                writesRecords = true
                _conversations.value = readAll(SecureStore.records)
                SecureStore.putString(SCHEMA_KEY, SCHEMA_RECORDS)
                return
            }

            val migration = migrate(legacy, SecureStore.records)
            _conversations.value = migration.conversations
            if (migration.recordsAuthoritative) {
                writesRecords = true
                SecureStore.putString(SCHEMA_KEY, SCHEMA_RECORDS)
            }
            if (migration.legacyCanBeDropped) SecureStore.remove(LEGACY_KEY)
        }
    }

    /** What [migrate] decided. See [load] for the order these are acted on in. */
    internal data class Migration(
        val conversations: List<Conversation>,
        /** Records hold the archive from now on, and writes should go there. */
        val recordsAuthoritative: Boolean,
        /** The old blob has been copied and verified, and is safe to delete. */
        val legacyCanBeDropped: Boolean
    )

    /**
     * Copies the old single-blob archive into one record per conversation and checks the
     * result. Pure but for the [records] it is handed, so the whole of it — including a
     * store with five thousand messages in it — is exercised from a unit test rather than
     * discovered on a phone holding the only copy of a history.
     *
     * The old [mergeByThreadKey] repair runs on the way through, since this is the last time
     * these conversations are read in the shape that needed it.
     */
    internal fun migrate(legacyJson: String, records: RecordStore): Migration {
        val stored = runCatching {
            json.decodeFromString(ListSerializer(Conversation.serializer()), legacyJson)
        }.getOrNull()
        // Unreadable, so there is nothing to carry across — but also nothing that says the
        // bytes are worthless to a later build. Move to records and leave the blob alone,
        // where before the first arriving text would simply have written over it.
        if (stored == null) return Migration(emptyList(), recordsAuthoritative = true, legacyCanBeDropped = false)

        val merged = mergeByThreadKey(stored).sortedByDescending { it.lastTimestamp }
        val written = runCatching {
            records.clear()  // an interrupted earlier attempt, if there was one
            merged.forEach { records.write(it.id, encode(it)) }
        }.isSuccess
        if (!written) return Migration(merged, recordsAuthoritative = false, legacyCanBeDropped = false)

        val readBack = readAll(records)
        val intact = readBack.size == merged.size &&
            readBack.map { it.id }.toSet() == merged.map { it.id }.toSet() &&
            readBack.sumOf { it.messages.size } == merged.sumOf { it.messages.size }
        return Migration(merged, recordsAuthoritative = intact, legacyCanBeDropped = intact)
    }

    /**
     * Every conversation in [records], newest thread first.
     *
     * A record that will not decrypt or will not parse is skipped and left on disk — see
     * [RecordStore.readAll]. It stays out of the app's way without being destroyed, which is
     * the only safe thing to do with bytes that might still be someone's messages.
     */
    internal fun readAll(records: RecordStore): List<Conversation> =
        records.readAll().records.values
            .mapNotNull { bytes ->
                runCatching {
                    json.decodeFromString(Conversation.serializer(), bytes.toString(Charsets.UTF_8))
                }.getOrNull()
            }
            .sortedByDescending { it.lastTimestamp }

    /**
     * Collapses threads that resolve to the same person into one, for stores written before
     * thread ids were normalised. Messages are combined (dropping duplicates), re-pointed at
     * the surviving thread and put back in chronological order.
     */
    internal fun mergeByThreadKey(stored: List<Conversation>): List<Conversation> {
        val byKey = LinkedHashMap<String, Conversation>()
        // Oldest first, so the thread the user has had longest keeps its place in the list.
        for (convo in stored.sortedBy { it.lastTimestamp }) {
            val id = conversationId(convo.channel, convo.title)
            val existing = byKey[id]
            byKey[id] = if (existing == null) {
                convo.copy(id = id, messages = convo.messages.toMutableList())
            } else {
                val combined = existing.messages.toMutableList()
                val seen = HashSet<String>(combined.size * 2)
                combined.forEach { seen.add(fingerprint(it.body, it.timestamp, it.incoming)) }
                convo.messages.forEach { m ->
                    if (seen.add(fingerprint(m.body, m.timestamp, m.incoming))) combined.add(m)
                }
                existing.copy(title = preferredAddress(existing.title, convo.title), messages = combined)
            }
        }
        return byKey.values.map { convo ->
            val messages = convo.messages
                .map { if (it.conversationId == convo.id) it else it.copy(conversationId = convo.id) }
                .sortedBy { it.timestamp }
                .toMutableList()
            convo.copy(messages = messages)
        }
    }

    /**
     * Between two spellings of one number, the one carrying more digits wins — it's the form
     * that still dials correctly from anywhere, since the shorter one is usually missing a
     * country code. This is the address replies are sent to, so it's worth keeping the good one.
     */
    private fun preferredAddress(current: String, candidate: String): String =
        if (PhoneNumbers.digits(candidate).length > PhoneNumbers.digits(current).length) candidate else current

    /**
     * What "the same message" means when deciding whether an import is a duplicate: the body,
     * the moment and the direction. Pre-computed into a set per thread, because an import of
     * a phone's whole history against a thread of thousands is otherwise a comparison for
     * every pair, and that quadratic is what the 2 000-message import cap existed to hide.
     */
    private fun fingerprint(body: String, timestamp: Long, incoming: Boolean): String =
        "$timestamp|$incoming|$body"

    private fun encode(convo: Conversation): ByteArray =
        json.encodeToString(Conversation.serializer(), convo).toByteArray(Charsets.UTF_8)

    /**
     * Writes the conversations that just changed, and nothing else.
     *
     * A store that has not finished migrating still writes the old single blob, which is the
     * whole archive — see [load]. Once records are authoritative this touches only the threads
     * named, which is the point of the session that introduced them.
     *
     * A failed write is swallowed, as it always has been: the alternative is throwing out of a
     * broadcast receiver on an arriving text, and there is nowhere in the UI yet that could
     * say what went wrong. The message stays in memory and the next change to that thread
     * writes it again.
     */
    private fun persist(changed: Collection<Conversation>) {
        if (!writesRecords) {
            runCatching {
                SecureStore.putString(
                    LEGACY_KEY,
                    json.encodeToString(ListSerializer(Conversation.serializer()), _conversations.value)
                )
            }
            return
        }
        changed.forEach { convo -> runCatching { SecureStore.records.write(convo.id, encode(convo)) } }
    }

    private fun persist(changed: Conversation) = persist(listOf(changed))

    /** Removes a conversation's record. The blob path has nothing to remove — it rewrites. */
    private fun forget(conversationId: String) {
        if (!writesRecords) {
            persist(emptyList())
            return
        }
        runCatching { SecureStore.records.delete(conversationId) }
    }

    fun conversation(id: String): Conversation? = _conversations.value.firstOrNull { it.id == id }

    /**
     * The identity of a thread. Keyed on the *normalised* number, not the raw text: the same
     * person reaches us as "+919876543210" from the carrier and as "9876543210" from the address
     * book, and keying on the spelling gave them one thread per format — outgoing messages landed
     * in one, their replies in the other. [PhoneNumbers.key] collapses both to the same identity
     * and leaves alphanumeric senders ("VM-ALERTS") on their text.
     */
    fun conversationId(channel: Channel, address: String): String =
        channel.name + ":" + PhoneNumbers.key(address)

    /** Records an inbound message (SMS), creating the thread if needed. Arrives unread. */
    fun addIncoming(
        channel: Channel,
        address: String,
        body: String,
        timestamp: Long,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) = append(
        channel, address, body, timestamp,
        incoming = true, status = MsgStatus.NONE, read = false, subscriptionId = subscriptionId
    )

    /** Records an outgoing message into an existing thread. Returns the new message id. */
    fun addOutgoing(conversationId: String, body: String, status: MsgStatus = MsgStatus.NONE): String? {
        val convo = conversation(conversationId) ?: return null
        return append(convo.channel, convo.title, body, System.currentTimeMillis(), incoming = false, status = status)
    }

    /** Records an outgoing message to an address, creating the thread if needed. Returns the message id. */
    fun addOutgoing(
        channel: Channel,
        address: String,
        body: String,
        status: MsgStatus,
        subscriptionId: Int = NO_SUBSCRIPTION
    ): String = append(
        channel, address, body, System.currentTimeMillis(),
        incoming = false, status = status, subscriptionId = subscriptionId
    )

    /** The message with this id, wherever it lives. Used by the send pipeline to retry one. */
    fun message(messageId: String): Message? =
        _conversations.value.firstNotNullOfOrNull { convo ->
            convo.messages.firstOrNull { it.id == messageId }
        }

    /**
     * Bulk-imports many messages in a single pass, writing only the threads it changed.
     * Duplicates (same body + timestamp + direction in a thread) are skipped, so it's
     * safe to run repeatedly. Returns how many new messages were added.
     */
    fun importBatch(items: List<ImportItem>): Int {
        synchronized(lock) {
            val result = mergeImports(_conversations.value, items)
            if (result.added > 0) {
                _conversations.value = result.conversations
                persist(result.conversations.filter { it.id in result.touched })
            }
            return result.added
        }
    }

    /**
     * The outcome of [mergeImports]: the combined threads, how many messages were new, and
     * which threads that landed in — the last so an import writes those and leaves the rest
     * of the archive on disk untouched.
     */
    internal data class MergeResult(
        val conversations: List<Conversation>,
        val added: Int,
        val touched: Set<String> = emptySet()
    )

    /**
     * The merge behind [importBatch], as a pure function so it can be exercised without a
     * `SecureStore` — which needs an Android context, and this code writes to a store holding
     * the only copy of a history. Restoring a backup runs through here too, so it is worth
     * being able to prove what it does.
     *
     * Never destructive: existing threads and messages are carried over untouched, and an
     * incoming item is dropped when the same body, timestamp and direction is already
     * present in its thread. Running the same import twice therefore changes nothing.
     */
    internal fun mergeImports(current: List<Conversation>, items: List<ImportItem>): MergeResult {
        val map = LinkedHashMap<String, Conversation>()
        current.forEach { map[it.id] = it.copy(messages = it.messages.toMutableList()) }
        val seen = HashMap<String, HashSet<String>>()
        val touched = LinkedHashSet<String>()
        var added = 0
        for (item in items) {
            val id = conversationId(item.channel, item.address)
            val existing = map[id]
            // copy() shares the same messages list, so appending below still lands in the map.
            val convo = when {
                existing == null ->
                    Conversation(id, item.address, item.channel, mutableListOf()).also { map[id] = it }
                preferredAddress(existing.title, item.address) != existing.title ->
                    existing.copy(title = item.address).also { map[id] = it; touched.add(id) }
                else -> existing
            }
            val fingerprints = seen.getOrPut(id) {
                HashSet<String>(convo.messages.size * 2).also { set ->
                    convo.messages.forEach { set.add(fingerprint(it.body, it.timestamp, it.incoming)) }
                }
            }
            if (fingerprints.add(fingerprint(item.body, item.timestamp, item.incoming))) {
                convo.messages.add(
                    Message(
                        id = UUID.randomUUID().toString(),
                        conversationId = id,
                        body = item.body,
                        timestamp = item.timestamp,
                        incoming = item.incoming,
                        channel = item.channel,
                        // A restored message carries its own delivery state and read flag.
                        // The SMS importer supplies neither, and keeps the old behaviour:
                        // anything it has already sent is, by definition, sent.
                        status = item.status ?: if (item.incoming) MsgStatus.NONE else MsgStatus.SENT,
                        read = item.read
                    )
                )
                touched.add(id)
                added++
            }
        }
        return MergeResult(map.values.sortedByDescending { it.lastTimestamp }, added, touched)
    }

    /** Permanently removes an entire conversation (and all its messages) from the encrypted store. */
    fun deleteConversation(conversationId: String) {
        synchronized(lock) {
            val current = _conversations.value
            val updated = current.filterNot { it.id == conversationId }
            if (updated.size != current.size) {
                _conversations.value = updated
                forget(conversationId)
            }
        }
    }

    /**
     * Permanently removes a single message. If it was the last message in its thread,
     * the now-empty conversation is removed too. Returns true if anything changed.
     */
    fun deleteMessage(conversationId: String, messageId: String): Boolean {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return false
            val convo = current[idx]
            val remaining = convo.messages.filterNot { it.id == messageId }
            if (remaining.size == convo.messages.size) return false
            val updated = current.toMutableList()
            val trimmed = if (remaining.isEmpty()) null else convo.copy(messages = remaining.toMutableList())
            if (trimmed == null) updated.removeAt(idx) else updated[idx] = trimmed
            _conversations.value = updated.sortedByDescending { it.lastTimestamp }
            if (trimmed == null) forget(conversationId) else persist(trimmed)
            return true
        }
    }

    /**
     * Records what the radio just said about a message, without ever walking its state
     * backwards. Called once per part per report, from [com.veil.messages.sms.SmsStatusReceiver].
     *
     * See [nextStatus] for why this is not a plain assignment.
     */
    fun advanceStatus(messageId: String, reported: MsgStatus) {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { convo -> convo.messages.any { it.id == messageId } }
            if (idx < 0) return
            val convo = current[idx]
            val at = convo.messages.indexOfFirst { it.id == messageId }
            val next = nextStatus(convo.messages[at].status, reported)
            if (next == convo.messages[at].status) return
            val msgs = convo.messages.toMutableList()
            msgs[at] = msgs[at].copy(status = next)
            val changed = convo.copy(messages = msgs)
            _conversations.value = current.toMutableList().also { it[idx] = changed }
            persist(changed)
        }
    }

    /**
     * Which state a message ends up in when the radio reports [reported] about a message
     * currently showing [current].
     *
     * A long message is sent as several parts and each one reports separately, twice — once
     * when it leaves the phone and again when the recipient's handset acknowledges it. Those
     * eight or so broadcasts arrive in whatever order the network hands them over, so simply
     * assigning the newest one lets part three's "sent" overwrite part one's "delivered", and
     * the bubble flickers backwards. Hence:
     *
     *  - **A failure anywhere wins.** One part that never arrived means the message the
     *    recipient can read is not the message that was typed. Saying "Sent" would be a lie.
     *  - **A retry wins too.** [MsgStatus.SENDING] is only ever reported by the user pressing
     *    resend, which deliberately starts the story over — including out of Failed.
     *  - **Otherwise the state only ever moves forward** along the enum's order.
     */
    internal fun nextStatus(current: MsgStatus, reported: MsgStatus): MsgStatus = when {
        reported == MsgStatus.SENDING -> MsgStatus.SENDING
        reported == MsgStatus.FAILED || current == MsgStatus.FAILED -> MsgStatus.FAILED
        else -> maxOf(current, reported)
    }

    /**
     * Marks every incoming message in a thread as read. Called when the user opens the chat.
     * Returns true if anything changed (so callers can avoid a needless persist/recompose).
     */
    fun markRead(conversationId: String): Boolean {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return false
            val convo = current[idx]
            if (!convo.hasUnread) return false
            val msgs = convo.messages.map { if (it.incoming && !it.read) it.copy(read = true) else it }
            val changed = convo.copy(messages = msgs.toMutableList())
            _conversations.value = current.toMutableList().also { it[idx] = changed }
            persist(changed)
            return true
        }
    }

    /**
     * Marks the thread for [address] as read. Used by the notification's "Mark as read"
     * action, where the sender's number is all we have. Falls back to a normalised number
     * match in case the stored thread was created from a differently-formatted address.
     */
    fun markReadForAddress(channel: Channel, address: String): Boolean {
        val exact = conversationId(channel, address)
        if (conversation(exact) != null) return markRead(exact)
        val match = _conversations.value.firstOrNull {
            it.channel == channel && PhoneNumbers.matches(it.title, address)
        } ?: return false
        return markRead(match.id)
    }

    /**
     * The SIM a reply to [address] should go out on. Used by the notification's reply field,
     * where the sender's number is all we have. Same fallback as [markReadForAddress]: an exact
     * thread first, then any thread that resolves to the same person.
     */
    fun replySubscriptionIdFor(channel: Channel, address: String): Int {
        val convo = conversation(conversationId(channel, address))
            ?: _conversations.value.firstOrNull {
                it.channel == channel && PhoneNumbers.matches(it.title, address)
            }
        return convo?.replySubscriptionId ?: NO_SUBSCRIPTION
    }

    /**
     * Marks a thread as unread by un-reading its most recent incoming message, so the
     * blue dot reappears. No-op if the thread has no incoming messages. Returns true if changed.
     */
    fun markUnread(conversationId: String): Boolean {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return false
            val convo = current[idx]
            val lastIncoming = convo.messages.filter { it.incoming }.maxByOrNull { it.timestamp } ?: return false
            if (!lastIncoming.read) return false
            val msgs = convo.messages.map { if (it.id == lastIncoming.id) it.copy(read = false) else it }
            val changed = convo.copy(messages = msgs.toMutableList())
            _conversations.value = current.toMutableList().also { it[idx] = changed }
            persist(changed)
            return true
        }
    }

    private fun append(
        channel: Channel,
        address: String,
        body: String,
        timestamp: Long,
        incoming: Boolean,
        status: MsgStatus,
        read: Boolean = true,
        subscriptionId: Int = NO_SUBSCRIPTION
    ): String {
        synchronized(lock) {
            val id = conversationId(channel, address)
            val msg = Message(
                id = UUID.randomUUID().toString(),
                conversationId = id,
                body = body,
                timestamp = timestamp,
                incoming = incoming,
                channel = channel,
                status = status,
                read = read,
                subscriptionId = subscriptionId
            )
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == id }
            val changed: Conversation
            val updated: List<Conversation> = if (idx >= 0) {
                val convo = current[idx]
                val isDuplicate = convo.messages.any {
                    it.body == body && it.timestamp == timestamp && it.incoming == incoming
                }
                if (isDuplicate) return msg.id
                val msgs = (convo.messages + msg).toMutableList()
                // A thread first created from a bare number upgrades to the full international
                // form the moment the carrier delivers one.
                val title = preferredAddress(convo.title, address)
                changed = convo.copy(title = title, messages = msgs)
                current.toMutableList().also { it[idx] = changed }
            } else {
                changed = Conversation(id, address, channel, mutableListOf(msg))
                current + changed
            }
            _conversations.value = updated.sortedByDescending { it.lastTimestamp }
            persist(changed)
            return msg.id
        }
    }
}
