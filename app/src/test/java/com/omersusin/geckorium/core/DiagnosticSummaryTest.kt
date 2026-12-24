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
        sourceLabel: String = "Iceraven",
        sourcePackage: String = "io.github.forkmaintainers.iceraven",
        source: String = "GECKO",
        targetLabel: String = "Sideraven",
        targetPackage: String = "app.sideraven.browser",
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
        sourceLabel = sourceLabel,
        sourcePackage = sourcePackage,
        sourceEngine = source,
        targetLabel = targetLabel,
        targetPackage = targetPackage,
        targetEngine = target,
        lastStatus = status,
        lastRoute = route,
        selectedCategories = categories
    )

    @Test
    fun rendersAllowlistedTransferDetailsAndBrowserPackages() {
        val summary = DiagnosticSummary.render(info())
        assertEquals(
            "Geckorium diagnostics\n" +
                "App: 3.0.0 (26)\n" +
                "Android: 16 (API 36)\n" +
                "Access: Root (su)\n" +
                "Last transfer: FAILED · SAME_ENGINE\n" +
                "Source: Iceraven (io.github.forkmaintainers.iceraven) / GECKO\n" +
                "Target: Sideraven (app.sideraven.browser) / GECKO\n" +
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
            url.contains("target_browser=Sideraven%20%28app.sideraven.browser%29%20%2F%20GECKO")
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
    fun sensitiveFixturesAreReplacedBeforeRenderingOrUrlEncoding() {
        val unsafe = info(
            version = "3.0.0?token=SECRET123",
            release = "16; /data/user/0/com.example path",
            sourceLabel = "Account Name a@b.example",
            sourcePackage = "com.evil?cookie=abc",
            source = "GECKO cookie=abc123",
            targetLabel = "https://evil.example",
            targetPackage = "user@example.com",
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
            "token=", "email=", "Account Name"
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
