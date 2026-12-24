package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSpacePolicyTest {

    @Test
    fun requiredSpaceIncludesDoubleEstimateAndHeadroom() {
        assertEquals(StorageSpacePolicy.HEADROOM_KB, StorageSpacePolicy.requiredKb(0))
        assertEquals(2_048L + StorageSpacePolicy.HEADROOM_KB, StorageSpacePolicy.requiredKb(1024))
        assertEquals(StorageSpacePolicy.requiredKb(0), StorageSpacePolicy.requiredKb(-5))
    }

    @Test
    fun fitsOnlyWhenEnoughSpaceIsReported() {
        assertTrue(StorageSpacePolicy.fits(1000, 1000))
        assertFalse(StorageSpacePolicy.fits(999, 1000))
    }

    @Test
    fun parsesSpaceOutputAndFormatsMessage() {
        val out = "SPACE total=1024 avail=2048"
        assertEquals(1024L, StorageSpacePolicy.parseKeyValue(out, "total"))
        assertEquals(2048L, StorageSpacePolicy.parseKeyValue(out, "avail"))
        assertEquals(1L, StorageSpacePolicy.megabytes(1))
        assertEquals(2L, StorageSpacePolicy.megabytes(1025))
        val msg = StorageSpacePolicy.failureMessage(1024, 2048)
        assertTrue(msg.contains("need about 2 MB"))
        assertTrue(msg.contains("only 1 MB"))
    }
}
