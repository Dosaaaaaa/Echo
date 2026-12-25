package com.veil.messages.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The write-only mailbox: where a text goes when it arrives and the archive is locked.
 *
 * ## Why there has to be one
 *
 * S07's whole point is that the archive's key is unavailable while Echo is locked, and Echo is
 * locked nearly all of the time. Texts do not wait for that. The two answers were to queue the
 * arrival somewhere the locked app can still write, or to accept that a message arriving while
 * locked is only a notification — and the second one is not available to this app. Echo writes
 * nothing to the system SMS provider, so its copy is the only copy; a text that is merely
 * announced and never stored is a text that a dismissed notification destroys. **Nothing may
 * be lost because the screen was off.**
 *
 * ## How you write to a store you cannot read
 *
 * With a key that only encrypts. The spool has an elliptic-curve keypair: the public half sits
 * in the clear and is all a locked Echo ever needs, and the private half is encrypted under the
 * archive data key — so it comes back at the same moment, and by the same passcode, as the
 * messages do. Between locking and unlocking, the process can append arrivals and cannot read
 * back a single one of them. Nor can anyone who takes the phone in that state.
 *
 * Each entry is sealed to that public key on its own: a fresh ephemeral keypair, ECDH against
 * the spool's public key, the shared secret hashed and expanded into an AES-256-GCM key, and
 * the ephemeral private key thrown away before the write returns. That is what makes it
 * write-only in the strong sense — the bytes that produced the entry no longer exist anywhere
 * once it is on disk.
 *
 * ## What a spool file looks like
 *
 * ```
 * byte  0        format version (1)
 * bytes 1..2     big-endian length of the ephemeral public key
 * bytes 3..      the ephemeral public key, X.509 encoded
 * next 12        GCM nonce
 * the rest       AES-256-GCM ciphertext, 16-byte tag appended, of the entry as JSON
 * ```
 *
 * File names are `<millis>-<sequence>-<random>.spl`, so a directory listing sorts into the
 * order things were queued — which matters, because a message sent from the shade and the
 * delivery report that follows it are two entries whose order is the whole meaning, and they
 * can be written inside the same millisecond. The clock is taken **when the entry is written**,
 * not from the message inside it: a carrier's timestamp can be minutes out, or in the past, and
 * that is a fact about the text rather than about when Echo heard of it.
 *
 * The sequence counter restarts with the process, so two entries written in the same
 * millisecond by two *different* processes could still sort the wrong way round. Nothing here
 * produces that: the pairs whose order matters are always written by one call chain.
 *
 * The names do leak *when* something arrived and how much of it there is; that much is already
 * visible in any file's modification time, and no part of a message is in them.
 *
 * ## Draining
 *
 * At the next unlock every entry is decrypted, replayed into [MessageStore] in order, and its
 * file deleted. Replay is idempotent by construction — a text lands through the same merge the
 * importer and the backup restore use, which drops anything already present with the same
 * body, timestamp and direction — so an interrupted drain costs nothing but a repeat.
 *
 * An entry that will not decrypt is **left on disk and skipped**, the same rule [RecordStore]
 * follows: bytes that cannot be read might still be someone's message, and a later build may
 * do better with them than this one can.
 */
class Spool(private val dir: File) {

    /** What a drain did. [damaged] entries were left where they are. */
    data class Drained(val applied: Int, val damaged: Int)

    private val random = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Breaks ties between entries written inside the same millisecond. See the class note. */
    private val sequence = AtomicLong(0)

    /** How many entries are waiting. Readable while locked — it is a file count, not content. */
    fun size(): Int = synchronized(this) { files().size }

    /**
     * Seals [op] to [recipient] and appends it. Returns false if it could not be written,
     * which is the one outcome here that loses a message and so is never swallowed silently
     * by this class — see the callers in [MessageStore].
     */
    fun add(recipient: PublicKey, op: PendingOp): Boolean = synchronized(this) {
        runCatching {
            dir.mkdirs()
            val name = "%013d-%09d-%s.spl".format(
                System.currentTimeMillis(), sequence.incrementAndGet(),
                UUID.randomUUID().toString().take(8)
            )
            val tmp = File(dir, "$name.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(seal(recipient, op))
                out.flush()
                // The message exists nowhere else at this instant. A battery pull between the
                // write and the flush is exactly the case this pays for.
                out.fd.sync()
            }
            if (!tmp.renameTo(File(dir, name))) {
                tmp.delete()
                error("could not place spool entry")
            }
        }.isSuccess
    }

    /**
     * Replays everything waiting, oldest first, and deletes each entry only once [apply] has
     * said it reached the disk.
     *
     * An entry [apply] refuses — or throws on — stays where it is, for the next unlock to try
     * again. Until the archive has it, this file is the only copy of that message, and a
     * deletion here would be the whole point of the spool undone.
     */
    fun drain(opener: PrivateKey, apply: (PendingOp) -> Boolean): Drained = synchronized(this) {
        var applied = 0
        var damaged = 0
        for (file in files()) {
            val op = runCatching { unseal(opener, file.readBytes()) }.getOrNull()
            if (op == null) { damaged++; continue }
            if (runCatching { apply(op) }.getOrDefault(false) != true) continue
            file.delete()
            applied++
        }
        Drained(applied, damaged)
    }

