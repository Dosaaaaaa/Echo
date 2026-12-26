package com.veil.messages.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.util.UUID
import kotlin.math.abs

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
 *
 * ## The archive is not always open
 *
 * Since S07 the record key is unwrapped from the passcode and held only while Echo is
 * unlocked, which is a small part of the day. Everything that changes the store from outside
 * the app — a text arriving, a reply sent from the notification shade, a delivery report, a
 * thread marked read from the shade — can therefore land with nowhere to write.
 *
 * None of those callers is asked to care. Each mutation below checks whether the archive is
 * open and, if it is not, seals what happened into the [Spool] instead; [onUnlocked] replays
 * the queue in order at the next passcode entry. The alternative was to let a locked phone
 * drop an arriving text, and Echo's copy of a text is the only copy there is.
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

    /** Whether the record files are the archive. True for good once the old blob has been split up. */
    fun isInRecords(): Boolean = SecureStore.getString(SCHEMA_KEY) == SCHEMA_RECORDS

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _conversations = MutableStateFlow<List<Conversation>>(emptyList())
    val conversations: StateFlow<List<Conversation>> = _conversations.asStateFlow()

    private val lock = Any()

    /**
     * Whether what is in memory is the archive. Only ever changed under [lock].
     *
     * Not the same question as whether the key is open. An unlock opens the key first and then
     * spends a second or more reading, on a background thread, while the main thread carries on
     * delivering texts. A text filed in that gap would land in an empty store, start its thread
     * again with one message in it, and write that over the record holding the whole history.
     * So everything that changes the archive asks [isOpen], and what arrives early is spooled.
     */
    @Volatile
    private var loaded = false

    /** Whether the archive is here to be read and written: its key open, and its threads loaded. */
    val isOpen: Boolean get() = loaded && ArchiveKey.isOpen

    /**
     * Whether writes go to [SecureStore.records] or back to the old single blob. False until
     * a migration has proved itself, which is the only reason the old path still exists.
     */
    private var writesRecords = false

    /**
     * Reads the archive into memory on a phone with no passcode in front of it. Called from
     * `VeilApp.onCreate`, which the platform runs before any activity or receiver in the
     * process, and defensively from each of those. Behind a passcode this does nothing:
     * [onUnlocked] is the only way in, or a receiver could start a second read beside it.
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
            if (loaded || ArchiveKey.isProtected() || !ArchiveKey.isOpen) return
            _conversations.value = readArchive()
            loaded = true
        }
    }

    /**
     * The archive as it is on disk, migrating it first if it is still in the old shape.
     *
     * Slow, and safe to run without [lock]: nothing writes to the archive until [loaded].
     */
    private fun readArchive(): List<Conversation> {
        if (SecureStore.getString(SCHEMA_KEY) == SCHEMA_RECORDS) {
            writesRecords = true
            return readAll(SecureStore.records)
        }

        val legacy = SecureStore.getString(LEGACY_KEY)
        if (legacy == null) {
            // A fresh install, or one whose records survived but whose marker did not.
            writesRecords = true
            SecureStore.putString(SCHEMA_KEY, SCHEMA_RECORDS)
            return readAll(SecureStore.records)
        }

        val migration = migrate(legacy, SecureStore.records)
        if (migration.recordsAuthoritative) {
            writesRecords = true
            SecureStore.putString(SCHEMA_KEY, SCHEMA_RECORDS)
        }
        if (migration.legacyCanBeDropped) SecureStore.remove(LEGACY_KEY)
        return migration.conversations
    }

    /**
     * Everything that happens the moment the passcode opens the archive: the records are read,
     * and whatever arrived while the phone was locked is replayed out of the [Spool] in the
     * order it happened.
     *
     * The replay is idempotent — a text lands through the same duplicate check the importer
     * and the backup restore use — so a drain interrupted half way costs a repeat and nothing
     * else.
     *
     * Runs on a background thread, and holds [lock] only once the reading is done, so that a
     * text or a lock arriving meanwhile waits for neither. Returns false if Echo was locked
     * again before it finished, in which case nothing it read is kept.
     *
     * Draining under the lock is what closes the gap at the end: a text either reached the
     * queue before this and is filed by it, or finds the archive open and files itself.
     */
    fun onUnlocked(): Boolean {
        val keys = ArchiveKey.keys() ?: return false
        val read = if (loaded) null else readArchive()
        synchronized(lock) {
            if (ArchiveKey.keys() !== keys) return false
            if (!loaded) {
                _conversations.value = read ?: return false
                loaded = true
            }
            // Before the drain, so that a delivery report for a deleted message finds it.
            Trash.load()
            SpoolKeys.opener()?.let { opener -> SecureStore.spool.drain(opener, ::replay) }
            // After the drain, never before: making a new keypair here would orphan any entry
            // still sealed to the old one.
            SpoolKeys.ensure()
            return true
        }
    }

    /**
     * Closes the archive: the key and everything it opened, in one step.
     *
     * The key going away is what protects the disk; dropping the threads is what protects the
     * process. Holding eight thousand decrypted messages in a heap that outlives the lock screen
     * would make the passcode a formality for anyone able to read the process — and the whole
     * store is read back at the next unlock anyway.
     *
     * One step under [lock], because each half alone is a trap for a text being filed at that
     * moment: an open key over an emptied store writes over a thread's history, and a closed key
     * under a full one drops the text.
     */
    fun onLocked() {
        synchronized(lock) {
            ArchiveKey.lock()
            loaded = false
            _conversations.value = emptyList()
            Trash.onLocked()
        }
    }

    /**
     * Applies one queued change, and says whether it reached the disk.
     *
     * The return value is what lets the drain delete a queued entry only once the archive has
     * actually taken it. [persist] swallows a failed write everywhere else — deliberately,
     * since the alternative is throwing out of a broadcast receiver on an arriving text — and
     * the message stays in memory for the next change to that thread to write. That is fine
     * for a text that has just arrived and is on screen; it is not fine here, where the queued
     * copy is the *only* durable one and deleting it after a swallowed failure would lose the
     * message outright. Same rule as everywhere else in this file: never delete the one copy
     * until a second is proved.
     *
     * An outgoing message keeps the id it was sent under: its delivery reports were addressed
     * to that id when the radio took it, and they can arrive long after.
     */
    internal fun replay(op: PendingOp): Boolean = synchronized(lock) {
        persistFailed = false
        apply(op)
        !persistFailed
    }

    private fun apply(op: PendingOp) {
        when (op) {
            is PendingOp.Incoming -> append(
                op.channel, op.address, op.body, op.at,
                incoming = true, status = MsgStatus.NONE, read = false,
                subscriptionId = op.subscriptionId
            )
            is PendingOp.Outgoing -> append(
                op.channel, op.address, op.body, op.at,
                incoming = false, status = op.status, read = true,
                subscriptionId = op.subscriptionId, id = op.messageId
            )
            is PendingOp.Status -> applyStatus(op.messageId, op.status, op.at)
            is PendingOp.MarkRead -> applyMarkRead(op.channel, op.address)
        }
    }

    /**
     * Queues [op] for the next unlock.
     *
     * False means there was nowhere to put it — no spool keypair, or the write failed — and
     * for an arriving text that is a message lost. There is nothing above this that could be
     * told: the callers are broadcast receivers running with the app closed, and the one place
     * that could show something is behind the passcode. So the honest description is that this
     * is the last line, and everything that could have made it fail is arranged for elsewhere:
     * the keypair is created at [SecureStore.init] rather than at the first unlock, precisely
     * so that an install upgrading into S07 has one before the first text arrives.
     */
    private fun spool(op: PendingOp): Boolean {
        val recipient = SpoolKeys.recipient() ?: return false
        return SecureStore.spool.add(recipient, op)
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
        // A closed archive has no key and, more to the point, no conversations in memory —
        // writing the blob path from here would put an empty archive over a full one.
        if (!isOpen) { persistFailed = true; return }
        if (!writesRecords) {
            runCatching {
                SecureStore.putString(
                    LEGACY_KEY,
                    json.encodeToString(ListSerializer(Conversation.serializer()), _conversations.value)
                )
            }.onFailure { persistFailed = true }
            return
        }
        changed.forEach { convo ->
            runCatching { SecureStore.records.write(convo.id, encode(convo)) }
                .onFailure { persistFailed = true }
        }
    }

    /**
     * Whether the last write attempted under [lock] failed. Only [replay] reads it, and it
     * clears it first — every other caller has always been allowed to swallow a failed write.
     */
    private var persistFailed = false

    private fun persist(changed: Conversation) = persist(listOf(changed))

    /** Removes a conversation's record. The blob path has nothing to remove — it rewrites. */
    private fun forget(conversationId: String) {
        if (!isOpen) { persistFailed = true; return }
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

    /**
     * Records an inbound message (SMS), creating the thread if needed. Arrives unread.
     *
     * With the archive locked the text is sealed into the [Spool] instead and filed at the
     * next unlock. The caller does not have to know which happened — but it is the reason this
     * no longer returns a message id: while locked there is no thread to put one in yet.
     */
    fun addIncoming(
        channel: Channel,
        address: String,
        body: String,
        timestamp: Long,
        subscriptionId: Int = NO_SUBSCRIPTION
    ) {
        Archived.onIncoming(conversationId(channel, address), address)
        synchronized(lock) {
            if (!isOpen) {
                spool(PendingOp.Incoming(channel, address, body, timestamp, subscriptionId))
                return
            }
            append(
                channel, address, body, timestamp,
                incoming = true, status = MsgStatus.NONE, read = false, subscriptionId = subscriptionId
            )
        }
    }

    /** Records an outgoing message into an existing thread. Returns the new message id. */
    fun addOutgoing(conversationId: String, body: String, status: MsgStatus = MsgStatus.NONE): String? {
        val convo = conversation(conversationId) ?: return null
        Archived.unarchive(conversationId)
        return append(convo.channel, convo.title, body, System.currentTimeMillis(), incoming = false, status = status)
    }

    /**
     * Records an outgoing message to an address, creating the thread if needed. Returns the
     * message id, which the send pipeline addresses its delivery reports to.
     *
     * A reply sent from the notification shade goes out with the archive locked, so the id is
     * minted here either way and the queued entry carries it. Otherwise the reports would
     * arrive naming a message that had not been given its name yet.
     */
    fun addOutgoing(
        channel: Channel,
        address: String,
        body: String,
        status: MsgStatus,
        subscriptionId: Int = NO_SUBSCRIPTION
    ): String {
        val now = System.currentTimeMillis()
        // Writing to someone takes their thread back out, muted or not.
        Archived.unarchive(conversationId(channel, address))
        synchronized(lock) {
            if (!isOpen) {
                val id = UUID.randomUUID().toString()
                spool(PendingOp.Outgoing(id, channel, address, body, now, status, subscriptionId))
                return id
            }
            return append(
                channel, address, body, now,
                incoming = false, status = status, subscriptionId = subscriptionId
            )
        }
    }

    /** The message with this id, wherever it lives. Used by the send pipeline to retry one. */
    fun message(messageId: String): Message? =
        _conversations.value.firstNotNullOfOrNull { convo ->
            convo.messages.firstOrNull { it.id == messageId }
        }

    /**
     * Bulk-imports many messages in a single pass, writing only the threads it changed.
     * Duplicates (same body + timestamp + direction in a thread) are skipped, so it's
     * safe to run repeatedly. Returns how many messages were new, or got a star back.
     */
    fun importBatch(items: List<ImportItem>): Int {
        synchronized(lock) {
            // An import can outlast the unlock it was started under. It is run again by hand.
            if (!isOpen) return 0
            val result = mergeImports(_conversations.value, items)
            if (result.added > 0) {
                _conversations.value = result.conversations
                persist(result.conversations.filter { it.id in result.touched })
            }
            return result.added
        }
    }

    /**
     * As [importBatch], for the texts in the phone's own store. Returns how many of them were new
     * here, going by [newToEcho] and not by the exact time.
     *
     * One that is later than its whole thread takes the thread back out of the archive, as it would
     * have by arriving here. Echo may have been gone for a while: uninstalled, then restored with a
     * chat put away again that somebody has written in since, and nobody would look for it there.
     */
    fun importFromPhone(texts: List<ImportItem>): Int = synchronized(lock) {
        val before = _conversations.value
        val new = newToEcho(before, texts)
        val added = importBatch(new)
        if (added > 0) laterThanHere(before, new).forEach {
            val thread = conversationId(it.channel, it.address)
            if (it.incoming) Archived.onIncoming(thread, it.address) else Archived.unarchive(thread)
        }
        added
    }

    /** Those of [texts] that come after everything already in their thread. */
    internal fun laterThanHere(current: List<Conversation>, texts: List<ImportItem>): List<ImportItem> {
        val ends = current.associate { it.id to it.lastTimestamp }
        return texts.filter { text ->
            val end = ends[conversationId(text.channel, text.address)]
            end != null && text.timestamp > end
        }
    }

    /** The [texts] from the phone's store that Echo does not have yet. */
    internal fun newToEcho(current: List<Conversation>, texts: List<ImportItem>): List<ImportItem> {
        val here = alreadyHere(current, texts)
        return texts.filterIndexed { i, _ -> i !in here }
    }

    /**
     * The [texts] of a backup, each under the time this phone has for it, if it has it.
     *
     * Echo wrote the backup, so the exact time should do, and it does unless the phone's own texts
     * were imported first. Then the copies here are the phone's, under the phone's times, and
     * every text the two had both kept used to come back a second time beside its copy.
     */
    internal fun datedAsHere(current: List<Conversation>, texts: List<ImportItem>): List<ImportItem> {
        val here = alreadyHere(current, texts)
        return texts.mapIndexed { i, text -> here[i]?.let { text.copy(timestamp = it.timestamp) } ?: text }
    }

    /** How far apart the phone and Echo may have dated one text. See [alreadyHere]. */
    private const val SAME_TEXT_MS = 5 * 60_000L

    /**
     * Which of [texts] Echo already has: the place of each in the list, and the message that is it.
     *
     * Echo and the phone's own store keep different times for one text, so going by "same body,
     * same time" took its copy for another message and put it in the thread a second time. A text
     * sent from here while some other app is the default is written into the phone's store by the
     * phone itself, when the network accepts it, a few seconds after Echo kept it. A received one
     * is dated there by its arrival, and here by [ImportItem.sentAt].
     *
     * So either of a text's times will do for an exact match, and what is left is paired with
     * the nearest message that says the same thing in the same direction. A message answers for one
     * text only, or somebody who wrote "ok" twice would be left with one.
     */
    private fun alreadyHere(current: List<Conversation>, texts: List<ImportItem>): Map<Int, Message> {
        val here = HashMap<Triple<String, Boolean, String>, MutableList<Message>>()
        current.forEach { thread ->
            thread.messages.forEach {
                here.getOrPut(Triple(thread.id, it.incoming, it.body)) { ArrayList() }.add(it)
            }
        }

        class Match(val text: Int, val message: Message, val apart: Long)
        val matches = texts.flatMapIndexed { i, text ->
            val times = listOfNotNull(text.timestamp, text.sentAt.takeIf { it > 0 })
            here[Triple(conversationId(text.channel, text.address), text.incoming, text.body)].orEmpty()
                .map { message -> Match(i, message, times.minOf { abs(it - message.timestamp) }) }
                .filter { it.apart <= SAME_TEXT_MS }
        }.sortedBy { it.apart }

        val known = HashMap<Int, Message>()
        val answered = HashSet<String>()
        matches.forEach {
            if (it.apart == 0L || (it.text !in known && it.message.id !in answered)) {
                known.putIfAbsent(it.text, it.message)
                answered += it.message.id
            }
        }
        return known
    }

    /**
     * The outcome of [mergeImports]: the combined threads, how many messages were new or got a
     * star back, and which threads that landed in — the last so an import writes those and
     * leaves the rest of the archive on disk untouched.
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
     *
     * A dropped item leaves its star behind. It is the same message, and somebody marked it to be
     * found again: dropping the star with it lost every one that was on a text the phone had too.
     */
    internal fun mergeImports(current: List<Conversation>, items: List<ImportItem>): MergeResult {
        val map = LinkedHashMap<String, Conversation>()
        current.forEach { map[it.id] = it.copy(messages = it.messages.toMutableList()) }
        val seen = HashMap<String, HashMap<String, Int>>()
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
            val places = seen.getOrPut(id) {
                HashMap<String, Int>(convo.messages.size * 2).also { found ->
                    convo.messages.forEachIndexed { i, m ->
                        found.putIfAbsent(fingerprint(m.body, m.timestamp, m.incoming), i)
                    }
                }
            }
            val here = places.putIfAbsent(
                fingerprint(item.body, item.timestamp, item.incoming), convo.messages.size
            )
            if (here == null) {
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
                        read = item.read,
                        starred = item.starred
                    )
                )
                touched.add(id)
                added++
            } else if (item.starred && !convo.messages[here].starred) {
                convo.messages[here] = convo.messages[here].copy(starred = true)
                touched.add(id)
                added++
            }
        }
        return MergeResult(map.values.sortedByDescending { it.lastTimestamp }, added, touched)
    }

    /**
     * Removes an entire conversation from the encrypted store, for good. The app deletes through
     * [Trash.delete], which keeps a copy first; this is for the developer tools.
     */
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
     * Removes messages from a thread, and the thread with them if that was all it held. Only
     * [Trash.delete] should be calling this: what it removes is gone unless a copy was kept.
     */
    fun deleteMessages(conversationId: String, messageIds: Set<String>) {
        synchronized(lock) {
            val current = _conversations.value
            val convo = current.firstOrNull { it.id == conversationId } ?: return
            val remaining = convo.messages.filterNot { it.id in messageIds }
            if (remaining.size == convo.messages.size) return
            val others = current.filterNot { it.id == conversationId }
            if (remaining.isEmpty()) {
                _conversations.value = others
                forget(conversationId)
            } else {
                val trimmed = convo.copy(messages = remaining.toMutableList())
                _conversations.value = (others + trimmed).sortedByDescending { it.lastTimestamp }
                persist(trimmed)
            }
        }
    }

    /**
     * Puts deleted messages back where they came from, and says whether that reached the disk.
     *
     * The answer matters for the same reason it does in [replay]: the caller is about to delete
     * the only other copy. On a failure nothing changes here either, so what is on screen goes
     * on matching what is stored.
     */
    fun putBack(deleted: Conversation): Boolean = synchronized(lock) {
        val before = _conversations.value
        val after = mergeBack(before, deleted)
        _conversations.value = after
        persistFailed = false
        persist(after.first { it.id == deleted.id })
        if (persistFailed) _conversations.value = before
        !persistFailed
    }

    /**
     * [current] with [deleted]'s messages back in their thread, which is started again if it is
     * gone. Unlike [mergeImports] the messages return as they were, ids, SIM and all: the radio
     * may still be about to report on one of them by name.
     *
     * The thread may have moved on in the meantime. Whatever has arrived since stays, and a
     * message somehow in both places comes back once.
     */
    internal fun mergeBack(current: List<Conversation>, deleted: Conversation): List<Conversation> {
        val existing = current.firstOrNull { it.id == deleted.id }
            ?: return (current + deleted).sortedByDescending { it.lastTimestamp }
        val ids = existing.messages.map { it.id }.toSet()
        val seen = existing.messages.map { fingerprint(it.body, it.timestamp, it.incoming) }.toSet()
        val returning = deleted.messages.filter {
            it.id !in ids && fingerprint(it.body, it.timestamp, it.incoming) !in seen
        }
        val whole = existing.copy(
            title = preferredAddress(existing.title, deleted.title),
            messages = (existing.messages + returning).sortedBy { it.timestamp }.toMutableList()
        )
        return (current.filterNot { it.id == deleted.id } + whole).sortedByDescending { it.lastTimestamp }
    }

    /** Stars messages, or takes the stars off. */
    fun setStarred(conversationId: String, messageIds: Set<String>, starred: Boolean) {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
            if (idx < 0) return
            val changed = current[idx].copy(
                messages = current[idx].messages.map { if (it.id in messageIds) it.copy(starred = starred) else it }
                    .toMutableList()
            )
            if (changed == current[idx]) return
            _conversations.value = current.toMutableList().also { it[idx] = changed }
            persist(changed)
        }
    }

    /**
     * Records what the radio just said about a message, without ever walking its state
     * backwards. Called once per part per report, from [com.veil.messages.sms.SmsStatusReceiver].
     *
     * See [nextStatus] for why this is not a plain assignment.
     */
    fun advanceStatus(messageId: String, reported: MsgStatus) {
        // A delivery report can land minutes later, in a cold process, with the phone locked —
        // which is the normal case, not the unusual one. Queued, it reaches the message at the
        // next unlock; nextStatus still refuses to walk anything backwards when it does.
        synchronized(lock) {
            if (!isOpen) {
                spool(PendingOp.Status(messageId, reported, System.currentTimeMillis()))
                return
            }
            applyStatus(messageId, reported, System.currentTimeMillis())
        }
    }

    /** [advanceStatus] with the queueing decision already made. Also the replay path. */
    private fun applyStatus(messageId: String, reported: MsgStatus, at: Long) {
        synchronized(lock) {
            val current = _conversations.value
            val idx = current.indexOfFirst { convo -> convo.messages.any { it.id == messageId } }
            if (idx < 0) {
                Trash.advanceStatus(messageId, reported)
                return
            }
            val convo = current[idx]
            val which = convo.messages.indexOfFirst { it.id == messageId }
            val next = nextStatus(convo.messages[which].status, reported)
            if (next == convo.messages[which].status) return
            val msgs = convo.messages.toMutableList()
            msgs[which] = msgs[which].reported(next, at)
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
        // Mark as read is a shade button, so this runs locked more often than not.
        synchronized(lock) {
            if (!isOpen) {
                return spool(PendingOp.MarkRead(channel, address, System.currentTimeMillis()))
            }
            return applyMarkRead(channel, address)
        }
    }

    /** [markReadForAddress] with the queueing decision already made. Also the replay path. */
    private fun applyMarkRead(channel: Channel, address: String): Boolean {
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
     *
     * A locked archive knows no threads and so answers [NO_SUBSCRIPTION]. That would have sent
     * every shade reply out on the wrong line of a dual-SIM phone, which is why the arriving
     * text's subscription id now travels on the notification itself — see
     * [com.veil.messages.util.Notifications.notifyMessage]. This stays as the fallback for a
     * notification posted by an older build.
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
        subscriptionId: Int = NO_SUBSCRIPTION,
        /** Only supplied by a replay, where the message was named before it was stored. */
        id: String = UUID.randomUUID().toString()
    ): String {
        synchronized(lock) {
            val conversationId = conversationId(channel, address)
            val msg = Message(
                id = id,
                conversationId = conversationId,
                body = body,
                timestamp = timestamp,
                incoming = incoming,
                channel = channel,
                status = status,
                read = read,
                subscriptionId = subscriptionId
            )
            val current = _conversations.value
            val idx = current.indexOfFirst { it.id == conversationId }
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
                changed = Conversation(conversationId, address, channel, mutableListOf(msg))
                current + changed
            }
            _conversations.value = updated.sortedByDescending { it.lastTimestamp }
            persist(changed)
            return msg.id
        }
    }
}
