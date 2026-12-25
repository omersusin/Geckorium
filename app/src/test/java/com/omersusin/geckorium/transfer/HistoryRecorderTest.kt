package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.CategoryTally
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.model.MigrationResult
import com.omersusin.geckorium.ui.transfer.StoreList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryRecorderTest {

    private val request = TransferRequest(
        BrowserRef("org.mozilla.firefox", "Firefox", EngineKind.GECKO),
        BrowserRef("org.cromite.cromite", "Cromite", EngineKind.CHROMIUM),
        MigrationOptions(setOf(TransferCategory.EXTENSIONS, TransferCategory.HISTORY)),
        listOf(
            HistoryExtensionDecision("u@x", "uBlock", "BRIDGE"),
            HistoryExtensionDecision("t@x", "", "BRIDGE"),
            HistoryExtensionDecision("n@x", "No", TransferSetup.LEFT_OUT)
        )
    )

    private fun work(outcome: Outcome, result: MigrationResult) = WorkState.Transferred(
        request, startedAt = 1_000, finishedAt = 5_000, outcome = outcome, result = result,
        tallies = listOf(
            CategoryTally(TransferCategory.HISTORY, StepState.DONE, moved = 14, skipped = 0),
            CategoryTally(TransferCategory.EXTENSIONS, StepState.PENDING)
        ),
        backupPath = "/data/local/tmp/geckorium/backup_20261225_031012", historyId = 0
    )

    @Test
    fun aFinishedTransferIsWrittenDownCompletely() {
        val row = HistoryRecorder.record(
            work(Outcome.PARTIAL, MigrationResult.Partial("m", emptyList(), listOf("a"), listOf("a", "b"), "")), listOf("1", "2")
        )
        assertEquals(HistoryStatus.PARTIAL, row.status)
        assertEquals("CROSS_ENGINE", row.route)
        assertEquals(listOf("HISTORY", "EXTENSIONS"), row.selectedCategories)
        assertEquals(4_000L, row.durationMs)
        assertEquals("1\n2", row.safeLog)
        assertEquals("a note is told once", listOf("a", "b"), row.warnings)
        assertEquals(listOf("DONE", "SKIPPED"), row.tallies.map { it.state })
        assertEquals(14L, row.tallies.first().moved)
    }

    @Test
    fun aFailureSaysWhatHappenedToTheTarget() {
        val failure = MigrationResult.Failure("e", "", "", MigrationResult.Aftermath.ROLLED_BACK)
        val row = HistoryRecorder.record(work(Outcome.FAILED, failure), emptyList())
        assertEquals("ROLLED_BACK", row.errorCode)
        assertEquals(HistoryStatus.FAILED, row.status)
        assertFalse(StoreList.isUseful(row))
    }

    @Test
    fun theStoreListHoldsWhatTheUserStillHasToInstall() {
        val row = HistoryRecorder.record(work(Outcome.COMPLETE, MigrationResult.Success("", emptyList(), "")), emptyList())
        assertTrue(StoreList.isUseful(row))
        assertEquals(listOf("uBlock", "t@x"), StoreList.of(row).map { it.name })
    }
}
