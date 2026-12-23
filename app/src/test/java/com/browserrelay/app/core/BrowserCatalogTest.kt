package com.browserrelay.app.core

import com.browserrelay.app.model.BrowserType
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserCatalogTest {

    @Test
    fun classifiesKnownGeckoForksIncludingWaterfox() {
        assertEquals(BrowserType.GECKO, BrowserCatalog.typeFor("net.waterfox.android.release", "Waterfox"))
        assertEquals(BrowserType.GECKO, BrowserCatalog.typeFor("io.github.forkmaintainers.iceraven", "Iceraven"))
        assertEquals(BrowserType.GECKO, BrowserCatalog.typeFor("us.spotco.fennec_dos", "Mull"))
        assertEquals(BrowserType.GECKO, BrowserCatalog.typeFor("org.torproject.torbrowser", "Tor Browser"))
        assertEquals(BrowserType.GECKO, BrowserCatalog.typeFor("com.jhaiian.clint.gecko", "Clint Gecko"))
    }

    @Test
    fun classifiesChromiumForksByNameAndPackage() {
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.typeFor("com.brave.browser_nightly", "Brave Nightly"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.typeFor("org.cromite.cromite", "Cromite"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.typeFor("io.github.jqssun.helium", "Helium"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.typeFor("io.github.jqssun.helium", "Unknown label"))
    }

    @Test
    fun detectsUnlistedForksFromTheirDisplayLabel() {
        assertEquals(BrowserType.GECKO, BrowserCatalog.detectType("com.example.browser", "Waterfox Classic"))
        assertEquals(BrowserType.GECKO, BrowserCatalog.detectType("app.unknown", "Tor Browser"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.detectType("com.example.web", "Chromium"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.detectType("com.example.web", "Microsoft Edge"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.detectType("com.ecosia.android", "Ecosia"))
        assertEquals(BrowserType.CHROMIUM, BrowserCatalog.detectType("com.example.uc", "UC Browser"))
    }

    @Test
    fun shortTokensDoNotMatchInsideUnrelatedWords() {
        assertEquals(BrowserType.UNKNOWN, BrowserCatalog.detectType("com.example.app", "Knowledge Base"))
        assertEquals(BrowserType.UNKNOWN, BrowserCatalog.detectType("com.example.tool", "Mulligan Tool"))
        assertEquals(BrowserType.UNKNOWN, BrowserCatalog.detectType("com.example.notes", "Plain Notes"))
    }

    @Test
    fun linkHandlersWithoutABrowserEngineAreNotSupported() {
        assertEquals(
            false,
            BrowserCatalog.isSupportedBrowser(
                BrowserCatalog.detectType("com.maglev", "Maglev")
            )
        )
        assertEquals(
            false,
            BrowserCatalog.isSupportedBrowser(
                BrowserCatalog.detectType("idm.internet.download.manager.plus", "1DM+")
            )
        )
        assertEquals(
            true,
            BrowserCatalog.isSupportedBrowser(
                EngineDetector.score(
                    "app.sideraven.browser", "Sideraven",
                    setOf(EngineDetector.ApkMarker.XUL)
                )
            )
        )
    }

    @Test
    fun geckoWinsWhenLabelMentionsBothFamilies() {
        // A Gecko fork might describe itself as a Firefox-based browser.
        assertEquals(BrowserType.GECKO, BrowserCatalog.detectType("com.example.fork", "Firefox Chromium Fork"))
    }
}
