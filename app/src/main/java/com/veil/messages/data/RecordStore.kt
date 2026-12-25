package com.veil.messages.data

import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * A directory of independently encrypted records, keyed by a string id.
 *
 * Written for the message archive, which until now lived as one JSON string under one
 * `EncryptedSharedPreferences` key: every arriving text, every delivery report and every
 * read-flag flip re-encrypted and rewrote *every* conversation on the phone. On the install
 * this is developed against that is 8 375 messages re-encrypted to record one. Here a
 * conversation is one file, so a write costs the size of that thread and nothing else.
 *
 * Values are [ByteArray], not [String]. S14 stores the parts of a picture message here, and a
 * store that can only hold text would force base64 around every JPEG — a third more bytes to
 * encrypt and decrypt for nothing.
 *
 * ## What a record file looks like
 *
 * ```
 * byte  0        format version (1)
 * bytes 1..12    GCM nonce, fresh per write
 * bytes 13..     AES-256-GCM ciphertext, 16-byte tag appended, of:
 *                   2 bytes  big-endian length of the id
 *                   n bytes  the id, UTF-8
 *                   the rest the value
 * ```
 *
 * **The record carries its own id.** That is what lets [readAll] hand back a map without the
 * file names having to be reversible — and the file names deliberately are not, see below. It
 * also means a record moved into another record's slot is caught: [read] checks the id it
 * decrypted against the one it was asked for.
 *
 * ## The file name is a salted hash of the id
 *
 * A conversation's id is `SMS:9900012345` — a phone number. File names are not encrypted by
 * anything, so naming records after their ids would print the address book of everyone the
 * user has ever texted into a directory listing. A plain hash would not help much either:
 * ten digits is a space you can exhaust on a laptop. So the name is
 * `SHA-256(salt || id)`, with a random per-install salt — without it the listing is a set of
 * unrelated hex strings. Since S07 that salt travels inside the passcode-wrapped key blob
 * rather than beside it in the preferences: left in the clear it would answer "does this phone
 * have a thread with this number", which is most of what the names were hidden for.
 *
 * Losing the salt is not the same as losing the data: [readAll] reads whatever is in the
 * directory and takes each id from inside the record, so a store whose salt was regenerated
 * is still fully readable. Only [read] and [write] of a *specific* id depend on it. That is
 * also why the file name is not bound into the GCM AAD, which would have been the tidier
 * check — it would have made the salt load-bearing for decryption, and it buys nothing the
 * id-inside-the-record check does not already give.
 *
 * ## Writes are atomic, and durable at a price
 *
 * A write goes to `<name>.tmp`, is flushed to the platter, and only then renamed over
 * `<name>.rec` — a rename within a directory is atomic, so a record is either the old one or
 * the new one and never half of each. The flush is what makes it survive a battery pull, and
 * it is the reason a write is worth a millisecond or two rather than nothing. For a store
 * holding the only copy of someone's messages that is the right side to err on; it is also
 * why this is only ever called with one conversation's worth of bytes.
 *
 * Everything that touches the directory takes the instance's monitor. Callers are already
 * serialised — [MessageStore] holds its own lock across every mutation — but a sweep of
 * half-written temporary files racing another thread's write is the kind of bug that costs a
 * message and leaves nothing behind to find it by.
 *
 * ## The keys arrive late, and can leave
 *
 * Both the record key and the file-name salt are asked for on every call rather than held,
 * because since S07 they exist only while the app is unlocked — they are unwrapped from the
 * passcode at the moment it is entered and dropped again when the app locks. A locked store
 * reads as empty and refuses to write, which is not a failure mode to paper over: it is why
 * [Spool] exists.
 */
