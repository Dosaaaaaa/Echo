package com.veil.messages.data

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * The backup Echo makes by itself, which has to be possible while Echo is locked.
 *
 * [Backup] reads every message and encrypts the lot under a passphrase. Neither half works at three
 * in the morning: the archive's key went when Echo locked, and nobody is there to type. So this
 * copies the archive **as it lies on disk, still encrypted**, and puts beside it the keys that open
 * it, which were wrapped under the passphrase once, when automatic backup was turned on. Making one
 * needs no secret at all, and a locked Echo learns nothing by doing it.
 *
 * ```
 * header.json     what this is, and the keys, wrapped under the passphrase ([WrappedKeys])
 * settings.enc    contacts, pins, drafts and the rest, and a SHA-256 of every file below
 * archive/…       the conversation records, byte for byte
 * spool/…         what arrived while locked and has not been filed yet, byte for byte
 * ```
 *
 * It is an ordinary zip so that it can be opened without Echo by anyone holding the passphrase.
 *
 * **The passcode is not enough to open it, on purpose.** Six digits are fine on a phone that slows
 * guessing down, and no protection at all on a file in a folder other apps can copy from.
 *
 * **Damage costs what was damaged.** This may be the only copy left, so a record that will not open
 * is counted in [BackupPayload.unreadable] and the rest is handed over.
 */
object SealedBackup {

    const val FORMAT = "echo-auto-backup"
    const val VERSION = 1

    /** Run once when the passphrase is chosen and once per restore, so it can afford to be slow. */
    const val ITERATIONS = 600_000

    private const val HEADER = "header.json"
    private const val SETTINGS = "settings.enc"
    private const val ARCHIVE = "archive/"
    private const val SPOOL = "spool/"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val SETTINGS_AAD = "echo-auto-settings:v1".toByteArray()

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val random = SecureRandom()

    /** The clear header of a file, and what the phone keeps so that it can write the next one. */
    @Serializable
    data class WrappedKeys(
        val format: String = FORMAT,
        val version: Int = VERSION,
        val iterations: Int,
        val salt: String,
        val nonce: String,
        val keys: String
    )

    @Serializable
    private data class KeyRing(val archive: String, val spool: String?, val settings: String)

    @Serializable
    private data class Settings(val payload: BackupPayload, val every: Long, val files: Map<String, String>)

    /** Everything that goes in, as bytes already encrypted, by file name. */
    class Files(val archive: Map<String, ByteArray>, val spool: Map<String, ByteArray>)

    fun newSettingsKey(): ByteArray = ByteArray(32).also(random::nextBytes)

    /** Wraps the keys under [passphrase]. Slow, and needs the archive open. */
    fun wrap(
        passphrase: String, archive: ArchiveKey.Keys, spool: PrivateKey?, settingsKey: ByteArray,
        iterations: Int = ITERATIONS
    ): WrappedKeys {
        if (passphrase.length < Backup.MIN_PASSPHRASE) throw BackupError.PassphraseTooShort()
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val ring = KeyRing(ArchiveKey.encodeKeys(archive).b64(), spool?.encoded?.b64(), settingsKey.b64())
        val sealed = gcm(
            Cipher.ENCRYPT_MODE, derive(passphrase, salt, iterations), nonce, keysAad(VERSION, iterations),
            json.encodeToString(KeyRing.serializer(), ring).toByteArray()
        )
        return WrappedKeys(iterations = iterations, salt = salt.b64(), nonce = nonce.b64(), keys = sealed.b64())
    }

    /** One finished file. [settings] is everything but the conversations; [every] is how often. */
    fun build(
        keys: WrappedKeys, settingsKey: ByteArray, files: Files, settings: BackupPayload, every: Long
    ): ByteArray {
        val entries = files.archive.mapKeys { ARCHIVE + it.key } + files.spool.mapKeys { SPOOL + it.key }
        val inside = Settings(settings, every, entries.mapValues { sha256(it.value).b64() })
        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val sealed = nonce + gcm(
            Cipher.ENCRYPT_MODE, settingsKey, nonce, SETTINGS_AAD,
            json.encodeToString(Settings.serializer(), inside).toByteArray()
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.setLevel(0)  // ciphertext does not compress
            fun put(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry()
            }
            put(HEADER, json.encodeToString(WrappedKeys.serializer(), keys).toByteArray())
            put(SETTINGS, sealed)
            entries.forEach { (name, bytes) -> put(name, bytes) }
        }
        return out.toByteArray()
    }

