package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TransferRequestCodecTest {

    private val request = TransferRequest(
        source = BrowserRef("org.mozilla.firefox", "Firefox", EngineKind.GECKO),
        target = BrowserRef("org.mozilla.firefox_beta", "Firefox Beta", EngineKind.GECKO),
        options = MigrationOptions(
            categories = setOf(TransferCategory.HISTORY, TransferCategory.EXTENSIONS, TransferCategory.PASSWORDS),
            excludedExtensionIds = setOf("off@example"),
            fullBackupHash = true
        ),
        extensionDecisions = listOf(
            HistoryExtensionDecision("on@example", "On", "COPY", reason = "same engine"),
            HistoryExtensionDecision("off@example", "Off", TransferSetup.LEFT_OUT)
        )
    )

    @Test
    fun pendingRequestSurvivesRoundTrip() {
        val decoded = TransferRequestCodec.decode(TransferRequestCodec.encode(request))
        assertEquals(request, decoded)
    }

    @Test
    fun badOrOldDataIsRejectedInsteadOfGuessed() {
        assertNull(TransferRequestCodec.decode(null))
        assertNull(TransferRequestCodec.decode(""))
        assertNull(TransferRequestCodec.decode("not json"))
        assertNull(TransferRequestCodec.decode("""{"source":{"package":"a","engine":"FUTURE"}}"""))
        assertNull(TransferRequestCodec.decode("""{"source":{"package":"","engine":"GECKO"}}"""))
    }

    @Test
    fun unknownCategoriesAreDroppedOnDecode() {
        val raw = """
            {"source":{"package":"a","label":"A","engine":"GECKO"},
             "target":{"package":"b","label":"B","engine":"GECKO"},
             "categories":["HISTORY","FROM_A_FUTURE_VERSION"],
             "excluded":[],"fullBackupHash":false}
        """.trimIndent()
        val decoded = TransferRequestCodec.decode(raw)
        assertEquals(setOf(TransferCategory.HISTORY), decoded?.options?.categories)
        assertEquals(false, decoded?.options?.fullBackupHash)
        assertEquals(emptyList<HistoryExtensionDecision>(), decoded?.extensionDecisions)
    }
}
