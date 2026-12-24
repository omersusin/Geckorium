package com.omersusin.geckorium.core

import com.omersusin.geckorium.model.BrowserType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionMigratorTest {

    private fun extension(
        id: String,
        name: String,
        version: String = "1.0",
        engine: BrowserType = BrowserType.GECKO
    ) = ExtensionMigrator.Extension(
        id = id,
        name = name,
        version = version,
        engine = engine,
        packagePath = null,
        dataPaths = emptyList()
    )

    @Test
    fun matchesByExactIdEvenWhenNamesDiffer() {
        val source = listOf(extension("uBlock0@raymondhill.net", "uBlock Origin", "1.0"))
        val target = listOf(
            extension("uBlock0@raymondhill.net", "uBlock Origin (renamed)", "2.0", BrowserType.CHROMIUM)
        )

        val report = ExtensionMigrator.buildReport(
            BrowserType.GECKO, BrowserType.CHROMIUM, source, target
        )

        assertEquals(1, report.matched.size)
        val row = JSONObject(report.json).getJSONArray("source").getJSONObject(0)
        assertTrue(row.getBoolean("installedInTarget"))
        assertEquals("id", row.getString("matchedBy"))
        assertEquals("uBlock0@raymondhill.net", row.getString("targetId"))
    }

    @Test
    fun fallsBackToNameWhenIdsDiffer() {
        val source = listOf(extension("firefox-id", "Dark Reader", "4.9"))
        val target = listOf(extension("chromium-id", "dark  reader!", "4.8"))

        val report = ExtensionMigrator.buildReport(
            BrowserType.GECKO, BrowserType.CHROMIUM, source, target
        )

        assertEquals(1, report.matched.size)
        val row = JSONObject(report.json).getJSONArray("source").getJSONObject(0)
        assertTrue(row.getBoolean("installedInTarget"))
        assertEquals("name", row.getString("matchedBy"))
    }

    @Test
    fun installedExtensionDoesNotGetAStoreSearchLink() {
        val source = listOf(extension("id-1", "Already Here"))
        val target = listOf(extension("id-1", "Already Here", engine = BrowserType.CHROMIUM))

        val report = ExtensionMigrator.buildReport(
            BrowserType.GECKO, BrowserType.CHROMIUM, source, target
        )

        assertTrue(report.html.contains("installed — no store page"))
        assertFalse(report.html.contains("search target store</a>"))
    }

    @Test
    fun reportUsesDynamicTargetBrowserNameInStoreWarnings() {
        val source = listOf(extension("id-1", "Not Installed"))
        val report = ExtensionMigrator.buildReport(
            BrowserType.GECKO,
            BrowserType.CHROMIUM,
            source,
            emptyList(),
            targetPackage = "org.barebrowser"
        )

        assertTrue(report.warnings.any { it.contains("Bare Browser") })
        assertTrue(report.html.contains("Add to Bare Browser"))
        assertFalse(report.warnings.any { it.contains("Normal Chrome") })
        assertFalse(report.html.contains("Add to Chrome"))
    }

    @Test
    fun missingExtensionKeepsStoreSearchLink() {
        val source = listOf(extension("id-1", "Not Installed"))
        val target = listOf(extension("id-2", "Something Else", engine = BrowserType.CHROMIUM))

        val report = ExtensionMigrator.buildReport(
            BrowserType.GECKO, BrowserType.CHROMIUM, source, target
        )

        assertTrue(report.matched.isEmpty())
        val row = JSONObject(report.json).getJSONArray("source").getJSONObject(0)
        assertFalse(row.getBoolean("installedInTarget"))
        assertTrue(report.html.contains("search target store</a>"))
    }

    @Test
    fun plansExplicitEligibilityForSameEngineAndCrossEngine() {
        val gecko = listOf(
            extension("ext@gecko", "Firefox Ext").copy(packagePath = "/data/x/ext@gecko.xpi")
        )
        val geckoNoPath = listOf(extension("missing@gecko", "Missing"))
        val chromium = listOf(
            extension("abcdefghijklmnopabcdefghijklmnop", "Chrome Ext", engine = BrowserType.CHROMIUM)
                .copy(packagePath = "/data/x/Extensions/abc")
        )

        val geckoSame = ExtensionMigrator.planDecisions(
            BrowserType.GECKO, BrowserType.GECKO, gecko,
            targetPackage = "org.mozilla.firefox"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.COPY_LIMITED, geckoSame.action)
        assertTrue(geckoSame.eligible)
        assertTrue(geckoSame.copiesData)

        val geckoSameExplicit = ExtensionMigrator.planDecisions(
            BrowserType.GECKO, BrowserType.GECKO, gecko,
            targetPackage = "org.mozilla.firefox",
            options = MigrationOptions(enableGeckoSideloadedExtensions = true)
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.COPY, geckoSameExplicit.action)

        val geckoNoPathDecision = ExtensionMigrator.planDecisions(
            BrowserType.GECKO, BrowserType.GECKO, geckoNoPath,
            targetPackage = "org.mozilla.firefox"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.UNAVAILABLE, geckoNoPathDecision.action)
        assertFalse(geckoNoPathDecision.eligible)

        val chromiumSame = ExtensionMigrator.planDecisions(
            BrowserType.CHROMIUM, BrowserType.CHROMIUM, chromium,
            targetPackage = "org.barebrowser"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.COPY_LIMITED, chromiumSame.action)
        assertTrue(chromiumSame.reason.contains("HMAC"))

        val chromeTarget = ExtensionMigrator.planDecisions(
            BrowserType.CHROMIUM, BrowserType.CHROMIUM, chromium,
            targetPackage = "com.android.chrome"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.UNAVAILABLE, chromeTarget.action)

        val bridge = ExtensionMigrator.planDecisions(
            BrowserType.GECKO, BrowserType.CHROMIUM, gecko,
            targetPackage = "org.barebrowser"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.BRIDGE, bridge.action)
        assertTrue(bridge.usesStoreBridge)

        val bridgeBlocked = ExtensionMigrator.planDecisions(
            BrowserType.GECKO, BrowserType.CHROMIUM, gecko,
            targetPackage = "com.android.chrome"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.UNAVAILABLE, bridgeBlocked.action)

        val catalogOnly = ExtensionMigrator.planDecisions(
            BrowserType.CHROMIUM, BrowserType.GECKO, chromium,
            targetPackage = "org.mozilla.firefox"
        ).single()
        assertEquals(ExtensionMigrator.ExtensionAction.STORE_LINKS_ONLY, catalogOnly.action)
        assertFalse(catalogOnly.copiesData)
    }

    @Test
    fun sanitizesControlCharactersInExtensionNames() {
        val name = ExtensionMigrator.sanitizeExtensionName(
            "Safe\nCE_LOG\tExtension\u0007",
            "fallback"
        )
        assertEquals("Safe CE_LOG Extension", name)
        assertFalse(name.contains('\n'))
        assertFalse(name.contains('\u0007'))
        assertEquals("fallback", ExtensionMigrator.sanitizeExtensionName("\n\t", "fallback"))
        assertEquals("Extension", ExtensionMigrator.sanitizeExtensionName(null, "\u0000"))
    }

    @Test
    fun perExtensionSelectionFiltersDecisionsAndReport() {
        val source = listOf(
            extension("keep", "Keep Me"),
            extension("skip", "Skip Me")
        )
        val report = ExtensionMigrator.buildReport(
            BrowserType.GECKO,
            BrowserType.CHROMIUM,
            source,
            emptyList(),
            targetPackage = "org.barebrowser",
            options = MigrationOptions(excludedExtensionIds = setOf("skip"))
        )
        val decisionById = report.decisions.associateBy { it.extension.id }
        assertTrue(decisionById.getValue("keep").selected)
        assertFalse(decisionById.getValue("skip").selected)
        val json = JSONObject(report.json).getJSONArray("source")
        assertTrue(json.getJSONObject(0).getBoolean("selected"))
        assertFalse(json.getJSONObject(1).getBoolean("selected"))
        assertEquals("BRIDGE", json.getJSONObject(0).getString("action"))
        assertTrue(json.getJSONObject(0).getString("reason").isNotBlank())
    }
}