    /** The entries exactly as they lie, by file name. For [AutoBackup], which cannot open them either. */
    fun rawFiles(): Map<String, ByteArray> = synchronized(this) { files().associate { it.name to it.readBytes() } }

    /** Empties the spool. Used by the debug rig and when a restore has made it irrelevant. */
    fun clear() = synchronized(this) {
        dir.listFiles()?.forEach { if (it.name.endsWith(SUFFIX) || it.name.endsWith(".tmp")) it.delete() }
    }

    /**
     * The entries on disk in arrival order. Half-written temporary files are swept: they are
     * by definition incomplete, and the entry they would have become was never acknowledged.
     */
    private fun files(): List<File> {
        val all = dir.listFiles() ?: return emptyList()
        all.forEach { if (it.name.endsWith(".tmp")) it.delete() }
        return all.filter { it.isFile && it.name.endsWith(SUFFIX) }.sortedBy { it.name }
    }

    // --- The sealed entry ---------------------------------------------------------------

    internal fun seal(recipient: PublicKey, op: PendingOp): ByteArray {
        val plaintext = json.encodeToString(PendingOp.serializer(), op)
        val ephemeral = newKeyPair()
        val ephemeralBytes = ephemeral.public.encoded
        val secret = agree(ephemeral.private, recipient, ephemeralBytes)

        val nonce = ByteArray(NONCE_BYTES).also(random::nextBytes)
        val ciphertext = Cipher.getInstance(CIPHER).apply {
            init(Cipher.ENCRYPT_MODE, SecretKeySpec(secret, "AES"), GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(aad(ephemeralBytes))
        }.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        return ByteBuffer.allocate(1 + 2 + ephemeralBytes.size + NONCE_BYTES + ciphertext.size)
            .put(VERSION.toByte())
            .putShort(ephemeralBytes.size.toShort())
            .put(ephemeralBytes)
            .put(nonce)
            .put(ciphertext)
            .array()
    }

    internal fun unseal(opener: PrivateKey, raw: ByteArray): PendingOp? {
        if (raw.size < 3) return null
        if (raw[0].toInt() != VERSION) return null
        val ephemeralLength = ByteBuffer.wrap(raw, 1, 2).short.toInt() and 0xFFFF
        val nonceAt = 3 + ephemeralLength
        if (raw.size <= nonceAt + NONCE_BYTES) return null

        val ephemeralBytes = raw.copyOfRange(3, nonceAt)
        val plaintext = runCatching {
            val ephemeral = KeyFactory.getInstance(ALGORITHM)
                .generatePublic(X509EncodedKeySpec(ephemeralBytes))
            val secret = agree(opener, ephemeral, ephemeralBytes)
            Cipher.getInstance(CIPHER).apply {
                init(
                    Cipher.DECRYPT_MODE, SecretKeySpec(secret, "AES"),
                    GCMParameterSpec(TAG_BITS, raw.copyOfRange(nonceAt, nonceAt + NONCE_BYTES))
                )
                updateAAD(aad(ephemeralBytes))
            }.doFinal(raw, nonceAt + NONCE_BYTES, raw.size - nonceAt - NONCE_BYTES)
        }.getOrNull() ?: return null

        return runCatching {
            json.decodeFromString(PendingOp.serializer(), plaintext.toString(Charsets.UTF_8))
        }.getOrNull()
    }

    /**
     * The AES key for one entry: the ECDH shared secret, hashed together with the ephemeral
     * public key that produced it, then expanded.
     *
     * The hash is not decoration — a raw shared secret is an x-coordinate, not a uniform key,
     * and [Hkdf] expects one. The ephemeral key goes in with it so that two entries can never
     * share a key even if the same ephemeral were somehow generated twice.
     */
    private fun agree(priv: PrivateKey, pub: PublicKey, ephemeralBytes: ByteArray): ByteArray {
        val shared = KeyAgreement.getInstance(AGREEMENT).apply {
            init(priv)
            doPhase(pub, true)
        }.generateSecret()
        val prk = MessageDigest.getInstance("SHA-256").apply {
            update(shared)
            update(ephemeralBytes)
        }.digest()
        return Hkdf.expand(prk, "echo-spool:v$VERSION")
    }

    private fun aad(ephemeralBytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").apply {
            update("echo-spool:v$VERSION".toByteArray(Charsets.UTF_8))
            update(ephemeralBytes)
        }.digest()

    companion object {
        private const val VERSION = 1
        private const val SUFFIX = ".spl"
        private const val ALGORITHM = "EC"
        private const val CURVE = "secp256r1"
        private const val AGREEMENT = "ECDH"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128

        /** A fresh spool keypair. P-256 because every Android release Echo runs on has it. */
        fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance(ALGORITHM)
            .apply { initialize(ECGenParameterSpec(CURVE)) }
            .generateKeyPair()

        fun publicKeyOf(encoded: ByteArray): PublicKey? = runCatching {
            KeyFactory.getInstance(ALGORITHM).generatePublic(X509EncodedKeySpec(encoded))
        }.getOrNull()

        fun privateKeyOf(encoded: ByteArray): PrivateKey? = runCatching {
            KeyFactory.getInstance(ALGORITHM).generatePrivate(PKCS8EncodedKeySpec(encoded))
        }.getOrNull()
    }
}

/**
 * One thing that happened while the archive was locked, waiting to be told to [MessageStore].
 *
 * These are the four ways the store changes without the app being open: a text arrives, a
 * reply goes out from the notification shade, the radio reports on something already sent, and
 * a thread is marked read from the shade. Everything else in Echo needs a screen, and a screen
 * needs an unlock.
 *
 * Every field the replay needs is carried here, including the ids [MessageStore] would
 * otherwise mint on the spot — a message sent from the shade has delivery reports addressed to
 * its id already in flight, so the id has to be decided when the message is sent and not when
 * the archive gets around to hearing about it.
 */
@Serializable
sealed class PendingOp {

