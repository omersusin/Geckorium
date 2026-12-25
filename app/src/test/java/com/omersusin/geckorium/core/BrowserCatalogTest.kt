package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.source.SourceAdapterId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCatalogTest {

    @Test
    fun classifiesKnownGeckoForksIncludingWaterfox() {
        assertEquals(EngineKind.GECKO, BrowserCatalog.typeFor("net.waterfox.android.release", "Waterfox"))
        assertEquals(EngineKind.GECKO, BrowserCatalog.typeFor("io.github.forkmaintainers.iceraven", "Iceraven"))
        assertEquals(EngineKind.GECKO, BrowserCatalog.typeFor("app.sideraven.browser", "Sideraven"))
        assertEquals("Sideraven", BrowserCatalog.catalogEntry("app.sideraven.browser")?.label)
        assertEquals(EngineKind.GECKO, BrowserCatalog.catalogEntry("app.sideraven.browser")?.engine)
        assertEquals(EngineKind.GECKO, BrowserCatalog.typeFor("us.spotco.fennec_dos", "Mull"))
        assertEquals(EngineKind.GECKO, BrowserCatalog.typeFor("org.torproject.torbrowser", "Tor Browser"))
        assertEquals(EngineKind.GECKO, BrowserCatalog.typeFor("com.jhaiian.clint.gecko", "Clint Gecko"))
    }

    @Test
    fun classifiesChromiumForksByNameAndPackage() {
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.typeFor("com.brave.browser_nightly", "Brave Nightly"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.typeFor("org.cromite.cromite", "Cromite"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.typeFor("io.github.jqssun.helium", "Helium"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.typeFor("io.github.jqssun.helium", "Unknown label"))
    }

    @Test
    fun detectsUnlistedForksFromTheirDisplayLabel() {
        assertEquals(EngineKind.GECKO, BrowserCatalog.detectType("com.example.browser", "Waterfox Classic"))
        assertEquals(EngineKind.GECKO, BrowserCatalog.detectType("app.unknown", "Tor Browser"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.detectType("com.example.web", "Chromium"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.detectType("com.example.web", "Microsoft Edge"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.detectType("com.ecosia.android", "Ecosia"))
        assertEquals(EngineKind.CHROMIUM, BrowserCatalog.detectType("com.example.uc", "UC Browser"))
    }

    @Test
    fun shortTokensDoNotMatchInsideUnrelatedWords() {
        assertEquals(EngineKind.UNKNOWN, BrowserCatalog.detectType("com.example.app", "Knowledge Base"))
        assertEquals(EngineKind.UNKNOWN, BrowserCatalog.detectType("com.example.tool", "Mulligan Tool"))
        assertEquals(EngineKind.UNKNOWN, BrowserCatalog.detectType("com.example.notes", "Plain Notes"))
    }

    @Test
    fun webViewAppsAreSourcesOnlyThroughExplicitAdapters() {
        assertEquals(
            EngineKind.WEBVIEW,
            BrowserCatalog.typeFor("com.maglev", "Maglev")
        )
        assertEquals(
            EngineKind.WEBVIEW,
            BrowserCatalog.typeFor("idm.internet.download.manager.plus", "1DM+")
        )
        assertEquals(
            SourceAdapterId.MAGLEV.id,
            BrowserCatalog.adapterIdFor("com.maglev")
        )
        assertEquals(
            SourceAdapterId.ONE_DM_PLUS.id,
            BrowserCatalog.adapterIdFor("idm.internet.download.manager.plus")
        )
        assertTrue(BrowserCatalog.canSelectBrowser(EngineKind.WEBVIEW, asSource = true))
        assertFalse(BrowserCatalog.canSelectBrowser(EngineKind.WEBVIEW, asSource = false))
        assertTrue(BrowserCatalog.isSupportedBrowser(EngineKind.WEBVIEW))
        assertFalse(BrowserCatalog.isSupportedBrowser(EngineKind.UNKNOWN))
        assertFalse(BrowserCatalog.canSelectBrowser(EngineKind.UNKNOWN, asSource = true))
        assertFalse(BrowserCatalog.canSelectBrowser(EngineKind.UNKNOWN, asSource = false))
        assertFalse(
            BrowserCatalog.detectType("idm.internet.download.manager.plus", "1DM+") ==
                EngineKind.CHROMIUM
        )
    }

    @Test
    fun duckDuckGoIsAWebViewSourceNotChromium() {
        assertEquals(
            EngineKind.WEBVIEW,
            BrowserCatalog.typeFor("com.duckduckgo.mobile.android", "DuckDuckGo")
        )
        assertEquals(
            EngineKind.UNKNOWN,
            BrowserCatalog.detectType("com.example.other", "DuckDuckGo")
        )
    }

    @Test
    fun nativeEngineDetectionStillAcceptsGeckoAndChromium() {
        assertTrue(
            BrowserCatalog.isSupportedBrowser(
                EngineDetector.score(
                    "app.sideraven.browser", "Sideraven",
                    setOf(EngineDetector.ApkMarker.XUL)
                )
            )
        )
        assertTrue(BrowserCatalog.canSelectBrowser(EngineKind.CHROMIUM, asSource = false))
        assertTrue(BrowserCatalog.canSelectBrowser(EngineKind.GECKO, asSource = false))
    }

    @Test
    fun geckoWinsWhenLabelMentionsBothFamilies() {
        // A Gecko fork might describe itself as a Firefox-based browser.
        assertEquals(EngineKind.GECKO, BrowserCatalog.detectType("com.example.fork", "Firefox Chromium Fork"))
    }
}
