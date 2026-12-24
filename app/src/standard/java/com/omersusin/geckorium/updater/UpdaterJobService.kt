package com.omersusin.geckorium.updater

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Opt-in periodic update check (default off). JobScheduler enforces at least
 * the 12h interval; the cache TTL prevents extra GitHub API requests. Results
 * are cached silently for the updater sheet; no notification or account is used.
 */
class UpdaterJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartJob(params: JobParameters): Boolean {
        scope.launch {
            try {
                val prefs = UpdaterPrefs(this@UpdaterJobService)
                if (prefs.autoCheck) {
                    UpdaterEngine(this@UpdaterJobService).check(
                        channel = prefs.channel,
                        mode = CheckMode.BACKGROUND
                    )
                }
            } catch (_: Exception) {
                // Silent background check; UI reports states on next manual check.
            } finally {
                Handler(Looper.getMainLooper()).post {
                    jobFinished(params, false)
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean = true

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

internal object UpdaterScheduler {
    private const val JOB_ID = 0x4765636B

    fun sync(context: Context, enabled: Boolean) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return
        if (!enabled) {
            scheduler.cancel(JOB_ID)
            return
        }
        if (scheduler.getPendingJob(JOB_ID) != null) return
        runCatching { scheduler.schedule(jobInfo(context)) }
    }

    fun reschedule(context: Context, enabled: Boolean) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
            ?: return
        scheduler.cancel(JOB_ID)
        if (!enabled) return
        runCatching { scheduler.schedule(jobInfo(context)) }
    }

    private fun jobInfo(context: Context): JobInfo {
        val component = ComponentName(context.applicationContext, UpdaterJobService::class.java)
        return JobInfo.Builder(JOB_ID, component)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(UpdaterConstants.BACKGROUND_INTERVAL_MS)
            .build()
    }
}
