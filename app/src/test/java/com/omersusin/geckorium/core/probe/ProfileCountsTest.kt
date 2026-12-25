package com.omersusin.geckorium.core.probe

import com.omersusin.geckorium.core.capability.TransferCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class ProfileCountsTest {

    @Test
    fun linesOfTheProbeBecomeNumbers() {
        val out = "noise\n" + ProfileCounts.line(TransferCategory.HISTORY, 5325) + "\n" +
            ProfileCounts.line(TransferCategory.PASSWORDS, 0) + "\nCOUNT\tNEW_THING\t4\nCOUNT\tCOOKIES\t-3\nCOUNT\tCOOKIES\tx\n"
        assertEquals(
            mapOf(TransferCategory.HISTORY to 5325L, TransferCategory.PASSWORDS to 0L), ProfileCounts.parse(out)
        )
    }

    @Test
    fun bookmarksAreCountedInEveryFolder() {
        val json = """{"roots":{
            "bookmark_bar":{"type":"folder","children":[{"type":"url"},{"type":"folder","children":[{"type":"url"},{"type":"url"}]}]},
            "synced":{"type":"folder","children":[{"type":"url"}]},"sync_transaction_version":"1"}}"""
        assertEquals(4, ProfileCounts.chromiumBookmarks(json))
        assertEquals(0, ProfileCounts.chromiumBookmarks("{}"))
    }

    @Test
    fun privateTabsAreNotCounted() {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).apply { writeInt(5); writeInt(7); writeInt(3); writeInt(0); writeInt(0) }
        assertEquals(4, ProfileCounts.chromiumTabs(bytes.toByteArray()))
        assertEquals(2, ProfileCounts.geckoTabs("""{"version":2,"sessionStateTuples":[{},{}]}"""))
    }

    @Test
    fun queriesOnlyCount() {
        for (kind in ProfileCounts.Kind.entries) {
            for (sql in ProfileCounts.queries(kind).values.flatten()) {
                assertTrue(sql, sql.startsWith("SELECT COUNT(") || sql.startsWith("SELECT (SELECT COUNT("))
            }
        }
    }
}
