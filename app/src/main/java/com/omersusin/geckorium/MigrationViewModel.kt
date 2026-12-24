package com.omersusin.geckorium

import android.app.Application
import android.content.Context
import android.os.PowerManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.omersusin.geckorium.core.DataMover
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.SafeLog
import com.omersusin.geckorium.model.MigrationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Retains long-running profile work across configuration changes. The Activity
 * only renders state; it never owns the migration or rollback coroutine, so a
 * theme, font or language change cannot cancel a write halfway through a
 * profile. Only one mutation (migration or rollback) may run at a time.
 */
class MigrationViewModel(application: Application) : AndroidViewModel(application) {

    sealed interface MigrationState {
        data object Idle : MigrationState

        data class Running(
            val sourcePkg: String,
            val targetPkg: String,
            val options: MigrationOptions,
            val startedAt: Long,
            val phase: Int = 0,
            val phaseName: String = "",
            val detail: String = "",
            val percent: Int = 0,
            val log: List<String> = emptyList()
        ) : MigrationState

        data class Finished(
            val sourcePkg: String,
            val targetPkg: String,
            val options: MigrationOptions,
            val startedAt: Long,
            val finishedAt: Long,
            val result: MigrationResult,
            val log: List<String> = emptyList()
        ) : MigrationState
    }

    sealed interface RestoreState {
        data object Idle : RestoreState

        data class Running(
            val backupPath: String,
            val log: List<String> = emptyList()
        ) : RestoreState

        data class Finished(
            val backupPath: String,
            val ok: Boolean,
            val log: List<String> = emptyList()
        ) : RestoreState
    }

    private val mover = DataMover(application.applicationContext)
    private var migrationJob: Job? = null
    private var restoreJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var historyClaimed = false
    private var restoreResultClaimed = false
    private val logLines = ArrayList<String>()
    private val restoreLines = ArrayList<String>()

    private val _migration = MutableStateFlow<MigrationState>(MigrationState.Idle)
    val migration: StateFlow<MigrationState> = _migration.asStateFlow()

    private val _restore = MutableStateFlow<RestoreState>(RestoreState.Idle)
    val restore: StateFlow<RestoreState> = _restore.asStateFlow()

    val isMigrating: Boolean
        get() = _migration.value is MigrationState.Running

    fun start(sourcePkg: String, targetPkg: String, options: MigrationOptions) {
        if (_migration.value is MigrationState.Running) return
        if (restoreJob?.isActive == true || _restore.value is RestoreState.Running) return
        migrationJob?.cancel()
        logLines.clear()
        historyClaimed = false
        restoreResultClaimed = false
        val startedAt = System.currentTimeMillis()
        acquireWakeLock()
        startWorkService(R.string.notification_work_migrating)
        _migration.value = MigrationState.Running(
            sourcePkg = sourcePkg,
            targetPkg = targetPkg,
            options = options,
            startedAt = startedAt
        )
        migrationJob = viewModelScope.launch {
            try {
                val result = try {
                    mover.migrate(sourcePkg, targetPkg, options) { progress ->
                        appendProgress(progress)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Unexpected failures outside DataMover's own error handling.
                    // Keep the UI log readable: raw stack traces stay out of it.
                    MigrationResult.Failure(e.message ?: e.javaClass.simpleName)
                }
                _migration.value = MigrationState.Finished(
                    sourcePkg = sourcePkg,
                    targetPkg = targetPkg,
                    options = options,
                    startedAt = startedAt,
                    finishedAt = System.currentTimeMillis(),
                    result = result,
                    log = logLines.toList()
                )
            } finally {
                releaseWakeLock()
                stopWorkService()
            }
        }
    }

    private fun appendProgress(progress: MigrationResult.Progress) {
        val current = _migration.value as? MigrationState.Running ?: return
        val detail = SafeLog.redactLine(progress.detail.trim(), 600)
        if (detail.isNotBlank()) {
            logLines.add(detail)
            trimLog()
        }
        _migration.value = current.copy(
            phase = progress.phase,
            phaseName = progress.phaseName,
            detail = detail,
            percent = progress.progressPercent.coerceIn(0, 100),
            log = logLines.toList()
        )
    }

    private fun trimLog() {
        if (logLines.size > MAX_LOG_LINES) {
            logLines.subList(0, logLines.size - MAX_LOG_LINES).clear()
        }
    }

    /** Returns true exactly once so the result is written to history once. */
    fun claimHistorySave(): Boolean {
        if (historyClaimed) return false
        historyClaimed = true
        return true
    }

    fun clearFinished() {
        if (_migration.value is MigrationState.Finished) {
            _migration.value = MigrationState.Idle
        }
    }

    fun startRestore(backupPath: String) {
        if (restoreJob?.isActive == true || _restore.value is RestoreState.Running) return
        if (_migration.value is MigrationState.Running) return
        restoreLines.clear()
        restoreResultClaimed = false
        acquireWakeLock()
        startWorkService(R.string.notification_work_restoring)
        _restore.value = RestoreState.Running(backupPath)
        restoreJob = viewModelScope.launch {
            try {
                val ok = try {
                    mover.rollback(backupPath) { line ->
                        val safe = SafeLog.redactLine(line.trim(), 600)
                        if (safe.isNotBlank()) {
                            restoreLines.add(safe)
                            if (restoreLines.size > MAX_LOG_LINES) {
                                restoreLines.subList(
                                    0, restoreLines.size - MAX_LOG_LINES
                                ).clear()
                            }
                            _restore.value = RestoreState.Running(backupPath, restoreLines.toList())
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                _restore.value = RestoreState.Finished(backupPath, ok, restoreLines.toList())
            } finally {
                releaseWakeLock()
                stopWorkService()
            }
        }
    }

    /** Returns true exactly once so the restore toast is not repeated. */
    fun claimRestoreResult(): Boolean {
        if (restoreResultClaimed) return false
        restoreResultClaimed = true
        return true
    }

    fun consumeRestore() {
        if (_restore.value is RestoreState.Finished) {
            _restore.value = RestoreState.Idle
        }
    }

    private fun startWorkService(messageRes: Int) {
        val app = getApplication<Application>()
        MigrationService.start(app, app.getString(messageRes))
    }

    private fun stopWorkService() {
        MigrationService.stop(getApplication())
    }

    private fun acquireWakeLock() {
        releaseWakeLock()
        try {
            val app = getApplication<Application>()
            val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            wakeLock = pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK, "Geckorium:profile-work"
            ).apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L)
            }
        } catch (_: Exception) {
            wakeLock = null
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {
        } finally {
            wakeLock = null
        }
    }

    override fun onCleared() {
        migrationJob?.cancel()
        restoreJob?.cancel()
        stopWorkService()
        releaseWakeLock()
        super.onCleared()
    }

    private companion object {
        const val MAX_LOG_LINES = 400
    }
}
