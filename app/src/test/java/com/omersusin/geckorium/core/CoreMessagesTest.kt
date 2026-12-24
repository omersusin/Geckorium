package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreMessagesTest {

    @Test
    fun extensionNoDataOutcomeMapsToStableId() {
        val segments = CoreMessages.parse(
            "uBlock Origin: already installed in the target; no transferable settings data"
        )
        val message = segments.filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_INSTALLED_NO_DATA, message.id)
        assertEquals(listOf("uBlock Origin"), message.args)
    }

    @Test
    fun installedMergeOutcomeMapsCountsAndPreservedPolicy() {
        val raw = "uBlock Origin: " + ExtensionOutcomeMessages.installedWarning(
            imported = 5,
            noData = false,
            failed = false,
            warning = null,
            existingPreserved = 10
        )
        val message = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_INSTALLED_MERGED, message.id)
        assertEquals(listOf("uBlock Origin", "5", "10"), message.args)
    }

    @Test
    fun installedPreservedOnlyOutcomeMapsToStableId() {
        val raw = "uBlock Origin: " + ExtensionOutcomeMessages.installedWarning(
            imported = 0,
            noData = false,
            failed = false,
            warning = "existing target settings preserved; no new keys to import",
            existingPreserved = 42
        )
        val message = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_INSTALLED_PRESERVED, message.id)
        assertEquals(listOf("uBlock Origin"), message.args)
    }

    @Test
    fun storeLookupBlockedMapsToStableId() {
        val raw = "Some Extension: " + ExtensionOutcomeMessages.lookupBlockedWarning("Bare Browser")
        val message = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_STORE_LOOKUP_BLOCKED, message.id)
        assertEquals(listOf("Some Extension", "Bare Browser"), message.args)
    }

    @Test
    fun storePathPreservedMergeMessagesMapToStableIds() {
        val merged = CoreMessages.parse(
            "Some Extension: imported 3 new setting(s); preserved 4 existing target setting(s)"
        ).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_MERGE_IMPORTED_PRESERVED, merged.id)
        assertEquals(listOf("Some Extension", "3", "4"), merged.args)

        val preserved = CoreMessages.parse(
            "Some Extension: existing target settings preserved; no new keys to import"
        ).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_PRESERVED_NO_NEW, preserved.id)
        assertEquals(listOf("Some Extension"), preserved.args)
    }

    @Test
    fun unmatchedExtensionUsesTargetNameAndStableId() {
        val raw = "Some Extension: " + ExtensionOutcomeMessages.unmatchedWarning("Bare Browser")
        val message = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.EXT_NO_STORE_MATCH, message.id)
        assertEquals(listOf("Some Extension", "Bare Browser"), message.args)
    }

    @Test
    fun compositeSummaryKeepsHistoryVisitsAndUrlCountsSeparate() {
        val raw = "Cross-engine migration completed. Imported 102 bookmark(s) and 469 history " +
            "visits (5325 URLs). Backup: /data/local/tmp/geckorium/backup_1"
        val messages = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>()
        assertEquals(
            listOf(
                CoreMessageId.CROSS_COMPLETED,
                CoreMessageId.IMPORTED_GECKO,
                CoreMessageId.BACKUP_NOTE
            ),
            messages.map { it.id }
        )
        assertEquals(listOf("102", "469", "5325"), messages[1].args)
    }

    @Test
    fun structuredCookieMessageExposesReasonCounts() {
        val raw = CookieImportCounts(
            blankFields = 2,
            invalidHostOrPath = 3,
            expired = 4,
            duplicates = 5,
            writeErrors = 1
        ).messageFor(10, "Bare Browser", integrityOk = true)
        val message = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.COOKIES_IMPORTED, message.id)
        assertEquals(
            listOf("10", "Bare Browser", "10", "2", "3", "4", "1", "5"),
            message.args
        )
    }

    @Test
    fun engineErrorWithoutPackageNamesStillMaps() {
        val message = CoreMessages.parse(
            "Could not determine the browser engine. Open both browsers once and retry."
        ).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.ENGINE_UNKNOWN, message.id)
    }

    @Test
    fun dynamicTargetBookmarkMessageMapsWithArguments() {
        val raw = " 102 new bookmark(s) were merged into Bare Browser " +
            "(918 duplicate or already-present bookmark(s) skipped)."
        val message = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()
        assertEquals(CoreMessageId.BOOKMARKS_MERGED, message.id)
        assertEquals(listOf("102", "Bare Browser", "918"), message.args)
        assertTrue(message.fallback.contains("Bare Browser"))
    }
}
