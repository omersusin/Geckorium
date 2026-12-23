package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.CapabilityReason
import com.omersusin.geckorium.core.capability.CategorySupport
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferRoute
import com.omersusin.geckorium.core.capability.TransferRouter
import com.omersusin.geckorium.core.source.SourceAdapterId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferCapabilitiesTest {

    @Test
    fun onlyGeckoAndChromiumCanBeTargets() {
        assertTrue(TransferCapabilities.canBeSource(EngineKind.GECKO))
        assertTrue(TransferCapabilities.canBeTarget(EngineKind.GECKO))
        assertTrue(TransferCapabilities.canBeSource(EngineKind.CHROMIUM))
        assertTrue(TransferCapabilities.canBeTarget(EngineKind.CHROMIUM))

        assertTrue(TransferCapabilities.canBeSource(EngineKind.WEBVIEW))
        assertFalse(TransferCapabilities.canBeTarget(EngineKind.WEBVIEW))

        assertFalse(TransferCapabilities.canBeSource(EngineKind.UNKNOWN))
        assertFalse(TransferCapabilities.canBeTarget(EngineKind.UNKNOWN))
    }

    @Test
    fun routerSeparatesSameCrossWebViewAndInvalidPairs() {
        val same = TransferRouter.route(EngineKind.GECKO, EngineKind.GECKO)
        assertEquals(TransferRoute.SAME_ENGINE, same.route)
        assertTrue(same.canStart)

        val cross = TransferRouter.route(EngineKind.CHROMIUM, EngineKind.GECKO)
        assertEquals(TransferRoute.CROSS_ENGINE, cross.route)
        assertTrue(cross.canStart)

        val webView = TransferRouter.route(
            EngineKind.WEBVIEW,
            EngineKind.CHROMIUM,
            sourceAdapterId = SourceAdapterId.MAGLEV.id
        )
        assertEquals(TransferRoute.WEBVIEW_SOURCE, webView.route)
        assertTrue(webView.canStart)

        val noAdapter = TransferRouter.route(EngineKind.WEBVIEW, EngineKind.CHROMIUM)
        assertEquals(TransferRoute.UNSUPPORTED, noAdapter.route)
        assertFalse(noAdapter.canStart)
        assertEquals(CapabilityReason.WEBVIEW_SOURCE_LIMIT, noAdapter.reason)

        val webViewTarget = TransferRouter.route(EngineKind.GECKO, EngineKind.WEBVIEW)
        assertEquals(TransferRoute.UNSUPPORTED, webViewTarget.route)
        assertFalse(webViewTarget.canStart)
        assertEquals(CapabilityReason.UNSUPPORTED_ROLE, webViewTarget.reason)

        val unknown = TransferRouter.route(EngineKind.UNKNOWN, EngineKind.GECKO)
        assertFalse(unknown.canStart)
        assertEquals(CapabilityReason.UNKNOWN_ENGINE, unknown.reason)

        val self = TransferRouter.route(
            EngineKind.CHROMIUM, EngineKind.CHROMIUM, samePackage = true
        )
        assertFalse(self.canStart)
        assertEquals(CapabilityReason.SAME_PACKAGE, self.reason)
    }

    @Test
    fun crossEngineMatrixIsHonestAboutLimits() {
        fun capability(category: TransferCategory) =
            TransferCapabilities.of(EngineKind.GECKO, EngineKind.CHROMIUM, category)

        listOf(
            TransferCategory.HISTORY,
            TransferCategory.BOOKMARKS,
            TransferCategory.OPEN_TABS
        ).forEach { category ->
            val value = capability(category)
            assertEquals(CategorySupport.SUPPORTED, value.support)
            assertEquals(CapabilityReason.CROSS_ENGINE_CONVERSION, value.reason)
            assertTrue(value.copiesData)
        }

        val cookies = capability(TransferCategory.COOKIES)
        assertEquals(CategorySupport.LIMITED, cookies.support)
        assertEquals(CapabilityReason.PLAINTEXT_ONLY, cookies.reason)

        val passwords = capability(TransferCategory.PASSWORDS)
        assertEquals(CategorySupport.UNAVAILABLE, passwords.support)
        assertEquals(CapabilityReason.SAME_ENGINE_ONLY, passwords.reason)
        assertFalse(passwords.isSelectable)

        val extensions = capability(TransferCategory.EXTENSIONS)
        assertEquals(CategorySupport.CATALOG_ONLY, extensions.support)
        assertEquals(CapabilityReason.STORE_LINKS_ONLY, extensions.reason)
        assertFalse(extensions.copiesData)
        assertTrue(extensions.isCatalogOnly)

        val account = capability(TransferCategory.FIREFOX_ACCOUNT)
        assertEquals(CategorySupport.UNAVAILABLE, account.support)
        assertEquals(CapabilityReason.GECKO_ONLY, account.reason)
    }

    @Test
    fun sameEngineGeckoSupportsFullProfileExceptExtensionlessTargets() {
        assertEquals(
            CategorySupport.SUPPORTED,
            TransferCapabilities.of(
                EngineKind.GECKO, EngineKind.GECKO, TransferCategory.EXTENSIONS,
                targetPackage = "org.mozilla.firefox"
            ).support
        )
        val focus = TransferCapabilities.of(
            EngineKind.GECKO, EngineKind.GECKO, TransferCategory.EXTENSIONS,
            targetPackage = "org.mozilla.focus"
        )
        assertEquals(CategorySupport.LIMITED, focus.support)
        assertEquals(CapabilityReason.TARGET_HAS_NO_EXTENSION_UI, focus.reason)

        listOf(
            TransferCategory.HISTORY,
            TransferCategory.BOOKMARKS,
            TransferCategory.OPEN_TABS,
            TransferCategory.COOKIES,
            TransferCategory.PASSWORDS,
            TransferCategory.FIREFOX_ACCOUNT
        ).forEach { category ->
            val value = TransferCapabilities.of(
                EngineKind.GECKO, EngineKind.GECKO, category
            )
            assertEquals(CategorySupport.SUPPORTED, value.support)
            assertEquals(CapabilityReason.SAME_ENGINE_COPY, value.reason)
        }
    }

    @Test
    fun sameEngineChromiumNeverClaimsPasswordsOrExtensionRegistration() {
        val passwords = TransferCapabilities.of(
            EngineKind.CHROMIUM, EngineKind.CHROMIUM, TransferCategory.PASSWORDS
        )
        assertEquals(CategorySupport.UNAVAILABLE, passwords.support)
        assertEquals(CapabilityReason.ENCRYPTED_IN_SOURCE, passwords.reason)

        val chrome = TransferCapabilities.of(
            EngineKind.CHROMIUM, EngineKind.CHROMIUM, TransferCategory.EXTENSIONS,
            targetPackage = "com.android.chrome"
        )
        assertEquals(CategorySupport.LIMITED, chrome.support)
        assertEquals(CapabilityReason.TARGET_HAS_NO_EXTENSION_UI, chrome.reason)

        val extensionFork = TransferCapabilities.of(
            EngineKind.CHROMIUM, EngineKind.CHROMIUM, TransferCategory.EXTENSIONS,
            targetPackage = "org.barebrowser"
        )
        assertEquals(CategorySupport.LIMITED, extensionFork.support)
        assertEquals(CapabilityReason.HMAC_PROTECTED_PREFERENCES, extensionFork.reason)

        val account = TransferCapabilities.of(
            EngineKind.CHROMIUM, EngineKind.CHROMIUM, TransferCategory.FIREFOX_ACCOUNT
        )
        assertEquals(CategorySupport.UNAVAILABLE, account.support)
        assertEquals(CapabilityReason.GECKO_ONLY, account.reason)
    }

    @Test
    fun maglevSourceExposesVerifiedCategoriesOnly() {
        val maglev = SourceAdapterId.MAGLEV.id
        listOf(
            TransferCategory.HISTORY,
            TransferCategory.BOOKMARKS,
            TransferCategory.OPEN_TABS
        ).forEach { category ->
            val value = TransferCapabilities.of(
                EngineKind.WEBVIEW, EngineKind.GECKO, category, sourceAdapterId = maglev
            )
            assertEquals(CategorySupport.SUPPORTED, value.support)
            assertEquals(CapabilityReason.CROSS_ENGINE_CONVERSION, value.reason)
        }
        val cookies = TransferCapabilities.of(
            EngineKind.WEBVIEW, EngineKind.GECKO, TransferCategory.COOKIES, sourceAdapterId = maglev
        )
        assertEquals(CategorySupport.LIMITED, cookies.support)
        assertEquals(CapabilityReason.PLAINTEXT_ONLY, cookies.reason)

        listOf(
            TransferCategory.PASSWORDS,
            TransferCategory.EXTENSIONS,
            TransferCategory.FIREFOX_ACCOUNT
        ).forEach { category ->
            val value = TransferCapabilities.of(
                EngineKind.WEBVIEW, EngineKind.GECKO, category, sourceAdapterId = maglev
            )
            assertEquals(CategorySupport.UNAVAILABLE, value.support)
            assertEquals(CapabilityReason.WEBVIEW_SOURCE_LIMIT, value.reason)
        }
    }

    @Test
    fun oneDmPlusHasNoBookmarksWhileGenericOnlyReadsCookies() {
        val oneDm = SourceAdapterId.ONE_DM_PLUS.id
        val bookmarks = TransferCapabilities.of(
            EngineKind.WEBVIEW, EngineKind.CHROMIUM,
            TransferCategory.BOOKMARKS, sourceAdapterId = oneDm
        )
        assertEquals(CategorySupport.UNAVAILABLE, bookmarks.support)
        assertEquals(CapabilityReason.NOT_AVAILABLE_IN_SOURCE, bookmarks.reason)
        assertEquals(
            CategorySupport.SUPPORTED,
            TransferCapabilities.of(
                EngineKind.WEBVIEW, EngineKind.CHROMIUM,
                TransferCategory.HISTORY, sourceAdapterId = oneDm
            ).support
        )

        val generic = SourceAdapterId.GENERIC.id
        val genericCookies = TransferCapabilities.of(
            EngineKind.WEBVIEW, EngineKind.GECKO,
            TransferCategory.COOKIES, sourceAdapterId = generic
        )
        assertEquals(CategorySupport.LIMITED, genericCookies.support)
        assertEquals(CapabilityReason.PLAINTEXT_ONLY, genericCookies.reason)
        val genericHistory = TransferCapabilities.of(
            EngineKind.WEBVIEW, EngineKind.GECKO,
            TransferCategory.HISTORY, sourceAdapterId = generic
        )
        assertEquals(CategorySupport.UNAVAILABLE, genericHistory.support)
        assertEquals(CapabilityReason.WEBVIEW_SOURCE_LIMIT, genericHistory.reason)

        val noAdapter = TransferCapabilities.of(
            EngineKind.WEBVIEW, EngineKind.GECKO, TransferCategory.COOKIES
        )
        assertEquals(CategorySupport.UNAVAILABLE, noAdapter.support)
        assertEquals(CapabilityReason.WEBVIEW_SOURCE_LIMIT, noAdapter.reason)

        val pair = TransferCapabilities.forPair(
            EngineKind.WEBVIEW, EngineKind.GECKO, sourceAdapterId = SourceAdapterId.MAGLEV.id
        )
        assertEquals(TransferCategory.entries.size, pair.size)
    }

    @Test
    fun extensionUiRulesMatchKnownBrowserPackages() {
        assertFalse(TransferCapabilities.chromiumExtensionUiAvailable("com.android.chrome"))
        assertTrue(TransferCapabilities.chromiumExtensionUiAvailable("org.barebrowser"))
        assertFalse(TransferCapabilities.geckoExtensionUiAvailable("org.mozilla.focus"))
        assertTrue(TransferCapabilities.geckoExtensionUiAvailable("org.mozilla.firefox"))
        assertFalse(TransferCapabilities.targetSupportsExtensions(EngineKind.WEBVIEW, null))
        assertFalse(TransferCapabilities.targetSupportsExtensions(EngineKind.UNKNOWN, null))
    }

    @Test
    fun browserTypeBridgeOnlyCoversBinaryEngines() {
        assertEquals(com.omersusin.geckorium.model.BrowserType.GECKO,
            TransferCapabilities.toBrowserType(EngineKind.GECKO))
        assertEquals(com.omersusin.geckorium.model.BrowserType.CHROMIUM,
            TransferCapabilities.toBrowserType(EngineKind.CHROMIUM))
        assertEquals(null, TransferCapabilities.toBrowserType(EngineKind.WEBVIEW))
        assertEquals(null, TransferCapabilities.toBrowserType(EngineKind.UNKNOWN))
        assertEquals(EngineKind.GECKO,
            TransferCapabilities.fromBrowserType(com.omersusin.geckorium.model.BrowserType.GECKO))
        assertEquals(EngineKind.UNKNOWN,
            TransferCapabilities.fromBrowserType(com.omersusin.geckorium.model.BrowserType.UNKNOWN))
    }
}
