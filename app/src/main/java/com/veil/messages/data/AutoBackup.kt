package com.veil.messages.data

import android.content.Context
import com.veil.messages.data.SealedBackup.b64
import com.veil.messages.data.SealedBackup.unB64
import com.veil.messages.util.BackupFolder
import com.veil.messages.util.BackupJob
import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Whether Echo backs itself up, how often, and what came of the last attempt. */
@Serializable
data class AutoBackupState(
    val on: Boolean = false,
    val every: Long = AutoBackup.DEFAULT_EVERY,
    internal val keys: SealedBackup.WrappedKeys? = null,
    /**
     * Opens only the settings half of a file, which the phone's own keystore already opens. The
     * archive's key is never kept outside [keys]: that would undo the passcode.
     */
    internal val settingsKey: String = "",
    /** Files of ours still on the phone, newest first. One, unless a deletion failed. */
    val files: List<String> = emptyList(),
    /** When the newest file was written, and when it was last known to be up to date. */
    val writtenAt: Long = 0,
    val checkedAt: Long = 0,
    val size: Long = 0,
    /** How many conversations the newest file holds. */
    val threads: Int = 0,
    internal val digest: String = "",
    val failed: Boolean = false
) {
    fun isDue(now: Long): Boolean = on && (now - checkedAt >= every || checkedAt > now)
}

/**
 * Backs Echo up by itself, into one file in the phone's Documents folder.
 *
 * Android removes everything an app keeps for itself when the app is uninstalled, and leaves
 * Documents alone. Echo needs no permission to put its own file there, and has none to see anybody
 * else's — which after a reinstall includes its own old one, so restoring means picking it.
 *
 * **There is one file, and never less than one.** A new one is written beside the old and read back
 * before the old is deleted. Only files this install wrote are ever deleted: after a reinstall the
 * backup already lying there is the one thing that must survive.
 */
object AutoBackup {

    const val DEFAULT_EVERY = 12 * 60 * 60 * 1000L
    const val SHORTEST = 30 * 60 * 1000L
    const val LONGEST = 7 * 24 * 60 * 60 * 1000L

    enum class Outcome { SAVED, UNCHANGED, FAILED, OFF }

    private const val KEY = "auto_backup_v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Any()
    private val running = Any()

    private val _state = MutableStateFlow(AutoBackupState())
    val state: StateFlow<AutoBackupState> = _state.asStateFlow()

    fun refresh() {
        _state.value = SecureStore.getString(KEY)
            ?.let { runCatching { json.decodeFromString(AutoBackupState.serializer(), it) }.getOrNull() }
            ?: AutoBackupState()
    }

    private fun update(change: (AutoBackupState) -> AutoBackupState) = synchronized(lock) {
        val next = change(_state.value)
        _state.value = next
        SecureStore.putString(KEY, json.encodeToString(AutoBackupState.serializer(), next))
    }

    /**
     * Turns it on, or changes the passphrase. Slow, and the archive has to be open: this is the one
     * moment its key is wrapped under the passphrase, which is then forgotten.
     */
    fun turnOn(context: Context, passphrase: String, every: Long? = null): Boolean {
        val archive = ArchiveKey.keys() ?: return false
        val settingsKey = SealedBackup.newSettingsKey()
        val keys = runCatching { SealedBackup.wrap(passphrase, archive, SpoolKeys.opener(), settingsKey) }
            .getOrNull() ?: return false
        update {
            it.copy(
                on = true, keys = keys, settingsKey = settingsKey.b64(), digest = "",
                every = (every ?: it.every).coerceIn(SHORTEST, LONGEST)
            )
        }
        BackupJob.arm(context)
        return true
    }

    /** Stops making them. The last one stays where it is. */
    fun turnOff(context: Context) {
        update { it.copy(on = false, failed = false) }
        BackupJob.arm(context)
    }

    fun setEvery(context: Context, every: Long) {
        update { it.copy(every = every.coerceIn(SHORTEST, LONGEST)) }
        BackupJob.arm(context)
    }

    /** Makes a backup if anything has changed since the last. Works whether or not Echo is locked. */
    fun run(context: Context): Outcome = synchronized(running) {
        val before = _state.value
        val keys = before.keys
        val settingsKey = before.settingsKey.unB64()
        if (!before.on || keys == null || settingsKey == null) return Outcome.OFF

        val now = System.currentTimeMillis()
        val outcome = runCatching { save(context, before, keys, settingsKey, now) }.getOrDefault(Outcome.FAILED)
        if (outcome == Outcome.FAILED) update { it.copy(failed = true) }
        outcome
    }

    private fun save(
        context: Context, before: AutoBackupState, keys: SealedBackup.WrappedKeys, settingsKey: ByteArray, now: Long
    ): Outcome {
        // Until the old single-blob store has been split up, the records are not the archive.
        if (!MessageStore.isInRecords()) return Outcome.FAILED
        // The spool first. Something filed between the two is then in both, and filed once; the
        // other way round it would be in neither.
        val spool = SecureStore.spool.rawFiles()
        val archive = SecureStore.records.rawFiles()
        if (!mayReplace(before.threads, archive.size)) return Outcome.FAILED

        val files = SealedBackup.Files(archive, spool)
        val settings = Backup.settingsOnly(version(context), now)
        val digest = digestOf(files, settings, before.every)
        val newest = before.files.firstOrNull()
        if (digest == before.digest && newest != null && BackupFolder.exists(context, newest)) {
            update { it.copy(checkedAt = now, failed = false) }
            return Outcome.UNCHANGED
        }

        val bytes = SealedBackup.build(keys, settingsKey, files, settings, before.every)
        val saved = BackupFolder.save(context, bytes, now) ?: return Outcome.FAILED
        // Written down before anything is deleted, so a crash here costs space and not the backup.
        update {
            it.copy(
                files = listOf(saved) + it.files, writtenAt = now, checkedAt = now, size = bytes.size.toLong(),
                threads = archive.size, failed = false,
                // The passphrase may have been changed while this was being written.
                digest = if (it.keys == keys) digest else ""
            )
        }
        val left = before.files.filterNot { BackupFolder.delete(context, it) }
        update { it.copy(files = listOf(saved) + left) }
        return Outcome.SAVED
    }

    /**
     * An archive that has suddenly nothing in it is far more likely to be a fault than a wish, and
     * the file it would replace may be all that is left.
     */
    internal fun mayReplace(threadsBefore: Int, threadsNow: Int): Boolean = threadsNow > 0 || threadsBefore == 0

    internal fun digestOf(files: SealedBackup.Files, settings: BackupPayload, every: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in listOf(files.archive, files.spool)) part.toSortedMap().forEach { (name, bytes) ->
            digest.update(name.toByteArray())
            digest.update(SealedBackup.sha256(bytes))
        }
        // The date is different every time and says nothing.
        val said = json.encodeToString(BackupPayload.serializer(), settings.copy(exportedAt = 0))
        digest.update("$every$said".toByteArray())
        return digest.digest().b64()
    }

    private fun version(context: Context): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}
