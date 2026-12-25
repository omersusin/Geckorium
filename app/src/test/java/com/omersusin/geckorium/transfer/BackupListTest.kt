package com.omersusin.geckorium.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupListTest {

    @Test
    fun theListIsReadFromOneCommand() {
        val list = BackupStore.parse(
            "BACKUP\t/data/local/tmp/geckorium/backup_20261225_031012\t1\n" +
                "CREATED_AT_MS=1798161012000\nTARGET_PACKAGE=org.mozilla.firefox_beta\nTOTAL_BYTES=25731292\n" +
                "BACKUP\t/data/local/tmp/geckorium/backup_20261225_041012_safety\t1\r\n" +
                "CREATED_AT_MS=1798164612000\nTARGET_PACKAGE=bad;name\n" +
                "BACKUP\t/data/local/tmp/geckorium/backup_20261224_010000\t0\n" +
                "BACKUP\t/data/local/tmp/geckorium/../evil\t1\nTARGET_PACKAGE=evil.app\n"
        )
        assertEquals(3, list.size)
        assertTrue("newest first", list[0].safety)
        assertEquals("a name that is no package is not shown", "", list[0].targetPackage)
        assertEquals("org.mozilla.firefox_beta", list[1].targetPackage)
        assertEquals(25731292L, list[1].bytes)
        assertFalse("no COMPLETE marker", list[2].usable)
        assertTrue("the date comes from the name", list[2].createdAt > 0)
        assertEquals(25731292L, BackupState(list).totalBytes)
    }
}
