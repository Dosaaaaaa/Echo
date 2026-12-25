package com.veil.messages.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The encrypted backup file: Echo's only way out.
 *
 * Everything else about this app assumes the archive never leaves the device, which also
 * means the archive has exactly one copy — backups are disabled, nothing is written to the
 * system SMS provider, and a lost phone is a lost history. This is the deliberate exception:
 * a single file the user places somewhere themselves, encrypted under a passphrase only they
 * know, that no part of Echo can read back without it.
 *
 * ## File format
 *
 * A UTF-8 JSON envelope. The header is deliberately in the clear so a future build — or a
 * person with a text editor — can tell what a file is and whether it can be read, without
 * needing the passphrase first:
 *
 * ```json
 * {
 *   "format":     "echo-backup",
 *   "version":    1,
 *   "kdf":        "PBKDF2WithHmacSHA256",
 *   "iterations": 210000,
 *   "salt":       "<base64, 16 bytes>",
 *   "cipher":     "AES/GCM/NoPadding",
 *   "nonce":      "<base64, 12 bytes>",
 *   "payload":    "<base64 ciphertext of a BackupPayload, GCM tag appended>"
 * }
 * ```
 *
 * The plaintext is a [BackupPayload] as JSON.
 *
 * ## Choices worth knowing before changing any of this
 *
 * - **The passphrase is not the app passcode.** The locker's PIN is six digits, which is
 *   fine when a device throttles guesses and useless on a file someone can copy and attack
 *   offline forever. A backup is exactly that file, so it gets its own, longer secret.
 * - **The passcode is never exported.** A restoring device keeps its own locker. Carrying
 *   the PIN hash across would achieve nothing and would hand an attacker a second PBKDF2
 *   target for the same six digits.
 * - **Wrong passphrase is indistinguishable from a corrupt file, by design.** GCM
 *   authenticates, so both surface as a failed tag; [BackupError.WrongPassphrase] is
 *   reported for the common case because that is what it almost always is.
 * - **The header is bound to the ciphertext** through the GCM AAD ([aad]), so the version
 *   cannot be edited to talk a future parser into reading a file the wrong way.
 * - **`java.util.Base64`, not `android.util.Base64`.** The Android one is a stub in JVM
 *   unit tests and would throw; this class has to stay testable off-device. Available from
 *   API 26, which is minSdk.
 *
 * ## Changing the format later
 *
 * Bump [VERSION] and keep the old path readable. [decode] refuses anything newer than it
 * understands rather than guessing — an old build must never half-read a new file.
 */
object Backup {

    const val FORMAT = "echo-backup"

    /** The format this build writes, and the newest it can read. */
    const val VERSION = 1

    private const val KDF = "PBKDF2WithHmacSHA256"
    private const val CIPHER = "AES/GCM/NoPadding"

    /** Matches the locker's KDF cost — the same offline-guessing problem, the same answer. */
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128

    /**
     * Shortest passphrase [encode] will accept. Not a policy for its own sake: this file can
     * be copied and attacked offline without limit, so a short secret is a formality however
     * many PBKDF2 rounds sit behind it.
     */
    const val MIN_PASSPHRASE = 8

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    // --- Envelope ------------------------------------------------------------------

    @Serializable
    private data class Envelope(
        val format: String,
        val version: Int,
        val kdf: String,
        val iterations: Int,
        val salt: String,
        val cipher: String,
        val nonce: String,
        val payload: String
    )

    /**
     * Additional authenticated data: the format name and version. Not secret — it binds the
     * ciphertext to the version it was written under, so a tampered header fails the tag
     * instead of being taken at its word.
     */
    private fun aad(version: Int): ByteArray = "$FORMAT:v$version".toByteArray(Charsets.UTF_8)

    // --- Reading the live stores ---------------------------------------------------