    /** Whether these bytes start like one of these files. [Backup]'s own begin with a brace. */
    fun looksLike(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    fun peek(bytes: ByteArray): Backup.Header? =
        header(unzip(bytes))?.let { Backup.Header(it.version, it.version <= VERSION) }

    /** The same payload [Backup.decode] gives, so a restore cannot tell the two files apart. */
    fun decode(bytes: ByteArray, passphrase: String): BackupPayload {
        val entries = unzip(bytes)
        val header = header(entries) ?: throw BackupError.NotABackup()
        if (header.version > VERSION) throw BackupError.UnsupportedVersion(header.version, VERSION)
        if (header.iterations !in 1..2_000_000) throw BackupError.Corrupt("implausible iteration count")
        val salt = header.salt.unB64() ?: throw BackupError.Corrupt("salt is not base64")
        val nonce = header.nonce.unB64() ?: throw BackupError.Corrupt("nonce is not base64")
        val wrapped = header.keys.unB64() ?: throw BackupError.Corrupt("keys are not base64")

        val ring = runCatching {
            gcm(
                Cipher.DECRYPT_MODE, derive(passphrase, salt, header.iterations), nonce,
                keysAad(header.version, header.iterations), wrapped
            )
        }.getOrElse { throw BackupError.WrongPassphrase() }
            .let { runCatching { json.decodeFromString(KeyRing.serializer(), it.decodeToString()) }.getOrNull() }
            ?: throw BackupError.Corrupt("its keys are not readable")
        val archiveKeys = ring.archive.unB64()?.let(ArchiveKey::decodeKeys)
            ?: throw BackupError.Corrupt("its keys are not readable")

        val settings = runCatching {
            val sealed = entries.getValue(SETTINGS)
            val plain = gcm(
                Cipher.DECRYPT_MODE, ring.settings.unB64()!!, sealed.copyOfRange(0, NONCE_BYTES),
                SETTINGS_AAD, sealed.copyOfRange(NONCE_BYTES, sealed.size)
            )
            json.decodeFromString(Settings.serializer(), plain.decodeToString())
        }.getOrNull()
        // Named in the list and not in the file, or not what the list says it was.
        var unreadable = settings?.files?.count { (name, _) -> name !in entries } ?: 1

        val records = RecordStore(File(""), archiveKeys.data, archiveKeys.nameSalt)
        val conversations = entries.filterKeys { it.startsWith(ARCHIVE) }.mapNotNull { (name, raw) ->
            val thread = records.open(name.removePrefix(ARCHIVE), raw)?.let { value ->
                runCatching { json.decodeFromString(Conversation.serializer(), value.decodeToString()) }.getOrNull()
            }
            if (thread == null) unreadable++
            thread
        }

        val opener = ring.spool?.unB64()?.let(Spool::privateKeyOf)
        val spool = Spool(File(""))
        val ops = entries.filterKeys { it.startsWith(SPOOL) }.toSortedMap().mapNotNull { (_, raw) ->
            val op = opener?.let { spool.unseal(it, raw) }
            if (op == null) unreadable++
            op
        }

        return (settings?.payload ?: BackupPayload(exportedAt = 0, appVersion = "?")).copy(
            conversations = file(conversations, ops), unreadable = unreadable, automaticEvery = settings?.every ?: 0
        )
    }

    /** Files what was waiting in the spool, the way the next unlock would have done. */
    internal fun file(conversations: List<Conversation>, ops: List<PendingOp>): List<Conversation> {
        var threads = conversations
        // An outgoing text gets a new id on its way in, so its reports are settled first.
        val reports = ops.filterIsInstance<PendingOp.Status>().groupBy { it.messageId }
        fun settled(id: String, from: MsgStatus) =
            reports[id].orEmpty().fold(from) { now, report -> MessageStore.nextStatus(now, report.status) }

        threads = threads.map { thread ->
            if (thread.messages.none { it.id in reports }) thread
            else thread.copy(messages = thread.messages.map { m ->
                reports[m.id].orEmpty().fold(m) { now, r ->
                    val next = MessageStore.nextStatus(now.status, r.status)
                    if (next == now.status) now else now.reported(next, r.at)
                }
            }.toMutableList())
        }
        for (op in ops) when (op) {
            is PendingOp.Incoming -> threads = MessageStore.mergeImports(
                threads, listOf(ImportItem(op.channel, op.address, op.body, op.at, incoming = true, read = false))
            ).conversations
            is PendingOp.Outgoing -> threads = MessageStore.mergeImports(
                threads,
                listOf(ImportItem(op.channel, op.address, op.body, op.at, false, settled(op.messageId, op.status)))
            ).conversations
            is PendingOp.MarkRead -> {
                val id = MessageStore.conversationId(op.channel, op.address)
                threads = threads.map { thread ->
                    if (thread.id != id) thread
                    else thread.copy(messages = thread.messages.map { it.copy(read = true) }.toMutableList())
                }
            }
            is PendingOp.Status -> Unit
        }
        return threads
    }

    private fun header(entries: Map<String, ByteArray>): WrappedKeys? = entries[HEADER]
        ?.let { runCatching { json.decodeFromString(WrappedKeys.serializer(), it.decodeToString()) }.getOrNull() }
        ?.takeIf { it.format == FORMAT }

    /** Every entry that can be read. A file cut short gives up what came before the cut. */
    private fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        runCatching {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entries[entry.name] = zip.readBytes()
                }
            }
        }
        return entries
    }

    private fun keysAad(version: Int, iterations: Int) = "$FORMAT:v$version:$iterations".toByteArray()

    private fun derive(passphrase: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(passphrase.toCharArray(), salt, iterations, 256)).encoded

    private fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, input: ByteArray): ByteArray =
        Cipher.getInstance(CIPHER).apply {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(aad)
        }.doFinal(input)

    internal fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)
    internal fun ByteArray.b64(): String = Base64.getEncoder().encodeToString(this)
    internal fun String.unB64(): ByteArray? = runCatching { Base64.getDecoder().decode(this) }.getOrNull()
}
