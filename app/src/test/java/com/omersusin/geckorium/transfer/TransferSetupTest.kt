package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.FirefoxAccountState
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionAction
import com.omersusin.geckorium.core.extensions.ExtensionDecision
import com.omersusin.geckorium.core.extensions.ExtensionPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the Transfer screen: what can be switched on and when Start works. */
class TransferSetupTest {

    private val firefox = BrowserRef("org.mozilla.firefox", "Firefox", EngineKind.GECKO)
    private val beta = BrowserRef("org.mozilla.firefox_beta", "Firefox Beta", EngineKind.GECKO)
    private val chrome = BrowserRef("com.android.chrome", "Chrome", EngineKind.CHROMIUM)
    private val pair = TransferSetup.pairKey(firefox.packageName, beta.packageName)

    private val counts = mapOf(
        TransferCategory.HISTORY to 14L, TransferCategory.BOOKMARKS to 1L, TransferCategory.OPEN_TABS to 16L,
        TransferCategory.COOKIES to 13L, TransferCategory.PASSWORDS to 2L, TransferCategory.ADDRESSES to 0L
    )
    private val extensions = ExtensionPlan(
        listOf("u@x", "t@x").map { ExtensionDecision(BrowserExtension(it, "Name $it"), ExtensionAction.COPY) }
    )
    private val ready = Preflight(
        key = pair, counts = counts, account = FirefoxAccountState(), extensions = extensions, extensionsLoaded = true,
        sourceReady = true, targetReady = true, backupBytes = 1_000_000, freeBytes = 9_000_000_000
    )

    private fun setup(
        source: BrowserRef? = firefox, target: BrowserRef? = beta, selection: Selection = Selection(),
        preflight: Preflight = ready, access: Boolean = true, busy: Boolean = false
    ) = TransferSetup.of(source, target, selection, preflight, access, busy)

    private fun TransferSetup.item(category: TransferCategory) = items.first { it.category == category }

    @Test
    fun passwordsNeedAYesForThisPair() {
        assertFalse(setup().item(TransferCategory.PASSWORDS).moves)
        assertFalse(setup(selection = Selection(passwordsFor = "a>b")).item(TransferCategory.PASSWORDS).moves)
        assertTrue(setup(selection = Selection(passwordsFor = pair)).item(TransferCategory.PASSWORDS).moves)
    }

    @Test
    fun nothingToMoveMeansNoSwitch() {
        assertFalse(setup().item(TransferCategory.ADDRESSES).available)
        assertFalse(setup().item(TransferCategory.FIREFOX_ACCOUNT).available)
        val signedIn = ready.copy(account = FirefoxAccountState(found = true))
        assertTrue(setup(preflight = signedIn).item(TransferCategory.FIREFOX_ACCOUNT).moves)
    }

    @Test
    fun passwordsAtGoogleAreNotPromised() {
        val old = ready.copy(key = TransferSetup.pairKey(chrome.packageName, beta.packageName), passwordsAtGoogle = true)
        assertFalse(setup(source = chrome, preflight = old).item(TransferCategory.PASSWORDS).available)
    }

    @Test
    fun startSaysWhyItWaits() {
        assertNull(setup().block)
        assertEquals(StartBlock.PAIR, setup(target = null).block)
        assertEquals(StartBlock.PAIR, setup(target = firefox).block)
        assertEquals(StartBlock.ACCESS, setup(access = false).block)
        assertEquals(StartBlock.BUSY, setup(busy = true).block)
        assertEquals(StartBlock.CHECKING, setup(preflight = Preflight()).block)
        assertEquals("numbers of another pair do not count", StartBlock.CHECKING, setup(preflight = ready.copy(key = "a>b")).block)
        assertEquals(StartBlock.SOURCE_EMPTY, setup(preflight = ready.copy(sourceReady = false)).block)
        assertEquals(StartBlock.SPACE, setup(preflight = ready.copy(freeBytes = 1_000)).block)
        assertEquals(StartBlock.ITEMS, setup(selection = Selection(off = TransferCategory.entries.toSet())).block)
    }

    @Test
    fun aTargetWithoutExtensionsGetsNoSwitchForThem() {
        val toChrome = ready.copy(key = TransferSetup.pairKey(firefox.packageName, chrome.packageName))
        val setup = setup(target = chrome, preflight = toChrome)
        assertTrue(setup.items.none { it.category == TransferCategory.EXTENSIONS })
        assertTrue(setup.impossible.any { it.category == TransferCategory.EXTENSIONS })
        // The profile knows better than the name.
        val seen = setup(target = chrome, preflight = toChrome.copy(targetRunsExtensions = true))
        assertTrue(seen.items.any { it.category == TransferCategory.EXTENSIONS })
    }

    @Test
    fun theRequestHoldsWhatTheScreenShowed() {
        val selection = Selection(
            off = setOf(TransferCategory.COOKIES), passwordsFor = pair, extensionsFor = pair, leftOut = setOf("t@x")
        )
        val setup = setup(selection = selection)
        assertEquals(1, setup.item(TransferCategory.EXTENSIONS).selected)
        val request = TransferSetup.request(firefox, beta, setup, selection, ready, checkEveryFile = true)
        assertEquals(
            listOf(
                TransferCategory.HISTORY, TransferCategory.BOOKMARKS, TransferCategory.PASSWORDS,
                TransferCategory.EXTENSIONS, TransferCategory.SETTINGS, TransferCategory.OPEN_TABS
            ),
            request.categories
        )
        assertEquals(setOf("t@x"), request.options.excludedExtensionIds)
        assertTrue(request.options.fullBackupHash)
        assertEquals(listOf("COPY", TransferSetup.LEFT_OUT), request.extensionDecisions.map { it.decision })
        assertFalse(request.fromFile)
    }

    @Test
    fun switchesSurviveARestartButPasswordsDoNot() {
        val off = setOf(TransferCategory.COOKIES, TransferCategory.HISTORY)
        assertEquals(off, SelectionStore.decode(SelectionStore.encode(off)))
        assertEquals(emptySet<TransferCategory>(), SelectionStore.decode(""))
        assertEquals(setOf(TransferCategory.COOKIES), SelectionStore.decode("COOKIES,FROM_THE_FUTURE,PASSWORDS"))
    }
}
