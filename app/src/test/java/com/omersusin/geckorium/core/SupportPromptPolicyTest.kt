package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SupportPromptPolicyTest {

    private val now = 1_800_000_000_000L
    private val day = 24L * 60L * 60L * 1000L

    private fun eligibleBase() = SupportPromptData(
        installFirstSeenAt = now - 10 * day,
        appLaunchCount = 2,
        successfulTransferCount = 3
    )

    @Test
    fun firstLaunchAndFewerThanThreeSuccessesNeverShow() {
        val firstLaunch = SupportPromptPolicy.recordLaunch(SupportPromptData(), now)
        assertEquals(1, firstLaunch.appLaunchCount)
        assertEquals(now, firstLaunch.installFirstSeenAt)
        assertFalse(
            SupportPromptPolicy.shouldShow(
                firstLaunch.copy(successfulTransferCount = 3),
                now,
                isSuccessResult = true,
                isMigrating = false,
                isRestoring = false
            )
        )
        var data = SupportPromptData(appLaunchCount = 2)
        data = SupportPromptPolicy.recordSuccessfulTransfer(data)
        assertFalse(SupportPromptPolicy.shouldShow(data, now, true, false, false))
        data = SupportPromptPolicy.recordSuccessfulTransfer(data)
        assertFalse(SupportPromptPolicy.shouldShow(data, now, true, false, false))
        data = SupportPromptPolicy.recordSuccessfulTransfer(data)
        assertEquals(3, data.successfulTransferCount)
        assertTrue(SupportPromptPolicy.shouldShow(data, now, true, false, false))
    }

    @Test
    fun launchAndSuccessCountersAccumulateIdempotently() {
        val first = SupportPromptPolicy.recordLaunch(SupportPromptData(), now)
        val second = SupportPromptPolicy.recordLaunch(first, now + 1000L)
        assertEquals(1, first.appLaunchCount)
        assertEquals(2, second.appLaunchCount)
        assertEquals(now, second.installFirstSeenAt)
        assertEquals(1, SupportPromptPolicy.recordSuccessfulTransfer(first).successfulTransferCount)
    }

    @Test
    fun transferCounterIsIdempotentForSameTransferId() {
        val first = SupportPromptPolicy.recordSuccessfulTransfer(eligibleBase(), "transfer-1")
        val duplicate = SupportPromptPolicy.recordSuccessfulTransfer(first, "transfer-1")
        val next = SupportPromptPolicy.recordSuccessfulTransfer(duplicate, "transfer-2")
        assertEquals(4, first.successfulTransferCount)
        assertEquals(4, duplicate.successfulTransferCount)
        assertEquals(5, next.successfulTransferCount)
        assertEquals("transfer-2", next.lastCountedTransferId)
    }

    @Test
    fun partialFailedCancelledOrRestoreOutcomesNeverShow() {
        val base = eligibleBase()
        assertFalse(SupportPromptPolicy.shouldShow(base, now, false, false, false))
        assertFalse(SupportPromptPolicy.shouldShow(base, now, true, true, false))
        assertFalse(SupportPromptPolicy.shouldShow(base, now, true, false, true))
    }

    @Test
    fun dismissalSnoozesForThirtyDays() {
        val base = eligibleBase()
        val shown = SupportPromptPolicy.recordShown(base, now, "3.0.0")
        assertEquals(now, shown.lastShownAt)
        assertEquals("3.0.0", shown.lastShownVersion)
        val snoozed = SupportPromptPolicy.recordSnooze(shown, now)
        assertEquals(now + 30 * day, snoozed.snoozedUntil)
        assertFalse(SupportPromptPolicy.shouldShow(snoozed, now + 29 * day, true, false, false))
        assertFalse(SupportPromptPolicy.shouldShow(snoozed, now + 30 * day - 1, true, false, false))
        assertTrue(SupportPromptPolicy.shouldShow(snoozed, now + 30 * day, true, false, false))
    }

    @Test
    fun permanentDismissNeverShowsAgainEvenAfterCooldownOrRecordedLaunches() {
        val data = SupportPromptPolicy.recordDontShowAgain(eligibleBase(), now)
        assertTrue(data.dontShow)
        val later = SupportPromptPolicy.recordLaunch(data, now + 365 * day)
        assertTrue(later.dontShow)
        assertFalse(SupportPromptPolicy.shouldShow(later, now + 1000 * day, true, false, false))
        val afterNotification = SupportPromptPolicy.recordShown(later, now + 5 * day, "9.0.0")
        assertTrue(afterNotification.dontShow)
        assertFalse(
            SupportPromptPolicy.shouldShow(
                afterNotification,
                now + 1000 * day,
                true,
                false,
                false
            )
        )
    }

    @Test
    fun versionChangesDoNotResetSnoozeOrPermanentDismissal() {
        val snoozed = SupportPromptPolicy.recordSnooze(eligibleBase(), now)
        val simulatedUpgrade = snoozed.copy(lastShownVersion = "3.0.0")
        val shownNewVersion = SupportPromptPolicy.recordShown(simulatedUpgrade, now + day, "4.0.0")
        assertEquals(now + 30 * day, shownNewVersion.snoozedUntil)
        assertFalse(
            SupportPromptPolicy.shouldShow(
                shownNewVersion,
                now + 29 * day,
                true,
                false,
                false
            )
        )
        val permanent = SupportPromptPolicy.recordDontShowAgain(snoozed, now)
        assertEquals(permanent.dontShow, true)
        assertEquals(permanent.snoozedUntil, now + 30 * day)
    }
}