    /**
     * Everything worth carrying to another phone, read from the stores as they stand.
     *
     * Deliberately excluded: the passcode hash and salt, the attempt-throttle state, and the
     * one-time setup flags (`sms_imported_v1` and friends) — none of which belong to the
     * user's history, and the first of which must not travel.
     */
    fun snapshot(appVersion: String): BackupPayload =
        settingsOnly(appVersion, System.currentTimeMillis()).copy(conversations = MessageStore.conversations.value)

    /** The same without the conversations, which is all a locked Echo can read. See [SealedBackup]. */
    internal fun settingsOnly(appVersion: String, at: Long): BackupPayload = BackupPayload(
        exportedAt = at,
        appVersion = appVersion,
        contacts = ContactStore.current(),
        pinned = Pins.pinned.value.toList(),
        blocked = Blocklist.blocked.value.toList(),
        muted = Muted.keys.value.toList(),
        archived = Archived.keys.value.toList(),
        quickReplies = QuickReplies.current(),
        drafts = Drafts.drafts.value
    )

    // --- Encode / decode -----------------------------------------------------------

    /**
     * Encrypts [payload] under [passphrase] and returns the bytes of the finished file.
     *
     * Slow by construction — 210 000 PBKDF2 rounds — so call it off the main thread.
     *
     * @throws BackupError.PassphraseTooShort if the passphrase is under [MIN_PASSPHRASE].
     */
    fun encode(payload: BackupPayload, passphrase: String): ByteArray {
        if (passphrase.length < MIN_PASSPHRASE) throw BackupError.PassphraseTooShort()

        val random = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { random.nextBytes(it) }

        val cipher = Cipher.getInstance(CIPHER).apply {
            init(
                Cipher.ENCRYPT_MODE,
                deriveKey(passphrase, salt, ITERATIONS),
                GCMParameterSpec(TAG_BITS, nonce)
            )
            updateAAD(aad(VERSION))
        }
        val ciphertext = cipher.doFinal(
            json.encodeToString(BackupPayload.serializer(), payload).toByteArray(Charsets.UTF_8)
        )

        val envelope = Envelope(
            format = FORMAT,
            version = VERSION,
            kdf = KDF,
            iterations = ITERATIONS,
            salt = salt.b64(),
            cipher = CIPHER,
            nonce = nonce.b64(),
            payload = ciphertext.b64()
        )
        return json.encodeToString(Envelope.serializer(), envelope).toByteArray(Charsets.UTF_8)
    }

    /**
     * Reads a backup written by [encode]. Every failure is a typed [BackupError] so the UI
     * can say something true about what went wrong rather than showing a stack trace.
     *
     * Slow — call it off the main thread.
     */
    fun decode(bytes: ByteArray, passphrase: String): BackupPayload {
        if (SealedBackup.looksLike(bytes)) return SealedBackup.decode(bytes, passphrase)
        val envelope = runCatching {
            json.decodeFromString(Envelope.serializer(), bytes.toString(Charsets.UTF_8))
        }.getOrElse { throw BackupError.NotABackup() }

        if (envelope.format != FORMAT) throw BackupError.NotABackup()
        if (envelope.version > VERSION) throw BackupError.UnsupportedVersion(envelope.version, VERSION)
        if (envelope.kdf != KDF || envelope.cipher != CIPHER) {
            throw BackupError.Corrupt("unrecognised ${envelope.kdf} / ${envelope.cipher}")
        }
        // A tampered iteration count can only ever produce the wrong key, but reading an
        // attacker-chosen number of rounds is still work we shouldn't agree to do.
        if (envelope.iterations !in 1..1_000_000) throw BackupError.Corrupt("implausible iteration count")

        val salt = envelope.salt.unB64() ?: throw BackupError.Corrupt("salt is not base64")
        val nonce = envelope.nonce.unB64() ?: throw BackupError.Corrupt("nonce is not base64")
        val ciphertext = envelope.payload.unB64() ?: throw BackupError.Corrupt("payload is not base64")

        val plaintext = try {
            Cipher.getInstance(CIPHER).apply {
                init(
                    Cipher.DECRYPT_MODE,
                    deriveKey(passphrase, salt, envelope.iterations),
                    GCMParameterSpec(TAG_BITS, nonce)
                )
                updateAAD(aad(envelope.version))
            }.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            // GCM cannot tell a wrong key from altered bytes, and in practice it is the key.
            throw BackupError.WrongPassphrase()
        } catch (e: GeneralSecurityException) {
            throw BackupError.Corrupt(e.message ?: "could not decrypt")
        }

        return runCatching {
            json.decodeFromString(BackupPayload.serializer(), plaintext.toString(Charsets.UTF_8))
        }.getOrElse { throw BackupError.Corrupt("contents are not a readable backup") }
    }

