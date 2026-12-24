package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticSummaryTest {

    private fun info(
        version: String = "3.0.0",
        code: Long = 26,
        release: String = "16",
        sdk: Int = 36,
        mode: InstallMode = InstallMode.ROOT_SU,
        sourcePackage: String = "io.github.forkmaintainers.iceraven",
        source: String = "GECKO",
        targetPackage: String = "org.mozilla.firefox",
        target: String = "GECKO",
        status: String = "FAILED",
        route: String = "SAME_ENGINE",
        categories: List<String> = listOf(
            "HISTORY", "BOOKMARKS", "OPEN_TABS", "COOKIES",
            "PASSWORDS", "EXTENSIONS", "FIREFOX_ACCOUNT"
        )
    ) = DiagnosticInfo(
        appVersionName = version,
        appVersionCode = code,
        androidRelease = release,
        androidSdk = sdk,
        installMode = mode,
        sourcePackage = sourcePackage,
        sourceEngine = source,
        targetPackage = targetPackage,
        targetEngine = target,
        lastStatus = status,
        lastRoute = route,
        selectedCategories = categories
    )

    @Test
    fun rendersCatalogResolvedBrowserDetailsAndCategories() {
        val summary = DiagnosticSummary.render(info())
        assertEquals(
            "Geckorium diagnostics\n" +
                "App: 3.0.0 (26)\n" +
                "Android: 16 (API 36)\n" +
                "Access: Root (su)\n" +
                "Last transfer: FAILED · SAME_ENGINE\n" +
                "Source: Iceraven (io.github.forkmaintainers.iceraven) / GECKO\n" +
                "Target: Firefox (org.mozilla.firefox) / GECKO\n" +
                "Categories: History, Bookmarks, Open tabs, Cookies, Passwords, Extensions, Firefox Account",
            summary
        )
        val url = DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, info())
        assertTrue(url.startsWith("https://github.com/omersusin/Geckorium/issues/new?"))
        assertTrue(url.contains("template=bug_report.yml"))
        assertTrue(url.contains("app_version=3.0.0%20%2826%29"))
        assertTrue(url.contains("android_version=16%20%28API%2036%29"))
        assertTrue(url.contains("install_mode=Root%20%28su%29"))
        assertTrue(
            url.contains(
                "source_browser=Iceraven%20%28io.github.forkmaintainers.iceraven%29%20%2F%20GECKO"
            )
        )
        assertTrue(
            url.contains("target_browser=Firefox%20%28org.mozilla.firefox%29%20%2F%20GECKO")
        )
        assertTrue(url.contains("transfer_result=FAILED%20%2F%20SAME_ENGINE"))
        assertTrue(
            url.contains(
                "transfer_categories=History%2C%20Bookmarks%2C%20Open%20tabs%2C%20Cookies%2C%20" +
                    "Passwords%2C%20Extensions%2C%20Firefox%20Account"
            )
        )
    }

    @Test
    fun unknownPackagesAndNonCatalogLabelsAreDropped() {
        val custom = info(
            sourcePackage = "com.example.custombrowser",
            source = "GECKO",
            targetPackage = "com.example.unknownbrowser",
            target = "GECKO"
        )
        val summary = DiagnosticSummary.render(custom)
        assertTrue(summary.contains("Source: UNKNOWN / GECKO"))
        assertTrue(summary.contains("Target: UNKNOWN / GECKO"))
        assertFalse(summary.contains("custombrowser"))
        assertFalse(summary.contains("unknownbrowser"))
        val params = DiagnosticSummary.prefillParams(custom)
        assertEquals("UNKNOWN / GECKO", params["source_browser"])
        assertEquals("UNKNOWN / GECKO", params["target_browser"])
    }

    @Test
    fun catalogSuppliesAuthoritativeLabelAndEngineForKnownPackage() {
        val forged = info(
            sourcePackage = "org.mozilla.firefox",
            source = "CHROMIUM",
            targetPackage = "com.android.chrome",
            target = "CHROMIUM"
        )
        val summary = DiagnosticSummary.render(forged)
        assertTrue(summary.contains("Source: Firefox (org.mozilla.firefox) / GECKO"))
        assertTrue(summary.contains("Target: Chrome (com.android.chrome) / CHROMIUM"))
    }

    @Test
    fun sensitiveFixturesAreReplacedBeforeRenderingOrUrlEncoding() {
        val unsafe = info(
            version = "3.0.0?token=SECRET123",
            release = "16; /data/user/0/com.example path",
            sourcePackage = "Account Name a@b.example",
            source = "GECKO cookie=abc123",
            targetPackage = "com.evil?cookie=abc",
            target = "a@b.example",
            status = "COMPLETE email=user@example.com",
            route = "SAME_ENGINE https://example.com",
            categories = listOf(
                "HISTORY", "COOKIE=SECRET", "https://example.com",
                "EMAIL=user@example.com", "/data/user/0"
            )
        )
        val summary = DiagnosticSummary.render(unsafe)
        val url = DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, unsafe)
        val combined = summary + "\n" + url
        listOf(
            "SECRET123", "SECRET", "a@b.example", "cookie=abc", "user@example.com",
            "/data/user/0", "https://evil.example", "https://example.com",
            "token=", "email=", "Account Name", "com.evil"
        ).forEach { needle ->
            assertFalse("leaked $needle", combined.contains(needle))
        }
        assertTrue(summary.contains("App: unknown (26)"))
        assertTrue(summary.contains("Android: unknown (API 36)"))
        assertTrue(summary.contains("Last transfer: UNKNOWN · UNKNOWN"))
        assertTrue(summary.contains("Source: UNKNOWN / UNKNOWN"))
        assertTrue(summary.contains("Target: UNKNOWN / UNKNOWN"))
        assertTrue(summary.endsWith("Categories: History"))
        assertTrue(url.contains("app_version=unknown%20%2826%29"))
    }

    @Test
    fun prefillContainsOnlyShortNonSensitiveParams() {
        val params = DiagnosticSummary.prefillParams(info())
        assertEquals(
            setOf(
                "app_version", "android_version", "install_mode",
                "source_browser", "target_browser", "transfer_result",
                "transfer_categories"
            ),
            params.keys
        )
        assertTrue(params.getValue("app_version").length <= 48)
        assertTrue(params.getValue("android_version").length <= 48)
        assertTrue(params.getValue("install_mode").length <= 48)
        assertTrue(params.getValue("source_browser").length <= 96)
        assertTrue(params.getValue("target_browser").length <= 96)
        assertTrue(params.getValue("transfer_result").length <= 64)
        assertTrue(params.getValue("transfer_categories").length <= 128)
        params.values.forEach { value ->
            assertFalse(value.contains("body"))
            assertFalse(value.contains("log"))
        }
    }

    @Test
    fun noGeckoriumTransferShowsNoneInsteadOfLegacyUnknowns() {
        val none = DiagnosticSummary.prefillParams(
            info(status = "", categories = emptyList())
        )
        assertEquals("NONE", none["source_browser"])
        assertEquals("NONE", none["target_browser"])
        assertEquals("NONE", none["transfer_result"])
        assertEquals("NONE", none["transfer_categories"])
        val summary = DiagnosticSummary.render(info(status = "", categories = emptyList()))
        assertTrue(summary.endsWith("Last transfer: NONE"))
        assertFalse(summary.contains("Source:"))
        assertFalse(summary.contains("Target:"))
    }

    @Test
    fun installModeLabelsAreFixedAndSafe() {
        val labels = InstallMode.values().map { DiagnosticSummary.installModeLabel(it) }
        assertEquals(labels.size, labels.toSet().size)
        assertTrue(labels.all { it.length < 48 })
        assertTrue(labels.any { it.contains("blocked") })
    }
}
