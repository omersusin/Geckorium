package com.omersusin.geckorium.transfer

import android.content.Context
import android.os.PowerManager
import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.MigrationService
import com.omersusin.geckorium.core.BrowserCatalog
import com.omersusin.geckorium.core.RecoveryPolicy
import com.omersusin.geckorium.core.SupportPromptStore
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.TransferOrder
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.model.MigrationResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs transfers and restores for the whole app.
 *
 * It lives in [AppGraph], not in a screen, because the work writes into another
 * app's profile. Closing the Activity, rotating the phone or changing the
 * language must never stop a half-written profile. Screens only read [state].
 */
class TransferCoordinator(private val graph: AppGraph) {

    private val app = graph.app
    private val _state = MutableStateFlow<WorkState>(WorkState.Idle)
    val state: StateFlow<WorkState> = _state.asStateFlow()

    /** Redacted technical log of the current or last run. */
    val log = WorkLog()

    val isBusy: Boolean get() = _state.value is WorkState.Active

    /** What an interrupted transfer left behind, or null. */
    data class Interrupted(val backupPath: String, val targetPackage: String, val label: String, val startedAt: Long)

    private val _interrupted = MutableStateFlow<Interrupted?>(null)
    val interrupted: StateFlow<Interrupted?> = _interrupted.asStateFlow()
    private var interruptedChecked = false

    /** Waits while Android shows the notification permission dialog. */
    private var pending: TransferRequest? = null

    /** Stores the waiting request in memory and, across permission process death, on disk. */
    @Synchronized
    fun rememberPending(request: TransferRequest?) {
        pending = request
        graph.startupPrefs.setPendingTransfer(request?.let(TransferRequestCodec::encode))
    }

    @Synchronized
    fun hasPending(): Boolean =
        pending != null || graph.startupPrefs.pendingTransfer() != null

    /** Returns and clears the waiting request exactly once. */
    @Synchronized
    fun takePending(): TransferRequest? {
        val request = pending ?: TransferRequestCodec.decode(graph.startupPrefs.pendingTransfer())
        pending = null
        graph.startupPrefs.setPendingTransfer(null)
        return request
    }

