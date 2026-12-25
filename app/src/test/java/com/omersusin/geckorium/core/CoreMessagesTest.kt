package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreMessagesTest {

    private fun only(raw: String) = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>().single()

    /** Values that look like what the engine really puts in. */
    private val samples = listOf("Firefox Beta", "14", "2", "3")

    @Test
    fun everySentenceIsRecognisedAgain() {
        for (id in CoreMessages.SENTENCES.keys) {
            val used = Regex("\\{(\\d)\\}").findAll(CoreMessages.SENTENCES.getValue(id))
                .map { it.groupValues[1].toInt() }.toSortedSet()
            val text = CoreMessages.text(id, *samples.toTypedArray())
            val message = only(text)
            assertEquals(text, id, message.id)
            assertEquals(text, used.map { samples[it] }, message.args)
        }
    }

    @Test
    fun aNameWithALineBreakDoesNotSplitTheSentence() {
        val message = only(CoreMessages.text(CoreMessageId.HISTORY_NONE, "My\n Browser"))
        assertEquals(listOf("My Browser"), message.args)
    }

    @Test
    fun unknownTextComesBackUnchanged() {
        val raw = "Something new\nCould not determine the browser engine."
        val parts = CoreMessages.parse(raw)
        assertEquals("Something new", (parts.first() as CoreSegment.Text).text)
        assertEquals(CoreMessageId.ENGINE_UNKNOWN, (parts.last() as CoreSegment.Message).id)
        assertTrue(CoreMessages.parse("").isEmpty())
    }

    // ---- Sentences of earlier versions. Rows in History still hold them. --------

    @Test
    fun oldExtensionOutcomesAreStillUnderstood() {
        fun check(raw: String, id: CoreMessageId, vararg args: String) {
            val message = only(raw)
            assertEquals(raw, id, message.id)
            assertEquals(raw, args.toList(), message.args)
        }
        check(
            "uBlock Origin: already installed in the target; no transferable settings data",
            CoreMessageId.EXT_INSTALLED_NO_DATA, "uBlock Origin"
        )
        check(
            "uBlock Origin: already installed in the target; imported 5 new setting(s); " +
                "preserved 10 existing target setting(s)",
            CoreMessageId.EXT_INSTALLED_MERGED, "uBlock Origin", "5", "10"
        )
        check(
            "uBlock Origin: already installed in the target; existing settings preserved; no new settings imported",
            CoreMessageId.EXT_INSTALLED_PRESERVED, "uBlock Origin"
        )
        check(
            "Some Extension: store lookup was blocked for Bare Browser; open manual search to choose the extension",
            CoreMessageId.EXT_STORE_LOOKUP_BLOCKED, "Some Extension", "Bare Browser"
        )
        check(
            "Some Extension: no exact extension store match for Bare Browser; a store search page will open",
            CoreMessageId.EXT_NO_STORE_MATCH, "Some Extension", "Bare Browser"
        )
        check(
            "Some Extension: imported 3 new setting(s); preserved 4 existing target setting(s)",
            CoreMessageId.EXT_MERGE_IMPORTED_PRESERVED, "Some Extension", "3", "4"
        )
        check(
            "Some Extension: existing target settings preserved; no new keys to import",
            CoreMessageId.EXT_PRESERVED_NO_NEW, "Some Extension"
        )
    }

    @Test
    fun oldSummaryKeepsVisitsAndAddressesApart() {
        val raw = "Cross-engine migration completed. Imported 102 bookmark(s) and 469 history " +
            "visits (5325 URLs). Backup: /data/local/tmp/geckorium/backup_1"
        val messages = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>()
        assertEquals(
            listOf(CoreMessageId.CROSS_COMPLETED, CoreMessageId.IMPORTED_GECKO, CoreMessageId.BACKUP_NOTE),
            messages.map { it.id }
        )
        assertEquals(listOf("102", "469", "5325"), messages[1].args)
    }

    @Test
    fun oldCookieCountsAreStillUnderstood() {
        val message = only(
            "Imported 10 cookie(s) into Bare Browser (10 skipped: 2 blank fields, 3 invalid host or path, " +
                "4 expired, 1 write errors; 5 existing updated)."
        )
        assertEquals(CoreMessageId.COOKIES_IMPORTED, message.id)
        assertEquals(listOf("10", "Bare Browser", "10", "2", "3", "4", "1", "5"), message.args)
    }

    @Test
    fun oldEngineErrorIsStillUnderstood() {
        assertEquals(
            CoreMessageId.ENGINE_UNKNOWN,
            only("Could not determine the browser engine. Open both browsers once and retry.").id
        )
    }

    @Test
    fun oldBookmarkMergeIsStillUnderstood() {
        val message = only(
            " 102 new bookmark(s) were merged into Bare Browser (918 duplicate or already-present bookmark(s) skipped)."
        )
        assertEquals(CoreMessageId.BOOKMARKS_MERGED, message.id)
        assertEquals(listOf("102", "Bare Browser", "918"), message.args)
        assertTrue(message.fallback.contains("Bare Browser"))
    }
}
