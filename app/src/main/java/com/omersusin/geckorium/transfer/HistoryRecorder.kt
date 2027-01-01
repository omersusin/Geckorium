package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.CategoryTally
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.storage.HistoryRecord
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.core.storage.HistoryTally
import com.omersusin.geckorium.core.storage.TransferMode
import com.omersusin.geckorium.model.MigrationResult

/** Turns a finished transfer into one history row. Pure, so it is unit tested. */
internal object HistoryRecorder {

    fun record(work: WorkState.Transferred, log: List<String>): HistoryRecord {
        val source = work.request.source
        val target = work.request.target
        val result = work.result
        return HistoryRecord(
            createdAt = work.finishedAt,
            sourcePackage = source.packageName,
            sourceLabel = source.label,
            sourceEngine = source.engine.name,
            targetPackage = target.packageName,
            targetLabel = target.label,
            targetEngine = target.engine.name,
            route = TransferRouter.route(
                source.engine, target.engine, sourceAdapterId = source.sourceAdapterId
            ).route.name,
            mode = TransferMode.forEngines(source.engine, target.engine).name,
            selectedCategories = work.request.categories.map { it.name },
            extensionDecisions = work.request.extensionDecisions,
            status = when (work.outcome) {
                Outcome.COMPLETE -> HistoryStatus.COMPLETE
                Outcome.PARTIAL -> HistoryStatus.PARTIAL
                Outcome.CANCELLED -> HistoryStatus.CANCELLED
                Outcome.FAILED -> HistoryStatus.FAILED
            },
            errorCode = when (result) {
                is MigrationResult.Success -> "OK"
                is MigrationResult.Partial -> "PARTIAL"
                is MigrationResult.Failure -> result.aftermath.name
                is MigrationResult.Progress -> "UNKNOWN"
            },
            summary = when (result) {
                is MigrationResult.Success -> result.summary
                is MigrationResult.Partial -> result.message
                is MigrationResult.Failure -> result.error
                is MigrationResult.Progress -> ""
            },
            safeLog = log.joinToString("\n"),
            durationMs = work.duration,
            backupPath = work.backupPath,
            tallies = work.tallies.map { it.toHistory() },
            warnings = warnings(result)
        )
    }

    fun warnings(result: MigrationResult): List<String> = when (result) {
        is MigrationResult.Success -> result.warnings
        is MigrationResult.Partial -> (result.failedItems + result.warnings).distinct()
        else -> emptyList()
    }

    fun CategoryTally.toHistory() = HistoryTally(
        category = category.name,
        state = state.takeUnless { it == StepState.ACTIVE || it == StepState.PENDING }?.name
            ?: StepState.SKIPPED.name,
        moved = moved,
        skipped = skipped,
        there = there
    )
}
