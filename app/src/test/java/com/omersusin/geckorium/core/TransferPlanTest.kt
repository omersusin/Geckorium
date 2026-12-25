package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.TransferCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferPlanTest {

    @Test
    fun noCategoryIsMissing() {
        assertEquals(TransferCategory.entries.toSet(), TransferPlan.ORDER.toSet())
        assertEquals(TransferCategory.entries.size, TransferPlan.ORDER.size)
    }

    @Test
    fun tabsComeLastBecauseTheyMayOpenTheBrowser() {
        assertEquals(TransferCategory.OPEN_TABS, TransferPlan.ORDER.last())
        assertEquals(
            listOf(TransferCategory.HISTORY, TransferCategory.COOKIES, TransferCategory.OPEN_TABS),
            TransferPlan.sort(setOf(TransferCategory.OPEN_TABS, TransferCategory.COOKIES, TransferCategory.HISTORY))
        )
    }

    // ---- Ledger: the numbers that the user sees ----------------------------------

    private fun ledger(vararg categories: TransferCategory) = TransferLedger(categories.toList())

    private fun TransferLedger.row(category: TransferCategory) = snapshot().first { it.category == category }

    @Test
    fun aNumberThatNobodyReportedStaysUnknown() {
        val ledger = ledger(TransferCategory.HISTORY)
        ledger.begin(TransferCategory.HISTORY)
        ledger.finish(TransferCategory.HISTORY)
        assertEquals(StepState.DONE, ledger.row(TransferCategory.HISTORY).state)
        assertFalse(ledger.row(TransferCategory.HISTORY).hasCount)
    }

    @Test
    fun countsAddUpAndSkippedItemsMakeItPartial() {
        val ledger = ledger(TransferCategory.COOKIES)
        ledger.moved(TransferCategory.COOKIES, 10)
        ledger.moved(TransferCategory.COOKIES, 5, skipped = 2)
        ledger.finish(TransferCategory.COOKIES)
        val row = ledger.row(TransferCategory.COOKIES)
        assertEquals(15, row.moved)
        assertEquals(2, row.skipped)
        assertEquals(StepState.PARTIAL, row.state)
    }

    @Test
    fun aFailureIsNeverPaintedOver() {
        val ledger = ledger(TransferCategory.PASSWORDS)
        ledger.failed(TransferCategory.PASSWORDS, "x")
        ledger.partial(TransferCategory.PASSWORDS)
        ledger.finish(TransferCategory.PASSWORDS)
        ledger.close(success = true)
        assertEquals(StepState.FAILED, ledger.row(TransferCategory.PASSWORDS).state)
    }

    @Test
    fun closingAfterAnErrorFailsWhatWasStillOpen() {
        val ledger = ledger(TransferCategory.HISTORY, TransferCategory.COOKIES)
        ledger.begin(TransferCategory.HISTORY)
        ledger.finish(TransferCategory.HISTORY)
        ledger.close(success = false)
        assertEquals(StepState.DONE, ledger.row(TransferCategory.HISTORY).state)
        assertEquals(StepState.FAILED, ledger.row(TransferCategory.COOKIES).state)
    }

    @Test
    fun categoriesThatNobodyChoseNeverAppear() {
        var calls = 0
        val ledger = TransferLedger(listOf(TransferCategory.HISTORY)) { calls++ }
        ledger.moved(TransferCategory.COOKIES, 1)
        assertEquals(0, calls)
        ledger.begin(TransferCategory.HISTORY)
        ledger.begin(TransferCategory.HISTORY)
        assertEquals("the screen hears only about real changes", 1, calls)
        assertTrue(ledger.snapshot().single().category == TransferCategory.HISTORY)
    }
}
