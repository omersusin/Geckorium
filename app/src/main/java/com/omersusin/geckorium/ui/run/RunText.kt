package com.omersusin.geckorium.ui.run

import android.content.Context
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.model.MigrationResult.Aftermath
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.transfer.Outcome
import com.omersusin.geckorium.transfer.WorkState

/** Words for work in progress and for results. One place, used by every screen. */
object RunText {

    /** What happens right now, from real engine state. */
    fun now(context: Context, work: WorkState.Active): String = when (work) {
        is WorkState.Restoring ->
            if (work.targetLabel.isBlank()) context.getString(R.string.run_restoring_any)
            else context.getString(R.string.run_restoring, work.targetLabel)
        is WorkState.Transferring -> transferring(context, work)
    }

    private fun transferring(context: Context, work: WorkState.Transferring): String {
        if (work.cancelling) return context.getString(R.string.run_cancelling)
        val active = work.tallies.firstOrNull { it.state == StepState.ACTIVE }
        if (active != null) return context.getString(moving(active.category))
        val phase = work.phaseName.uppercase()
        val started = work.tallies.any { it.state != StepState.PENDING }
        return when {
            started && work.tallies.none { it.state == StepState.PENDING } ->
                context.getString(R.string.run_finishing)
            phase.contains("TARGET") || phase.contains("BACKUP") ->
                context.getString(R.string.run_backup, work.request.target.label)
            work.percent <= 1 -> context.getString(R.string.run_preparing)
            else -> context.getString(R.string.run_reading, work.request.source.label)
        }
    }

    private fun moving(category: TransferCategory): Int = when (category) {
        TransferCategory.HISTORY -> R.string.run_history
        TransferCategory.BOOKMARKS -> R.string.run_bookmarks
        TransferCategory.OPEN_TABS -> R.string.run_tabs
        TransferCategory.COOKIES -> R.string.run_cookies
        TransferCategory.PASSWORDS -> R.string.run_passwords
        TransferCategory.ADDRESSES -> R.string.run_addresses
        TransferCategory.EXTENSIONS -> R.string.run_extensions
        TransferCategory.SETTINGS -> R.string.run_settings
        TransferCategory.FIREFOX_ACCOUNT -> R.string.run_account
    }

    fun headline(context: Context, work: WorkState.Transferred): String = when (work.outcome) {
        Outcome.COMPLETE -> context.getString(R.string.done_complete, work.request.target.label)
        Outcome.PARTIAL -> context.getString(R.string.done_partial)
        Outcome.FAILED -> context.getString(R.string.done_failed)
        Outcome.CANCELLED -> context.getString(R.string.done_cancelled)
    }

    fun headline(context: Context, work: WorkState.Restored): String = when {
        !work.ok -> context.getString(R.string.done_restore_failed)
        work.targetLabel.isBlank() -> context.getString(R.string.done_restored_any)
        else -> context.getString(R.string.done_restored, work.targetLabel)
    }

    /** What the failed or stopped run left in the target browser. */
    fun aftermath(context: Context, work: WorkState.Transferred): String? {
        val failure = work.result as? MigrationResult.Failure ?: return null
        val res = when (failure.aftermath) {
            Aftermath.UNTOUCHED -> R.string.after_untouched
            Aftermath.ROLLED_BACK, Aftermath.CANCELLED -> R.string.after_rolled_back
            Aftermath.ROLLBACK_INCOMPLETE, Aftermath.CANCELLED_INCOMPLETE -> R.string.after_incomplete
            Aftermath.UNKNOWN -> R.string.after_unknown
        }
        return context.getString(res, work.request.target.label)
    }

    fun status(status: HistoryStatus): Int = when (status) {
        HistoryStatus.COMPLETE -> R.string.status_complete
        HistoryStatus.PARTIAL -> R.string.status_partial
        HistoryStatus.FAILED -> R.string.status_failed
        HistoryStatus.CANCELLED -> R.string.status_cancelled
        HistoryStatus.UNKNOWN -> R.string.status_unknown
    }

    /** Number or word under a category, for example "2,812, 115 skipped". */
    fun tally(context: Context, state: String, moved: Long, skipped: Long, format: (Long) -> String): String {
        val number = if (moved >= 0) format(moved) else ""
        return when (state) {
            StepState.DONE.name -> number.ifEmpty { context.getString(R.string.step_done) }
            StepState.PARTIAL.name -> when {
                skipped > 0 && number.isNotEmpty() ->
                    context.getString(R.string.step_count_skipped, number, format(skipped))
                number.isNotEmpty() -> number
                else -> context.getString(R.string.step_partial)
            }
            StepState.FAILED.name -> context.getString(R.string.step_failed)
            StepState.ACTIVE.name -> context.getString(R.string.step_active)
            StepState.PENDING.name -> context.getString(R.string.step_waiting)
            else -> context.getString(R.string.step_skipped)
        }
    }
}