    /** When this happened. Also the sort key of the file it is written to. */
    abstract val at: Long

    @Serializable
    @SerialName("incoming")
    data class Incoming(
        val channel: Channel,
        val address: String,
        val body: String,
        override val at: Long,
        val subscriptionId: Int = NO_SUBSCRIPTION
    ) : PendingOp()

    @Serializable
    @SerialName("outgoing")
    data class Outgoing(
        val messageId: String,
        val channel: Channel,
        val address: String,
        val body: String,
        override val at: Long,
        val status: MsgStatus = MsgStatus.SENDING,
        val subscriptionId: Int = NO_SUBSCRIPTION
    ) : PendingOp()

    @Serializable
    @SerialName("status")
    data class Status(
        val messageId: String,
        val status: MsgStatus,
        override val at: Long
    ) : PendingOp()

    @Serializable
    @SerialName("read")
    data class MarkRead(
        val channel: Channel,
        val address: String,
        override val at: Long
    ) : PendingOp()
}

/**
 * The spool's keypair, in the encrypted preferences.
 *
 * The public half is stored in the clear on purpose — it is what a locked Echo writes with,
 * and there is nothing to protect about it. The private half is sealed under the archive data
 * key, so it is exactly as reachable as the messages are and not one moment more.
 */
internal object SpoolKeys {

    private const val PUBLIC = "spool_public_v1"
    private const val PRIVATE = "spool_private_v1"
    private const val CIPHER = "AES/GCM/NoPadding"
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private val AAD = "echo-spool-key:v1".toByteArray(Charsets.UTF_8)

    /** The key a locked Echo seals arrivals to. Null before the first unlock ever happened. */
    fun recipient(): PublicKey? = SecureStore.getString(PUBLIC)
        ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() }
        ?.let(Spool::publicKeyOf)

    /** The key that opens them, or null while the archive is locked. */
    fun opener(): PrivateKey? {
        val data = ArchiveKey.keys()?.data ?: return null
        val raw = SecureStore.getString(PRIVATE)
            ?.let { runCatching { Base64.getDecoder().decode(it) }.getOrNull() } ?: return null
        if (raw.size <= NONCE_BYTES) return null
        return runCatching {
            Cipher.getInstance(CIPHER).apply {
                init(
                    Cipher.DECRYPT_MODE, data,
                    GCMParameterSpec(TAG_BITS, raw.copyOfRange(0, NONCE_BYTES))
                )
                updateAAD(AAD)
            }.doFinal(raw, NONCE_BYTES, raw.size - NONCE_BYTES)
        }.getOrNull()?.let(Spool::privateKeyOf)
    }

    /**
     * Makes sure there is a keypair, generating one on first use. Called with the archive open,
     * because the private half has to be sealed under the data key to be stored at all.
     *
     * A keypair whose private half no longer decrypts — the data key changed under it, which
     * nothing in Echo does, or the entry was damaged — is replaced rather than left in place.
     * Entries already spooled to the old public key become unreadable, which is why this runs
     * *after* the drain and not before it.
     */
    fun ensure() {
        val data = ArchiveKey.keys()?.data ?: return
        if (recipient() != null && opener() != null) return

        val pair = Spool.newKeyPair()
        val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val sealed = Cipher.getInstance(CIPHER).apply {
            init(Cipher.ENCRYPT_MODE, data, GCMParameterSpec(TAG_BITS, nonce))
            updateAAD(AAD)
        }.doFinal(pair.private.encoded)

        val encoder = Base64.getEncoder()
        // The private half first: a public key with nothing to open it would silently turn
        // every arrival that follows into bytes nobody can ever read.
        SecureStore.putStringNow(PRIVATE, encoder.encodeToString(nonce + sealed))
        SecureStore.putStringNow(PUBLIC, encoder.encodeToString(pair.public.encoded))
    }
}
