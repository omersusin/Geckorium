package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionBridgeTest {

    @Test
    fun treatsHttp202AnomalyPageAsBlockedNotNoMatch() {
        val body = """
            <html><body>
            <form id="challenge-form" action="//duckduckgo.com/anomaly.js?st=1"></form>
            </body></html>
        """.trimIndent()
        val result = ExtensionBridge.classifyStoreSearch(202, body)
        assertTrue(result is ExtensionBridge.SearchClassification.Blocked)
        assertEquals("http-202", (result as ExtensionBridge.SearchClassification.Blocked).reason)
    }

    @Test
    fun treatsEmptyBodyAndCaptchaAsBlocked() {
        assertTrue(
            ExtensionBridge.classifyStoreSearch(200, "   ") is ExtensionBridge.SearchClassification.Blocked
        )
        val captcha = ExtensionBridge.classifyStoreSearch(
            200,
            "<html>unusual traffic, solve the captcha challenge-form</html>"
        )
        assertEquals(
            "anti-bot",
            (captcha as ExtensionBridge.SearchClassification.Blocked).reason
        )
    }

    @Test
    fun genuineNoResultsPageIsNotBlocked() {
        val result = ExtensionBridge.classifyStoreSearch(
            200,
            "<html><div class=\"result__a\">No results.</div></html>"
        )
        assertEquals(ExtensionBridge.SearchClassification.NoResults, result)
    }

    @Test
    fun extractsCandidatesFromNormalSearchPage() {
        val id = "edibdbjcniadpccecjdfdjjppcpchdlm"
        val html = """
            <a href="//duckduckgo.com/l/?uddg=https%3A%2F%2Fchromewebstore.google.com%2Fdetail%2F$id">x</a>
        """.trimIndent()
        val result = ExtensionBridge.classifyStoreSearch(200, html)
        assertTrue(result is ExtensionBridge.SearchClassification.Candidates)
        assertEquals(
            listOf(id),
            (result as ExtensionBridge.SearchClassification.Candidates).ids
        )
    }

    @Test
    fun wellKnownPrivacyExtensionFallbackResolvesWhenSearchIsBlocked() {
        val match = ExtensionBridge.fallbackStoreMatch("I still don't care about cookies")
        assertEquals("edibdbjcniadpccecjdfdjjppcpchdlm", match?.id)
        assertEquals("I still don't care about cookies", match?.name)
        assertEquals("Dark Reader", ExtensionBridge.fallbackStoreMatch("Dark Reader")?.name)
        assertNull(ExtensionBridge.fallbackStoreMatch("Unknown Extension"))
        assertFalse(ExtensionBridge.fallbackStoreMatch("")?.id?.isNotBlank() == true)

        val found = ExtensionBridge.resolutionForBlockedSearch(
            "I still don't care about cookies",
            "anti-bot"
        )
        assertTrue(found is StoreResolution.Found)
        assertEquals(
            "edibdbjcniadpccecjdfdjjppcpchdlm",
            (found as StoreResolution.Found).match.id
        )
        val blocked = ExtensionBridge.resolutionForBlockedSearch("Unknown Extension", "anti-bot")
        assertEquals(StoreResolution.Blocked("anti-bot"), blocked)
    }
}
