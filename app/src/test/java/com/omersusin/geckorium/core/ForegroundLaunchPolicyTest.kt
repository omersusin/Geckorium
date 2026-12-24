package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ForegroundLaunchPolicyTest {
    private val start = 1_800_000_000_000L
    private val minute = 60L * 1000L

    @Test
    fun coldStartCountsOnceAndShortSwitchDoesNot() {
        val (foreground, counted) = ForegroundLaunchPolicy.onStart(ForegroundLaunchState(), start)
        assertTrue(counted)
        assertTrue(foreground.hasForeground)

        val background = ForegroundLaunchPolicy.onStop(foreground, start + 5 * minute)
        val (returned, countedAgain) =
            ForegroundLaunchPolicy.onStart(background, start + 10 * minute)
        assertFalse(countedAgain)
        assertEquals(0L, returned.backgroundedAt)
    }

    @Test
    fun returnAfterThirtyMinutesCountsAsLaterLaunch() {
        val foreground = ForegroundLaunchState(hasForeground = true, backgroundedAt = 0L)
        val background = ForegroundLaunchPolicy.onStop(foreground, start)
        val (returnedAtBoundary, countedAtBoundary) =
            ForegroundLaunchPolicy.onStart(background, start + ForegroundLaunchPolicy.BACKGROUND_GAP_MS)
        assertTrue(countedAtBoundary)
        assertEquals(0L, returnedAtBoundary.backgroundedAt)

        val (_, countedLater) =
            ForegroundLaunchPolicy.onStart(background, start + 45 * minute)
        assertTrue(countedLater)
    }

    @Test
    fun oneMillisecondShortOfGapDoesNotCount() {
        val background = ForegroundLaunchPolicy.onStop(
            ForegroundLaunchState(hasForeground = true), start
        )
        val (_, counted) = ForegroundLaunchPolicy.onStart(
            background,
            start + ForegroundLaunchPolicy.BACKGROUND_GAP_MS - 1
        )
        assertFalse(counted)
    }

    @Test
    fun clockRollbackDoesNotCount() {
        val background = ForegroundLaunchPolicy.onStop(
            ForegroundLaunchState(hasForeground = true), start
        )
        val (_, counted) = ForegroundLaunchPolicy.onStart(background, start - minute)
        assertFalse(counted)
    }
}