    /**
     * Reads only the parts of the header that need no passphrase. Lets a caller reject or
     * describe a file before asking anyone to type a secret. Null if it isn't a backup.
     */
    fun peek(bytes: ByteArray): Header? =
        if (SealedBackup.looksLike(bytes)) SealedBackup.peek(bytes) else peekExport(bytes)

    private fun peekExport(bytes: ByteArray): Header? = runCatching {
        json.decodeFromString(Envelope.serializer(), bytes.toString(Charsets.UTF_8))
    }.getOrNull()
        ?.takeIf { it.format == FORMAT }
        ?.let { Header(version = it.version, readable = it.version <= VERSION) }

    /** What [peek] can tell without the passphrase. */
    data class Header(val version: Int, val readable: Boolean)

    // --- Helpers -------------------------------------------------------------------

    private fun deriveKey(passphrase: String, salt: ByteArray, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, iterations, KEY_BITS)
        val key = SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded
        return SecretKeySpec(key, "AES")
    }

    private fun ByteArray.b64(): String = Base64.getEncoder().encodeToString(this)
    private fun String.unB64(): ByteArray? = runCatching { Base64.getDecoder().decode(this) }.getOrNull()
}

/**
 * The contents of a backup, before encryption. Serialized with `ignoreUnknownKeys`, so a
 * build reading a file written by a slightly newer one of the same format version keeps what
 * it understands instead of refusing the whole file. New fields must therefore always carry
 * a default.
 */
@Serializable
data class BackupPayload(
    val exportedAt: Long,
    val appVersion: String,
    val conversations: List<Conversation> = emptyList(),
    val contacts: List<Contact> = emptyList(),
    val pinned: List<String> = emptyList(),
    /**
     * Echo's own blocks, as [PhoneNumbers.key] values. Without them a restore would bring
     * every blocked number's texts back into the inbox. The phone's list is not Echo's to carry.
     */
    val blocked: List<String> = emptyList(),
    /** [Muted], as [PhoneNumbers.key] values. */
    val muted: List<String> = emptyList(),
    /** [Archived], as conversation ids. */
    val archived: List<String> = emptyList(),
    val quickReplies: List<String> = emptyList(),
    val drafts: Map<String, String> = emptyMap(),
    /** How many pieces of the file could not be read. Known only while restoring. */
    @Transient val unreadable: Int = 0,
    /** How often the phone that made this was backing itself up, or 0 for a file saved by hand. */
    @Transient val automaticEvery: Long = 0
) {
    /** Total messages across every thread — the number worth showing the user. */
    val messageCount: Int get() = conversations.sumOf { it.messages.size }
}

/** Why a backup could not be written or read. Each maps to something worth saying out loud. */
sealed class BackupError(message: String) : Exception(message) {

    class PassphraseTooShort : BackupError(
        "Use at least ${Backup.MIN_PASSPHRASE} characters. This file can be copied and " +
            "attacked offline, so a short passphrase is the weak point."
    )

    class NotABackup : BackupError("That file isn't an Echo backup.")

    class UnsupportedVersion(val found: Int, val supported: Int) : BackupError(
        "That backup was written by a newer version of Echo (format $found, this build " +
            "reads $supported). Update Echo and try again."
    )

    class WrongPassphrase : BackupError("Wrong passphrase, or the file has been altered.")

    class Corrupt(detail: String) : BackupError("That backup is damaged: $detail")
}
