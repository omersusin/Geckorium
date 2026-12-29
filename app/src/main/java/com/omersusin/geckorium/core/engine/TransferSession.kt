package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.CoreMessages
import com.omersusin.geckorium.core.ScriptProtocol
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.TransferJournal
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.model.MigrationResult.Aftermath
import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** Ends a transfer with a sentence for the user. */
internal class TransferStopped(message: String, val id: CoreMessageId) : Exception(message)

/** The user pressed Stop. */
internal class TransferCancelled : Exception()

/**
 * One transfer from start to end. It knows what was backed up, whether the
 * target was touched and what the user should hear, and it turns every possible
 * ending into one [MigrationResult].
 *
 * The rule behind it: a target is either as it was before, or complete. If a
 * step throws after [targetChanges], the backup is put back.
 */
internal class TransferSession(
    val workspace: Workspace,
    val ledger: TransferLedger,
    val diary: Diary,
    private val cancelled: () -> Boolean,
    private val onProgress: suspend (MigrationResult.Progress) -> Unit
) {
    val script = WorkScript(diary) { line -> show(line) }

    init {
        diary.listen(workspace::log)
    }

    private val notes = LinkedHashSet<String>()
    private var stage = ""
    private var percent = 0
    private var backup = ""
    private var changed = false

    // ---- For the steps ----------------------------------------------------

    /** Say what happens next. This is also the place where Stop takes effect. */
    suspend fun step(name: String, detail: String, percent: Int) {
        checkCancelled()
        stage = name
        diary.add(DiaryCode.STEP, "name" to name)
        this.percent = percent
        show(detail)
        workspace.flush()
    }

    /** A line for the technical log. Never put user data into it. */
    suspend fun show(line: String) {
        workspace.log(line)
        onProgress(MigrationResult.Progress(0, stage, line, percent))
    }

    fun checkCancelled() {
        if (cancelled()) throw TransferCancelled()
    }

    /** Something the user should know when the transfer is over. The log gets only the id, because [args] can be private. */
    fun note(id: CoreMessageId, vararg args: Any) {
        notes.add(CoreMessages.text(id, *args))
        diary.add(DiaryCode.NOTE, "id" to id)
    }

    fun stop(id: CoreMessageId, vararg args: Any): Nothing =
        throw TransferStopped(CoreMessages.text(id, *args), id)

    fun backupReady(path: String) {
        backup = path
        workspace.journal(TransferJournal.formatBackup(nowSeconds(), path))
    }

    /** Call before the first write. After an app crash the journal is all that is left. */
    suspend fun targetChanges() {
        changed = true
        workspace.journal(TransferJournal.formatTargetChanged(nowSeconds()))
        workspace.flush()
    }

    /**
     * Runs the work of one or two categories. An error in here costs only these
     * categories: their old files are still in place, and the transfer goes on.
     */
    suspend fun category(
        categories: List<TransferCategory>,
        onError: CoreMessageId,
        label: String,
        work: suspend () -> Unit
    ) {
        categories.forEach(ledger::begin)
        try {
            work()
        } catch (e: CancellationException) {
            throw e
        } catch (e: TransferCancelled) {
            throw e
        } catch (e: Throwable) {
            // Also a full memory or a missing class. The target must not stay half done.
            diary.error(categories.joinToString("+") { it.name }, e)
            categories.forEach { ledger.failed(it, e.javaClass.simpleName) }
            note(onError, label)
        }
        categories.forEach(ledger::finish)
    }

    // ---- Every ending -------------------------------------------------------

    suspend fun run(work: suspend () -> Unit): MigrationResult = try {
        work()
        checkCancelled()
        succeeded()
    } catch (_: TransferCancelled) {
        withContext(NonCancellable) { stopped() }
    } catch (e: TransferStopped) {
        diary.add(DiaryCode.ERROR, "where" to stage.ifEmpty { "Start" }, "type" to "STOPPED", "id" to e.id)
        withContext(NonCancellable) { failed(e.message.orEmpty(), "") }
    } catch (e: CancellationException) {
        // The app itself is shutting the work down. The target comes first.
        withContext(NonCancellable) { stopped() }
        throw e
    } catch (e: Throwable) {
        diary.error(stage.ifEmpty { "Start" }, e)
        withContext(NonCancellable) {
            failed(CoreMessages.text(CoreMessageId.GENERIC_ERROR, e.javaClass.simpleName), e.stackTraceToString().take(1_000))
        }
    }

    private suspend fun succeeded(): MigrationResult {
        val rows = ledger.snapshot()
        val open = rows.filter { it.state == StepState.FAILED || it.state == StepState.PARTIAL }
        end(if (open.isEmpty()) ScriptProtocol.EXIT_COMPLETE else ScriptProtocol.EXIT_PARTIAL)
        if (open.isEmpty()) return MigrationResult.Success("", notes.toList(), Workspace.LOG_FILE)
        return MigrationResult.Partial(
            message = CoreMessages.text(CoreMessageId.ITEM_ATTENTION),
            successItems = (rows - open.toSet()).map { it.category.name },
            // The notes say in words what happened, the table shows it as numbers.
            failedItems = emptyList(),
            warnings = notes.toList(),
            logPath = Workspace.LOG_FILE
        )
    }

    private suspend fun stopped(): MigrationResult {
        val clean = undo()
        end(if (clean) ScriptProtocol.EXIT_CANCELLED_ROLLED_BACK else ScriptProtocol.EXIT_CANCELLED_ROLLBACK_INCOMPLETE)
        return MigrationResult.Failure(
            CoreMessages.text(CoreMessageId.CANCELLED), "", Workspace.LOG_FILE,
            if (clean) Aftermath.CANCELLED else Aftermath.CANCELLED_INCOMPLETE
        )
    }

    private suspend fun failed(message: String, detail: String): MigrationResult {
        val wasChanged = changed
        val clean = undo()
        end(
            when {
                !wasChanged -> ScriptProtocol.EXIT_VALIDATION_FAILED
                clean -> ScriptProtocol.EXIT_FAILED_ROLLED_BACK
                else -> ScriptProtocol.EXIT_FAILED_ROLLBACK_INCOMPLETE
            }
        )
        return MigrationResult.Failure(
            message, detail, Workspace.LOG_FILE,
            when {
                !wasChanged -> Aftermath.UNTOUCHED
                clean -> Aftermath.ROLLED_BACK
                else -> Aftermath.ROLLBACK_INCOMPLETE
            }
        )
    }

    /** True when the target is as it was before the transfer. */
    private suspend fun undo(): Boolean {
        if (!changed) {
            // Nothing was written, so the fresh backup is a copy of the target.
            if (backup.isNotEmpty()) {
                RootHelper.exec("rm -rf ${RootHelper.shellQuote(backup)}")
                // The last BACKUP line counts. Nobody may offer the deleted one.
                workspace.journal(TransferJournal.formatBackup(nowSeconds(), ""))
            }
            return true
        }
        workspace.flush()
        stage = "Restore"
        val ok = script.restore(backup) == ScriptProtocol.EXIT_COMPLETE
        diary.add(DiaryCode.RESTORE, "ok" to ok)
        return ok
    }

    private suspend fun end(code: Int) {
        for (row in ledger.snapshot()) diary.add(
            DiaryCode.END, "category" to row.category, "state" to row.state, "moved" to row.moved, "left" to row.skipped,
            "there" to row.there, "reason" to row.note.ifEmpty { null }
        )
        val status = when (code) {
            ScriptProtocol.EXIT_COMPLETE -> "COMPLETE"
            ScriptProtocol.EXIT_PARTIAL -> "PARTIAL"
            ScriptProtocol.EXIT_CANCELLED_ROLLED_BACK -> "CANCELLED"
            ScriptProtocol.EXIT_CANCELLED_ROLLBACK_INCOMPLETE -> "CANCELLED_NOT_PUT_BACK"
            ScriptProtocol.EXIT_FAILED_ROLLED_BACK -> "FAILED"
            ScriptProtocol.EXIT_FAILED_ROLLBACK_INCOMPLETE -> "FAILED_NOT_PUT_BACK"
            else -> "NOT_STARTED"
        }
        diary.add(DiaryCode.END, "status" to status, "exit" to code)
        workspace.journal(TransferJournal.formatEnd(nowSeconds(), code))
        workspace.flush()
    }

    private fun nowSeconds() = System.currentTimeMillis() / 1000
}