    /** Looks once per process for a transfer that was killed half way. */
    fun checkInterrupted() {
        if (interruptedChecked || isBusy) return
        interruptedChecked = true
        graph.scope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching { graph.mover.inspectJournal() }.getOrNull()
            }
            val prompt = RecoveryPolicy.promptFor(snapshot) ?: return@launch
            if (isBusy) return@launch
            val target = snapshot?.targetPackage.orEmpty()
            _interrupted.value = Interrupted(
                prompt.backupPath, target, BrowserCatalog.labelFor(target), prompt.startedAt
            )
        }
    }

    /** The user decided to keep the target as it is. */
    fun keepInterrupted(onDone: (Boolean) -> Unit) {
        graph.scope.launch {
            val ok = graph.mover.archiveRecoveryJournal()
            if (ok) _interrupted.value = null
            onDone(ok)
        }
    }

    /** Returns false when other work is already running. */
    fun start(request: TransferRequest): Boolean {
        if (graph.send.isReading) return false
        val startedAt = System.currentTimeMillis()
        val ledger = TransferLedger(request.categories) { rows ->
            updateTransfer { it.copy(tallies = rows) }
        }
        if (!claim(WorkState.Transferring(request, startedAt, tallies = ledger.snapshot()))) return false
        runGuarded {
            val order = TransferOrder(
                request.source.packageName, request.target.packageName, request.options,
                passwordFile = if (request.fromFile) graph.passwordFiles.take() else null,
                parcel = if (request.fromDevice) graph.receive.take(request.options.categories) else null
            )
            val diary = Diary(onLine = log::put)
            val result = graph.mover.migrate(order, ledger, diary) { onProgress(it) }
            finish(request, startedAt, result, ledger, diary)
        }
        return true
    }

    /**
     * Asks the engine to stop at the next safe point. The engine restores the
     * target by itself, so the state stays [WorkState.Transferring] until then.
     */
    fun cancel() {
        val current = _state.value as? WorkState.Transferring ?: return
        if (current.cancelling) return
        updateTransfer { it.copy(cancelling = true) }
        graph.scope.launch(Dispatchers.IO) { runCatching { graph.mover.requestCancel() } }
    }

    fun restore(backupPath: String, targetPackage: String = ""): Boolean {
        val label = targetPackage.takeIf { it.isNotBlank() }?.let(BrowserCatalog::labelFor).orEmpty()
        if (!claim(WorkState.Restoring(backupPath, targetPackage, label, System.currentTimeMillis()))) return false
        runGuarded {
            val ok = try {
                graph.mover.rollback(backupPath) { raw ->
                    val line = log.add(raw)
                    if (line.isNotEmpty()) {
                        _state.update { if (it is WorkState.Restoring) it.copy(line = line) else it }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            if (ok) {
                runCatching { graph.mover.archiveRecoveryJournal() }
                _interrupted.value = null
            }
            graph.preflight.invalidate()
            graph.backups.refresh()
            _state.value = WorkState.Restored(backupPath, targetPackage, label, System.currentTimeMillis(), ok)
            notifyIfHidden()
        }
        return true
    }

    /** Leaves the finished screen. Does nothing while work is running. */
    fun dismiss() {
        _state.update { if (it is WorkState.Active) it else WorkState.Idle }
        WorkNotifications.cancelResult(app)
    }

    private fun claim(next: WorkState.Active): Boolean {
        while (true) {
            val current = _state.value
            if (current is WorkState.Active) return false
            if (_state.compareAndSet(current, next)) break
        }
        log.clear()
        WorkNotifications.cancelResult(app)
        MigrationService.start(app)
        return true
    }

    private fun runGuarded(block: suspend () -> Unit) {
        graph.scope.launch(Dispatchers.IO) {
            val lock = WorkLock(app)
            lock.acquire()
            try {
                block()
            } finally {
                lock.release()
                // A crash inside the block must not leave the app "busy" for ever.
                _state.update { if (it is WorkState.Active) WorkState.Idle else it }
            }
        }
    }

    private fun onProgress(progress: MigrationResult.Progress) {
        val line = log.add(progress.detail)
        updateTransfer {
            it.copy(
                phase = progress.phase,
                phaseName = progress.phaseName.ifBlank { it.phaseName },
                line = line.ifEmpty { it.line },
                // Never run backwards: phases overlap at their borders.
                percent = maxOf(it.percent, progress.progressPercent.coerceIn(0, 100))
            )
        }
    }

    private suspend fun finish(
        request: TransferRequest,
        startedAt: Long,
        result: MigrationResult,
        ledger: TransferLedger,
        diary: Diary
    ) {
        val outcome = when (result) {
            is MigrationResult.Success -> Outcome.COMPLETE
            is MigrationResult.Partial -> Outcome.PARTIAL
            is MigrationResult.Failure ->
                if (result.aftermath.isCancelled) Outcome.CANCELLED else Outcome.FAILED
            is MigrationResult.Progress -> Outcome.FAILED
        }
        ledger.close(success = outcome == Outcome.COMPLETE || outcome == Outcome.PARTIAL)
        val finishedAt = System.currentTimeMillis()
        val journal = runCatching { graph.mover.inspectJournal() }.getOrNull()
        val finished = WorkState.Transferred(
            request = request,
            startedAt = startedAt,
            finishedAt = finishedAt,
            outcome = outcome,
            result = result,
            tallies = ledger.snapshot(),
            backupPath = journal?.takeIf { it.targetPackage == request.target.packageName }
                ?.backupPath.orEmpty(),
            historyId = 0
        )
        // History is written here and not by a screen, so a transfer that ends
        // while the app is in the background is recorded too.
        val id = runCatching {
            graph.history.insert(HistoryRecorder.record(finished, log.snapshot()))
        }.getOrDefault(0L)
        if (id > 0) graph.reports.save(id, log.snapshot(), diary)
        if (outcome == Outcome.COMPLETE) {
            runCatching {
                SupportPromptStore.recordSuccessfulTransfer(app, "${startedAt}_$finishedAt")
            }
        }
        graph.records.refresh()
        graph.backups.refresh()
        graph.preflight.invalidate()
        graph.selection.forbidPasswords()
        if (request.fromDevice && (outcome == Outcome.COMPLETE || outcome == Outcome.PARTIAL)) graph.receive.close()
        // The target was put back, so there is nothing to complete with a file.
        if (outcome == Outcome.FAILED || outcome == Outcome.CANCELLED) graph.passwordFiles.forget()
        _state.value = finished.copy(historyId = id)
        notifyIfHidden()
    }

    private fun notifyIfHidden() {
        if (!graph.visibility.isVisible) WorkNotifications.postResult(app, _state.value)
    }

    private inline fun updateTransfer(block: (WorkState.Transferring) -> WorkState.Transferring) {
        _state.update { if (it is WorkState.Transferring) block(it) else it }
    }

    /** CPU lock that renews itself, so a two-hour profile is safe too. */
    private class WorkLock(context: Context) {
        private val lock = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Geckorium:profile-work")
                .apply { setReferenceCounted(false) }
        }.getOrNull()

        fun acquire() {
            runCatching { lock?.acquire(MAX_HOLD_MS) }
        }

        fun release() {
            runCatching { if (lock?.isHeld == true) lock.release() }
        }
    }

    private companion object {
        const val MAX_HOLD_MS = 3 * 60 * 60 * 1000L
    }
}
