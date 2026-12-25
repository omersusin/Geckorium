package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.CapabilityReason
import com.omersusin.geckorium.core.capability.CategorySupport
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.EngineKind.CHROMIUM
import com.omersusin.geckorium.core.capability.EngineKind.GECKO
import com.omersusin.geckorium.core.capability.EngineKind.UNKNOWN
import com.omersusin.geckorium.core.capability.EngineKind.WEBVIEW
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferCategory.ADDRESSES
import com.omersusin.geckorium.core.capability.TransferCategory.BOOKMARKS
import com.omersusin.geckorium.core.capability.TransferCategory.COOKIES
import com.omersusin.geckorium.core.capability.TransferCategory.EXTENSIONS
import com.omersusin.geckorium.core.capability.TransferCategory.FIREFOX_ACCOUNT
import com.omersusin.geckorium.core.capability.TransferCategory.HISTORY
import com.omersusin.geckorium.core.capability.TransferCategory.OPEN_TABS
import com.omersusin.geckorium.core.capability.TransferCategory.PASSWORDS
import com.omersusin.geckorium.core.capability.TransferCategory.SETTINGS
import com.omersusin.geckorium.core.capability.TransferRoute
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.source.SourceAdapterId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** What each pair of browsers can exchange. This is the promise that the screens make. */
class TransferCapabilitiesTest {

    private val everyBrowserHas = setOf(HISTORY, BOOKMARKS, OPEN_TABS, COOKIES, PASSWORDS, ADDRESSES)

    private fun moving(
        source: EngineKind, target: EngineKind, targetPackage: String = "some.browser", adapter: SourceAdapterId? = null
    ): Set<TransferCategory> = TransferCapabilities.forPair(source, target, targetPackage, adapter?.id)
        .also { assertEquals("each category has an answer", TransferCategory.entries.size, it.size) }
        .filter { it.copiesData }.map { it.category }.toSet()

    @Test
    fun onlyGeckoAndChromiumCanBeTargets() {
        assertEquals(setOf(GECKO, CHROMIUM), EngineKind.entries.filter(TransferCapabilities::canBeTarget).toSet())
        assertEquals(setOf(GECKO, CHROMIUM, WEBVIEW), EngineKind.entries.filter(TransferCapabilities::canBeSource).toSet())
    }

    @Test
    fun theSameEngineMovesEverythingItHas() {
        assertEquals(everyBrowserHas + EXTENSIONS + SETTINGS + FIREFOX_ACCOUNT, moving(GECKO, GECKO))
        assertEquals(everyBrowserHas + EXTENSIONS + SETTINGS, moving(CHROMIUM, CHROMIUM))
    }

    @Test
    fun anotherEngineGetsWhatBothKnow() {
        assertEquals(everyBrowserHas, moving(GECKO, CHROMIUM))
        assertEquals(everyBrowserHas, moving(CHROMIUM, GECKO))
        val extensions = TransferCapabilities.of(GECKO, CHROMIUM, EXTENSIONS, "some.browser")
        assertEquals(CategorySupport.CATALOG_ONLY, extensions.support)
        assertEquals(CapabilityReason.STORE_LINKS_ONLY, extensions.reason)
        assertEquals(CapabilityReason.SAME_ENGINE_ONLY, TransferCapabilities.of(GECKO, CHROMIUM, SETTINGS).reason)
        assertEquals(CapabilityReason.GECKO_ONLY, TransferCapabilities.of(CHROMIUM, CHROMIUM, FIREFOX_ACCOUNT).reason)
    }

    @Test
    fun chromeMayTakePasswordsOnlyFromAFile() {
        for (name in listOf("com.android.chrome", "com.chrome.beta", "com.chrome.canary")) {
            val passwords = TransferCapabilities.of(GECKO, CHROMIUM, PASSWORDS, name)
            assertEquals(name, CategorySupport.LIMITED, passwords.support)
            assertEquals(name, CapabilityReason.MAY_NEED_FILE, passwords.reason)
        }
        assertEquals(CategorySupport.SUPPORTED, TransferCapabilities.of(GECKO, CHROMIUM, PASSWORDS, "org.other").support)
    }

    @Test
    fun theProfileKnowsMoreAboutExtensionsThanTheName() {
        fun runs(kind: EngineKind, name: String?, seen: Boolean? = null) = TransferCapabilities.runsExtensions(kind, name, seen)
        assertFalse(runs(CHROMIUM, "com.android.chrome"))
        assertTrue(runs(CHROMIUM, "com.android.chrome", seen = true))
        assertTrue("an unknown browser gets the chance", runs(CHROMIUM, "a.new.browser"))
        assertFalse(runs(CHROMIUM, "a.new.browser", seen = false))
        assertFalse(runs(GECKO, "org.mozilla.focus"))
        assertFalse(runs(WEBVIEW, null, seen = true))
        val none = TransferCapabilities.of(GECKO, CHROMIUM, EXTENSIONS, "a.new.browser", targetRunsExtensions = false)
        assertEquals(CapabilityReason.TARGET_HAS_NO_EXTENSION_UI, none.reason)
    }

    @Test
    fun appsWithAWebViewGiveWhatTheirAdapterReads() {
        assertEquals(setOf(HISTORY, BOOKMARKS, OPEN_TABS, COOKIES), moving(WEBVIEW, GECKO, adapter = SourceAdapterId.MAGLEV))
        assertEquals(setOf(HISTORY, OPEN_TABS, COOKIES), moving(WEBVIEW, CHROMIUM, adapter = SourceAdapterId.ONE_DM_PLUS))
        assertEquals(setOf(COOKIES), moving(WEBVIEW, CHROMIUM, adapter = SourceAdapterId.GENERIC))
        assertEquals(emptySet<TransferCategory>(), moving(WEBVIEW, CHROMIUM))
        assertEquals(
            CapabilityReason.NOT_AVAILABLE_IN_SOURCE,
            TransferCapabilities.of(WEBVIEW, GECKO, BOOKMARKS, sourceAdapterId = SourceAdapterId.ONE_DM_PLUS.id).reason
        )
    }

    @Test
    fun aRouteSaysWhyItIsNotPossible() {
        fun reason(source: EngineKind, target: EngineKind, same: Boolean = false) =
            TransferRouter.route(source, target, same).also { assertFalse(it.canStart) }.reason
        assertEquals(CapabilityReason.UNKNOWN_ENGINE, reason(GECKO, UNKNOWN))
        assertEquals(CapabilityReason.UNKNOWN_ENGINE, reason(UNKNOWN, CHROMIUM))
        assertEquals(CapabilityReason.UNSUPPORTED_ROLE, reason(GECKO, WEBVIEW))
        assertEquals(CapabilityReason.WEBVIEW_SOURCE_LIMIT, reason(WEBVIEW, CHROMIUM))
        assertEquals(CapabilityReason.SAME_PACKAGE, reason(CHROMIUM, CHROMIUM, same = true))
    }

    @Test
    fun routesHaveTheNamesThatHistoryStores() {
        assertEquals(TransferRoute.SAME_ENGINE, TransferRouter.route(GECKO, GECKO).route)
        assertEquals(TransferRoute.CROSS_ENGINE, TransferRouter.route(CHROMIUM, GECKO).route)
        val app = TransferRouter.route(WEBVIEW, CHROMIUM, sourceAdapterId = SourceAdapterId.MAGLEV.id)
        assertEquals(TransferRoute.WEBVIEW_SOURCE, app.route)
        assertTrue(app.canStart)
    }
}
