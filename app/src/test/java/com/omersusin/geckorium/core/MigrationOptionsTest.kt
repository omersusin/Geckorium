package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.source.SourceAdapterId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationOptionsTest {

    @Test
    fun defaultsSelectEveryCategoryAndConservativeExecution() {
        val options = MigrationOptions()
        assertTrue(options.copyFirefoxAccount)
        assertTrue(options.includeHistory)
        assertTrue(options.includeBookmarks)
        assertTrue(options.includeCookies)
        assertTrue(options.includePasswords)
        assertTrue(options.includeExtensions)
        assertTrue(options.includeOpenTabs)
        assertFalse(options.failFast)
        assertFalse(options.fullBackupHash)
        assertFalse(options.enableGeckoSideloadedExtensions)
        assertTrue(options.selectedExtensionIds == null)
        assertTrue(options.excludedExtensionIds.isEmpty())
        assertTrue(options.isExtensionSelected("any-id"))
    }

    @Test
    fun extensionSelectionHonorsIncludeAndExcludeSets() {
        val includeOnly = MigrationOptions(selectedExtensionIds = setOf("a", "b"))
        assertTrue(includeOnly.isExtensionSelected("a"))
        assertFalse(includeOnly.isExtensionSelected("c"))

        val exclude = MigrationOptions(excludedExtensionIds = setOf("b"))
        assertTrue(exclude.isExtensionSelected("a"))
        assertFalse(exclude.isExtensionSelected("b"))

        val both = MigrationOptions(
            selectedExtensionIds = setOf("a", "b"),
            excludedExtensionIds = setOf("b")
        )
        assertTrue(both.isExtensionSelected("a"))
        assertFalse(both.isExtensionSelected("b"))
    }

    @Test
    fun scriptArgumentsCarryEveryCategoryFlagInOrder() {
        val options = MigrationOptions(
            copyFirefoxAccount = false,
            includeHistory = true,
            includeBookmarks = false,
            includeCookies = true,
            includePasswords = false,
            includeExtensions = false,
            includeOpenTabs = true,
            failFast = true,
            fullBackupHash = true,
            enableGeckoSideloadedExtensions = true,
            selectedExtensionIds = setOf("ext-a"),
            excludedExtensionIds = setOf("ext-b")
        )
        val args = DataMover.scriptArguments(
            sourcePkg = "org.example.source",
            targetPkg = "org.example.target",
            migratorPackage = "com.omersusin.geckorium",
            migratorApk = "/data/app/com.omersusin.geckorium/base.apk",
            options = options
        )
        assertEquals(
            listOf(
                "org.example.source",
                "org.example.target",
                "0", // account
                "0", // extensions
                "1", // tabs
                "com.omersusin.geckorium",
                "/data/app/com.omersusin.geckorium/base.apk",
                "1", // history
                "0", // bookmarks
                "1", // cookies
                "0", // passwords
                "1" // explicit Gecko sideload scopes
            ),
            args
        )
    }

    @Test
    fun geckoManifestAcceptsSelectivePlacesKinds() {
        val text = listOf(
            "places\t/data/a\t/data/b",
            "places_history\t/data/c\t/data/d",
            "places_bookmarks\t/data/e\t/data/f",
            "cookies\t/data/g\t/data/h"
        ).joinToString("\n")
        val pending = GeckoMerge.parseManifest(text)
        assertEquals(
            listOf("places", "places_history", "places_bookmarks", "cookies"),
            pending.map { it.kind }
        )
    }

    @Test
    fun webViewCapabilitiesMatchAdaptersForSelectiveOptions() {
        val maglev = TransferCapabilities.forPair(
            EngineKind.WEBVIEW,
            EngineKind.GECKO,
            targetPackage = "org.mozilla.firefox",
            sourceAdapterId = SourceAdapterId.MAGLEV.id
        ).associateBy { it.category }
        assertTrue(maglev.getValue(TransferCategory.HISTORY).copiesData)
        assertTrue(maglev.getValue(TransferCategory.BOOKMARKS).copiesData)
        assertTrue(maglev.getValue(TransferCategory.OPEN_TABS).copiesData)
        assertTrue(maglev.getValue(TransferCategory.COOKIES).copiesData)
        assertFalse(maglev.getValue(TransferCategory.PASSWORDS).copiesData)
        assertFalse(maglev.getValue(TransferCategory.EXTENSIONS).copiesData)

        val oneDm = TransferCapabilities.forPair(
            EngineKind.WEBVIEW,
            EngineKind.CHROMIUM,
            targetPackage = "org.barebrowser",
            sourceAdapterId = SourceAdapterId.ONE_DM_PLUS.id
        ).associateBy { it.category }
        assertTrue(oneDm.getValue(TransferCategory.HISTORY).copiesData)
        assertFalse(oneDm.getValue(TransferCategory.BOOKMARKS).copiesData)
        assertTrue(oneDm.getValue(TransferCategory.OPEN_TABS).copiesData)
        assertTrue(oneDm.getValue(TransferCategory.COOKIES).copiesData)

        val generic = TransferCapabilities.forPair(
            EngineKind.WEBVIEW,
            EngineKind.CHROMIUM,
            targetPackage = "org.barebrowser",
            sourceAdapterId = SourceAdapterId.GENERIC.id
        ).associateBy { it.category }
        assertTrue(generic.getValue(TransferCategory.COOKIES).copiesData)
        assertFalse(generic.getValue(TransferCategory.HISTORY).copiesData)
        assertFalse(generic.getValue(TransferCategory.OPEN_TABS).copiesData)
    }
}
