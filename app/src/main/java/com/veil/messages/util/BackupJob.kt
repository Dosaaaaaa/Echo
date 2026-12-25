package com.veil.messages.util

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.veil.messages.data.AutoBackup
import com.veil.messages.data.MessageStore
import com.veil.messages.data.SecureStore
import kotlin.concurrent.thread

/**
 * Has Android wake Echo to back itself up. The system's own job scheduler and not WorkManager,
 * which would bring a wake lock and a network permission along with it.
 *
 * Android picks the moment, and puts it off while the phone sleeps. A backup that was missed is
 * made the next time Echo is opened: see `VeilApp`.
 */
class BackupJob : JobService() {

    override fun onStartJob(params: JobParameters): Boolean {
        thread(name = "auto-backup") {
            runCatching {
                SecureStore.init(this)
                MessageStore.load()
                AutoBackup.run(this)
            }
            jobFinished(params, false)
        }
        return true
    }

    /** Whatever was being written is finished or thrown away by itself. */
    override fun onStopJob(params: JobParameters): Boolean = false

    companion object {
        private const val ID = 1

        /** Makes the system's idea of the schedule match the setting. Safe to repeat. */
        fun arm(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java) ?: return
            val state = AutoBackup.state.value
            if (!state.on || !BackupFolder.SUPPORTED) { jobs.cancel(ID); return }
            // Scheduling again starts the wait again, so one that is right is left alone.
            if (jobs.getPendingJob(ID)?.intervalMillis == state.every) return
            jobs.schedule(
                JobInfo.Builder(ID, ComponentName(context, BackupJob::class.java))
                    .setPeriodic(state.every, state.every / 4)
                    .setPersisted(true)
                    .build()
            )
        }
    }
}
