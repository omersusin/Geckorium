package com.omersusin.geckorium.core.storage

import com.omersusin.geckorium.core.capability.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryCodecTest {

    @Test
    fun categoriesRoundTripAndAreDeduplicated() {
        val encoded = HistoryRepository.encodeCategories(
            listOf("HISTORY", "OPEN_TABS", "HISTORY", "EXTENSIONS")
        )
        assertEquals(
            listOf("HISTORY", "OPEN_TABS", "EXTENSIONS"),
            HistoryRepository.decodeCategories(encoded)
        )
        assertEquals(emptyList<String>(), HistoryRepository.decodeCategories("not json"))
        assertEquals(emptyList<String>(), HistoryRepository.decodeCategories(null))
    }

    @Test
    fun extensionDecisionsRoundTripDeterministically() {
        val decisions = listOf(
            HistoryExtensionDecision("ext-1", "Reader", "INCLUDE", "SAME_ENGINE_COPY"),
            HistoryExtensionDecision("ext-2", "Shop", "SKIP", "STORE_LINKS_ONLY")
        )
        val encoded = HistoryRepository.encodeDecisions(decisions)
        assertEquals(decisions, HistoryRepository.decodeDecisions(encoded))
        assertEquals(emptyList<HistoryExtensionDecision>(), HistoryRepository.decodeDecisions("{"))
    }

    @Test
    fun freeFormHistoryTextIsRedactedAndTruncatedBeforeStorage() {
        val raw = "Visited https://example.com/private/account?token=secret now token=abc"
        val safe = HistoryRepository.safeText(raw, 500)
        assertFalse(safe.contains("private"))
        assertFalse(safe.contains("secret"))
        assertFalse(safe.toLowerCase().contains("token=abc"))
        assertTrue(safe.contains("https://example.com/[redacted]"))
        assertEquals(10, HistoryRepository.safeText("x".repeat(100), 10).length)
        assertEquals("", HistoryRepository.safeText(null, 10))
    }

    @Test
    fun tokensAreNormalizedToSafeUppercase() {
        assertEquals("PARTIAL", HistoryRepository.safeToken("partial"))
        assertEquals("SAME_ENGINE", HistoryRepository.safeToken(" same_engine "))
        assertFalse(HistoryRepository.safeToken("a b/c").contains(" "))
        assertEquals("UNKNOWN", HistoryRepository.safeToken(""))
        assertEquals("UNKNOWN", HistoryRepository.safeToken(null))
    }

    @Test
    fun statusAndModeMappingCoversUnknownInputs() {
        assertEquals(HistoryStatus.PARTIAL, HistoryStatus.fromStored("PARTIAL"))
        assertEquals(HistoryStatus.UNKNOWN, HistoryStatus.fromStored("SOMETHING"))
        assertEquals(HistoryStatus.UNKNOWN, HistoryStatus.fromStored(null))

        assertEquals(
            TransferMode.WEBVIEW_SOURCE,
            TransferMode.forEngines(EngineKind.WEBVIEW, EngineKind.GECKO)
        )
        assertEquals(
            TransferMode.SAME_ENGINE,
            TransferMode.forEngines(EngineKind.GECKO, EngineKind.GECKO)
        )
        assertEquals(
            TransferMode.CROSS_ENGINE,
            TransferMode.forEngines(EngineKind.GECKO, EngineKind.CHROMIUM)
        )
        assertEquals(
            TransferMode.UNKNOWN,
            TransferMode.forEngines(EngineKind.UNKNOWN, EngineKind.GECKO)
        )
    }
}
