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
        source: String = "GECKO",
        target: String = "CHROMIUM",
        status: String = "COMPLETE",
        route: String = "CROSS_ENGINE"
    ) = DiagnosticInfo(
        appVersionName = version,
        appVersionCode = code,
        androidRelease = release,
        androidSdk = sdk,
        installMode = mode,
        sourceEngine = source,
        targetEngine = target,
        lastStatus = status,
        lastRoute = route
    )

    @Test
    fun rendersOnlyAllowlistedTechnicalFields() {
        val summary = DiagnosticSummary.render(info())
        assertEquals(
            "Geckorium diagnostics\n" +
                "App: 3.0.0 (26)\n" +
                "Android: 16 (API 36)\n" +
                "Access: Root (su)\n" +
                "Last transfer: COMPLETE · CROSS_ENGINE · GECKO -> CHROMIUM",
            summary
        )
        val url = DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, info())
        assertTrue(url.startsWith("https://github.com/omersusin/Geckorium/issues/new?"))
        assertTrue(url.contains("template=bug_report.yml"))
        assertTrue(url.contains("app_version=3.0.0%20%2826%29"))
        assertTrue(url.contains("android_version=16%20%28API%2036%29"))
        assertTrue(url.contains("install_mode=Root%20%28su%29"))
        assertTrue(url.contains("source_engine=GECKO"))
        assertTrue(url.contains("target_engine=CHROMIUM"))
    }

    @Test
    fun sensitiveFixturesAreReplacedBeforeRenderingOrUrlEncoding() {
        val unsafe = info(
            version = "3.0.0?token=SECRET123",
            release = "16; /data/user/0/com.example path",
            source = "GECKO cookie=abc123",
            target = "a@b.example",
            status = "COMPLETE email=user@example.com",
            route = "SAME_ENGINE https://example.com"
        )
        val summary = DiagnosticSummary.render(unsafe)
        val url = DiagnosticSummary.bugReportUrl(SupportLinks.GITHUB_NEW_ISSUE, unsafe)
        val combined = summary + "\n" + url
        listOf(
            "SECRET123",
            "cookie=abc123",
            "a@b.example",
            "user@example.com",
            "/data/user/0",
            "https://example.com",
            "token=",
            "email="
        ).forEach { needle ->
            assertFalse("leaked $needle", combined.contains(needle))
        }
        assertTrue(summary.contains("App: unknown (26)"))
        assertTrue(summary.contains("Android: unknown (API 36)"))
        assertTrue(summary.contains("Last transfer: UNKNOWN · UNKNOWN · UNKNOWN -> UNKNOWN"))
        assertTrue(url.contains("app_version=unknown%20%2826%29"))
    }

    @Test
    fun prefillContainsOnlyShortNonSensitiveParams() {
        val params = DiagnosticSummary.prefillParams(info())
        assertEquals(
            setOf(
                "app_version", "android_version", "install_mode",
                "source_engine", "target_engine"
            ),
            params.keys
        )
        params.values.forEach { value ->
            assertTrue(value.length <= 48)
            assertFalse(value.contains("body"))
            assertFalse(value.contains("log"))
        }
        val none = DiagnosticSummary.prefillParams(
            info(status = "", source = "GECKO", target = "GECKO")
        )
        assertEquals("UNKNOWN", none["source_engine"])
        assertEquals("UNKNOWN", none["target_engine"])
        assertTrue(DiagnosticSummary.render(info(status = "")).endsWith("Last transfer: NONE"))
    }

    @Test
    fun installModeLabelsAreFixedAndSafe() {
        val labels = InstallMode.values().map { DiagnosticSummary.installModeLabel(it) }
        assertEquals(labels.size, labels.toSet().size)
        assertTrue(labels.all { it.length < 48 })
        assertTrue(labels.any { it.contains("blocked") })
    }
}
