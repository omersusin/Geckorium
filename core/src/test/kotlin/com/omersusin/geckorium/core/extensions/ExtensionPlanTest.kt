package com.omersusin.geckorium.core.extensions

import com.omersusin.geckorium.core.capability.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExtensionPlanTest {

    private val listFile = listOf(File("src/main/resources/geckorium/extension_ids.tsv"), File("core/src/main/resources/geckorium/extension_ids.tsv"))
        .first { it.isFile }
    private val twins = ExtensionTwins(listFile.readText())

    private val ublockChrome = "cjpalhdlnbpafiamejdnhcphjbkeiagm"
    private val ublockFirefox = "uBlock0@raymondhill.net"

    @Test
    fun everyLineOfTheListIsWellFormed() {
        val rows = listFile.readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }
        assertTrue(rows.size > 80)
        for (row in rows) {
            assertEquals(row.toString(), 4, row.size)
            assertTrue(row.toString(), row[0] in setOf("same", "gone", "instead"))
            assertTrue(row.toString(), Regex("[a-p]{32}").matches(row[1]))
            assertTrue(row.toString(), row[2].isNotBlank() && row[3].isNotBlank())
        }
        val real = rows.filter { it[0] != "instead" }
        assertEquals("two lines for one extension", real.size, real.map { it[1] }.toSet().size)
        assertEquals("two lines for one add-on", real.size, real.map { it[2] }.toSet().size)
    }

    @Test
    fun pairsWorkInBothDirections() {
        assertEquals(ublockFirefox, twins.twin(ublockChrome))
        assertEquals(ublockChrome, twins.twin(ublockFirefox))
        assertNull(twins.twin("unknown@example.org"))
    }

    @Test
    fun storeLinksLeadToARealPage() {
        assertEquals(
            "https://addons.mozilla.org/android/addon/uBlock0%40raymondhill.net/",
            twins.storeUrl(ublockChrome, "uBlock Origin", EngineKind.GECKO)
        )
        // Its page in the Chrome Web Store is gone, so the link goes to another one.
        val link = twins.storeUrl(ublockFirefox, "uBlock Origin", EngineKind.CHROMIUM)
        assertTrue(link, link.startsWith("https://chromewebstore.google.com/") && ublockChrome !in link)
        assertEquals(
            "https://chromewebstore.google.com/search/My%20%26%20Tool",
            twins.storeUrl("my@tool", "My & Tool", EngineKind.CHROMIUM)
        )
        assertEquals(
            "https://addons.mozilla.org/android/search/?q=Some%20Tool",
            twins.storeUrl("p".repeat(32), "Some Tool", EngineKind.GECKO)
        )
    }

    private fun action(source: EngineKind, target: EngineKind, runs: Boolean = true) = ExtensionPlan.of(
        source, target, listOf(BrowserExtension("a@b", "A")), emptyList(), runs, twins
    ).decisions.single().action

    @Test
    fun theActionDependsOnThePairOfEngines() {
        assertEquals(ExtensionAction.COPY, action(EngineKind.GECKO, EngineKind.GECKO))
        assertEquals(ExtensionAction.COPY, action(EngineKind.CHROMIUM, EngineKind.CHROMIUM))
        assertEquals(ExtensionAction.BRIDGE, action(EngineKind.GECKO, EngineKind.CHROMIUM))
        assertEquals(ExtensionAction.STORE_LINKS_ONLY, action(EngineKind.CHROMIUM, EngineKind.GECKO))
        assertEquals(ExtensionAction.UNAVAILABLE, action(EngineKind.GECKO, EngineKind.CHROMIUM, runs = false))
    }

    @Test
    fun anInstalledExtensionIsRecognisedByIdThenPairThenName() {
        val inTarget = listOf(
            BrowserExtension(ublockChrome, "uBlock Origin"),
            BrowserExtension("x".repeat(3), "Dark-Mode Tool")
        )
        assertNotNull(ExtensionPlan.find(BrowserExtension(ublockFirefox, "other name"), inTarget, twins))
        assertNotNull(ExtensionPlan.find(BrowserExtension("dark@tool", "Dark Mode Tool"), inTarget, twins))
        assertNull(ExtensionPlan.find(BrowserExtension("dark@tool", "Dark Mode"), inTarget, twins))
        // A name in another script has no letters in common and must not match everything.
        assertNull(ExtensionPlan.find(BrowserExtension("z@z", "—"), listOf(BrowserExtension("y@y", "…")), twins))
    }

    @Test
    fun namesFromFilesStayOnOneLine() {
        assertEquals("A B", BrowserExtension.cleanName(" A\n\u0007 B ", "id"))
        assertEquals("id", BrowserExtension.cleanName("\n", "id"))
        assertEquals(160, BrowserExtension.cleanName("x".repeat(500), "id").length)
    }
}