class RecordStore(
    private val dir: File,
    private val keys: () -> ArchiveKey.Keys?
) {

    /** For tests and for any caller holding the keys outright. */
    constructor(dir: File, key: SecretKey, nameSalt: ByteArray) :
        this(dir, { ArchiveKey.Keys(key, nameSalt) })

    /** Thrown by [write] and [delete] when the archive is locked. Never reaches the UI. */
    class Locked : IllegalStateException("the archive is locked")

    /** Everything readable in the directory, plus a count of what was not. See [readAll]. */
    data class Snapshot(val records: Map<String, ByteArray>, val damaged: Int)

    private val random = SecureRandom()

    /** Whether the keys are available. False while the app is locked. */
    val isOpen: Boolean get() = keys() != null

    /** The bytes stored under [id], or null if there is no such record or it cannot be read. */
    fun read(id: String): ByteArray? {
        val keys = keys() ?: return null
        val file = File(dir, fileName(keys, id))
        if (!file.isFile) return null
        val decoded = decode(keys, runCatching { file.readBytes() }.getOrNull() ?: return null) ?: return null
        // A record that decrypts but names a different id is one that has been moved into this
        // slot. Refusing it is cheap; handing back another conversation's messages is not.
        return if (decoded.first == id) decoded.second else null
    }

    /** Replaces the record stored under [id]. Creates the directory on first use. */
    fun write(id: String, value: ByteArray) = synchronized(this) {
        val keys = keys() ?: throw Locked()
        dir.mkdirs()
        val name = fileName(keys, id)
        val tmp = File(dir, "$name.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(encode(keys, id, value))
            out.flush()
            out.fd.sync()
        }
        if (!tmp.renameTo(File(dir, name))) {
            tmp.delete()
            throw java.io.IOException("could not replace record $name")
        }
    }

    /** Removes the record stored under [id]. Returns true if there was one. */
    fun delete(id: String): Boolean = synchronized(this) {
        val keys = keys() ?: throw Locked()
        File(dir, fileName(keys, id)).delete()
    }

    /**
     * Every readable record in the directory, by id.
     *
     * A record that will not decrypt, or whose stored id does not match its file name, is
     * counted in [Snapshot.damaged] and **left on disk**. Nothing here deletes a file it
     * could not read: an unreadable record is the one case where the bytes might still be
     * worth something to a later build, and dropping it from the returned map is already
     * enough to keep it out of the app's way.
     *
     * Leftover `.tmp` files — a write interrupted by a crash or a power cut — are swept here,
     * since they are by definition incomplete and the record they were replacing is intact.
     */
    fun readAll(): Snapshot = synchronized(this) {
        val keys = keys() ?: return Snapshot(emptyMap(), 0)
        val files = dir.listFiles() ?: return Snapshot(emptyMap(), 0)
        val records = LinkedHashMap<String, ByteArray>()
        var damaged = 0
        for (file in files) {
            val name = file.name
            if (name.endsWith(".tmp")) { file.delete(); continue }
            if (!name.endsWith(SUFFIX) || !file.isFile) continue
            val decoded = decode(keys, runCatching { file.readBytes() }.getOrNull() ?: ByteArray(0))
            if (decoded == null || fileName(keys, decoded.first) != name) { damaged++; continue }
            records[decoded.first] = decoded.second
        }
        Snapshot(records, damaged)
    }

    /**
     * The record files exactly as they lie, by file name. Needs no key and opens nothing: it is how
     * [AutoBackup] copies an archive that is locked.
     */
    fun rawFiles(): Map<String, ByteArray> = synchronized(this) {
        dir.listFiles().orEmpty().filter { it.isFile && it.name.endsWith(SUFFIX) }
            .associate { it.name to it.readBytes() }
    }

    /** What is inside a file from [rawFiles], if it is what its name says. */
    internal fun open(name: String, raw: ByteArray): ByteArray? {
        val keys = keys() ?: return null
        val (id, value) = decode(keys, raw) ?: return null
        return value.takeIf { fileName(keys, id) == name }
    }

    /** Empties the directory. Used before re-writing it from scratch during a migration. */
    fun clear() = synchronized(this) {
        dir.listFiles()?.forEach { if (it.name.endsWith(SUFFIX) || it.name.endsWith(".tmp")) it.delete() }
    }

    // --- The file itself ---------------------------------------------------------------

    private fun fileName(keys: ArchiveKey.Keys, id: String): String {
        val digest = MessageDigest.getInstance("SHA-256").apply {
            update(keys.nameSalt)
            update(id.toByteArray(Charsets.UTF_8))
        }.digest()
        return digest.joinToString("") { "%02x".format(it) } + SUFFIX
    }

    private fun encode(keys: ArchiveKey.Keys, id: String, value: ByteArray): ByteArray {
        val idBytes = id.toByteArray(Charsets.UTF_8)
        require(idBytes.size <= 0xFFFF) { "record id is too long" }
        val plaintext = ByteBuffer.allocate(2 + idBytes.size + value.size)
            .putShort(idBytes.size.toShort())
            .put(idBytes)
            .put(value)
            .array()

        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }
        val ciphertext = Cipher.getInstance(CIPHER).apply {
            init(Cipher.ENCRYPT_MODE, keys.data, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(AAD)
        }.doFinal(plaintext)

        return ByteBuffer.allocate(1 + NONCE_BYTES + ciphertext.size)
            .put(VERSION.toByte())
            .put(nonce)
            .put(ciphertext)
            .array()
    }

    /** The id and value inside a record file, or null if the bytes are not one we can read. */
    private fun decode(keys: ArchiveKey.Keys, raw: ByteArray): Pair<String, ByteArray>? {
        if (raw.size <= 1 + NONCE_BYTES) return null
        if (raw[0].toInt() != VERSION) return null
        val plaintext = runCatching {
            Cipher.getInstance(CIPHER).apply {
                init(
                    Cipher.DECRYPT_MODE, keys.data,
                    GCMParameterSpec(TAG_BITS, raw.copyOfRange(1, 1 + NONCE_BYTES))
                )
                updateAAD(AAD)
            }.doFinal(raw, 1 + NONCE_BYTES, raw.size - 1 - NONCE_BYTES)
        }.getOrNull() ?: return null

        if (plaintext.size < 2) return null
        val idLength = ByteBuffer.wrap(plaintext).short.toInt() and 0xFFFF
        if (2 + idLength > plaintext.size) return null
        return String(plaintext, 2, idLength, Charsets.UTF_8) to
            plaintext.copyOfRange(2 + idLength, plaintext.size)
    }

    companion object {
        private const val VERSION = 1

        /** Internal only so [DeviceKey] can ask whether a directory already holds records. */
        internal const val SUFFIX = ".rec"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val KEY_BYTES = 32
        private const val SALT_BYTES = 16

        /**
         * Binds a record to this format. Not secret, and not the file name — see the note on
         * the class about why the name is deliberately left out of the authenticated data.
         */
        private val AAD = "echo-record:v$VERSION".toByteArray(Charsets.UTF_8)

        /** A fresh AES-256 key for a new install. */
        fun newKey(): SecretKey = SecretKeySpec(
            ByteArray(KEY_BYTES).also { SecureRandom().nextBytes(it) }, "AES"
        )

        /** A fresh file-name salt for a new install. */
        fun newNameSalt(): ByteArray = ByteArray(SALT_BYTES).also { SecureRandom().nextBytes(it) }

        /** Reads a stored key back. */
        fun keyOf(raw: ByteArray): SecretKey = SecretKeySpec(raw, "AES")
    }
}
