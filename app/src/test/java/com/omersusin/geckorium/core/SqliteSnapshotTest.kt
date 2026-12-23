package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SqliteSnapshotTest {

    @Test
    fun planCopiesMainWalAndJournalButNeverShm() {
        val existing = setOf(
            "/src/places.sqlite",
            "/src/places.sqlite-wal",
            "/src/places.sqlite-shm",
            "/src/places.sqlite-journal"
        )
        val plan = SqliteSnapshot.snapshotPlan(
            "/src/places.sqlite",
            "/dst/places.sqlite"
        ) { it in existing }
        assertEquals(
            listOf(
                "/src/places.sqlite" to "/dst/places.sqlite",
                "/src/places.sqlite-wal" to "/dst/places.sqlite-wal",
                "/src/places.sqlite-journal" to "/dst/places.sqlite-journal"
            ),
            plan
        )
        assertTrue(plan.none { it.second.endsWith("-shm") })
        assertFalse(plan.any { it.first.endsWith("-shm") })

        val onlyShm = SqliteSnapshot.snapshotPlan(
            "/src/x.sqlite",
            "/dst/x.sqlite"
        ) { it == "/src/x.sqlite-shm" }
        assertTrue(onlyShm.isEmpty())
        assertEquals(
            listOf("-journal"),
            SqliteSnapshot.suffixesFor("/src/x.sqlite") {
                it == "/src/x.sqlite-journal"
            }
        )
    }

    @Test
    fun onlyExactOkPassesChecks() {
        assertTrue(SqliteSnapshot.evaluateCheckResults("ok").ok)
        assertTrue(SqliteSnapshot.evaluateCheckResults("ok", "ok").ok)
        assertFalse(SqliteSnapshot.evaluateCheckResults("malformed", null).ok)
        assertFalse(SqliteSnapshot.evaluateCheckResults("ok", "corrupt").ok)
        assertFalse(SqliteSnapshot.evaluateCheckResults(null, null).ok)
        assertFalse(SqliteSnapshot.evaluateCheckResults("", "ok").ok)
        val failed = SqliteSnapshot.evaluateCheckResults("row 1 missing", "ok")
        assertTrue(failed.errors.any { it.contains("quick_check") })
        assertFalse(failed.ok)
    }
}
