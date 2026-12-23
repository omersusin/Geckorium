package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TabVisitRepairTest {

    private val unixMillis = 1_700_000_000_000L

    @Test
    fun acceptsHistoricalAndNearFutureAccessTimes() {
        val now = unixMillis
        assertTrue(CrossEngineConverter.isValidTabAccessMillis(946_684_800_000L, now))
        assertTrue(CrossEngineConverter.isValidTabAccessMillis(now - 1_000L, now))
        assertTrue(CrossEngineConverter.isValidTabAccessMillis(now + 86_400_000L, now))
    }

    @Test
    fun rejectsMissingPre2000AndFarFutureAccessTimes() {
        val now = unixMillis
        assertFalse(CrossEngineConverter.isValidTabAccessMillis(0L, now))
        assertFalse(CrossEngineConverter.isValidTabAccessMillis(946_684_799_999L, now))
        assertFalse(CrossEngineConverter.isValidTabAccessMillis(now + 86_400_001L, now))
    }

    @Test
    fun chromiumTabVisitTurnsUnixMillisInto1601EpochMicros() {
        val expected = unixMillis * 1000L + 11_644_473_600_000_000L
        assertEquals(expected, CrossEngineConverter.chromiumTabVisitTime(unixMillis))
        assertEquals(0L, CrossEngineConverter.chromiumTabVisitTime(0L))
    }
}
