package com.omersusin.geckorium.core

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

enum class InstallMode {
    ROOT_SU,
    SHIZUKU_ROOT,
    SHIZUKU_ADB,
    SHIZUKU_NO_PERMISSION,
    NONE
}

/**
 * Only allowlisted technical fields may be passed here. Browser identity is
 * resolved exclusively through BrowserCatalog, never from free-text labels or
 * arbitrary package strings. Every other value is re-validated against a
 * strict pattern or fixed enum before rendering or URL prefill.
 */
data class DiagnosticInfo(
    val appVersionName: String,
    val appVersionCode: Long,
    val androidRelease: String,
    val androidSdk: Int,
    val installMode: InstallMode,
    val sourcePackage: String = "",
    val sourceEngine: String = "",
    val targetPackage: String = "",
    val targetEngine: String = "",
    val lastStatus: String = "",
    val lastRoute: String = "",
    val selectedCategories: List<String> = emptyList()
)

/**
 * Builds a short, allowlist-only diagnostic summary and a prefilled GitHub
 * issue-form URL. It never accepts logs, history text, URLs, cookies, tokens,
 * emails, free-text browser labels or paths: unknown values are replaced with
 * fixed safe fallbacks.
 */
object DiagnosticSummary {
    private val SAFE_VERSION = Regex("^[0-9A-Za-z._-]{1,24}$")
    private val SAFE_ANDROID = Regex("^[0-9A-Za-z ._-]{1,32}$")
    private val ENGINE_VALUES = setOf("GECKO", "CHROMIUM", "WEBVIEW", "UNKNOWN")
    private val STATUS_VALUES = setOf("COMPLETE", "PARTIAL", "FAILED", "CANCELLED", "UNKNOWN")
    private val ROUTE_VALUES = setOf(
        "SAME_ENGINE", "CROSS_ENGINE", "WEBVIEW_SOURCE", "UNSUPPORTED", "UNKNOWN"
    )
    private val CATEGORY_VALUES = linkedMapOf(
        "HISTORY" to "History",
        "BOOKMARKS" to "Bookmarks",
        "OPEN_TABS" to "Open tabs",
        "COOKIES" to "Cookies",
        "PASSWORDS" to "Passwords",
        "EXTENSIONS" to "Extensions",
        "FIREFOX_ACCOUNT" to "Firefox Account"
    )

    fun installModeLabel(mode: InstallMode): String = when (mode) {
        InstallMode.ROOT_SU -> "Root (su)"
        InstallMode.SHIZUKU_ROOT -> "Shizuku root (UID 0)"
        InstallMode.SHIZUKU_ADB -> "Shizuku ADB (UID 2000, blocked)"
        InstallMode.SHIZUKU_NO_PERMISSION -> "Shizuku (permission not granted)"
        InstallMode.NONE -> "No privileged access"
    }

    fun safeVersion(raw: String): String =
        raw.trim().takeIf { SAFE_VERSION.matches(it) } ?: "unknown"

    fun safeAndroidRelease(raw: String): String =
        raw.trim().takeIf { SAFE_ANDROID.matches(it) } ?: "unknown"

    fun safeEngine(raw: String): String =
        raw.trim().uppercase().takeIf { it in ENGINE_VALUES } ?: "UNKNOWN"

    fun safeStatus(raw: String): String =
        raw.trim().uppercase().takeIf { it in STATUS_VALUES } ?: "UNKNOWN"

    fun safeRoute(raw: String): String =
        raw.trim().uppercase().takeIf { it in ROUTE_VALUES } ?: "UNKNOWN"

    fun safeCategories(raw: List<String>): List<String> {
        val selected = raw.map { it.trim().uppercase() }.toSet()
        return CATEGORY_VALUES.filterKeys { it in selected }.values.toList()
    }

    private fun safeSdk(raw: Int): Int = raw.takeIf { it in 1..999 } ?: 0

    private fun safeCode(raw: Long): String =
        raw.takeIf { it in 0..999_999_999L }?.toString() ?: "unknown"

    private fun hasTransfer(info: DiagnosticInfo): Boolean = info.lastStatus.isNotBlank()

    /**
     * Only a BrowserCatalog entry can supply a browser name, package and engine.
     * Unknown/custom packages keep just a validated engine enum, or UNKNOWN.
     */
    private fun browserDisplay(packageName: String, recordedEngine: String): String {
        val entry = BrowserCatalog.catalogEntry(packageName)
        if (entry != null) {
            return "${entry.label} (${entry.packageName}) / ${entry.engine.name}".take(96)
        }
        return "UNKNOWN / ${safeEngine(recordedEngine)}".take(96)
    }

    private fun categoriesDisplay(raw: List<String>): String =
        safeCategories(raw).joinToString(", ").ifBlank { "NONE" }.take(128)

    fun render(info: DiagnosticInfo): String {
        val hasTransfer = hasTransfer(info)
        return buildString {
            appendLine("Geckorium diagnostics")
            appendLine("App: ${safeVersion(info.appVersionName)} (${safeCode(info.appVersionCode)})")
            appendLine("Android: ${safeAndroidRelease(info.androidRelease)} (API ${safeSdk(info.androidSdk)})")
            appendLine("Access: ${installModeLabel(info.installMode)}")
            if (!hasTransfer) {
                append("Last transfer: NONE")
            } else {
                appendLine("Last transfer: ${safeStatus(info.lastStatus)} · ${safeRoute(info.lastRoute)}")
                appendLine("Source: " + browserDisplay(info.sourcePackage, info.sourceEngine))
                appendLine("Target: " + browserDisplay(info.targetPackage, info.targetEngine))
                append("Categories: " + categoriesDisplay(info.selectedCategories))
            }
        }
    }

    fun prefillParams(info: DiagnosticInfo): Map<String, String> {
        val version = "${safeVersion(info.appVersionName)} (${safeCode(info.appVersionCode)})"
        val android = "${safeAndroidRelease(info.androidRelease)} (API ${safeSdk(info.androidSdk)})"
        val hasTransfer = hasTransfer(info)
        val source = if (!hasTransfer) {
            "NONE"
        } else {
            browserDisplay(info.sourcePackage, info.sourceEngine)
        }
        val target = if (!hasTransfer) {
            "NONE"
        } else {
            browserDisplay(info.targetPackage, info.targetEngine)
        }
        val result = if (!hasTransfer) {
            "NONE"
        } else {
            "${safeStatus(info.lastStatus)} / ${safeRoute(info.lastRoute)}"
        }
        val categories = if (!hasTransfer) "NONE" else categoriesDisplay(info.selectedCategories)
        return linkedMapOf(
            "app_version" to version.take(48),
            "android_version" to android.take(48),
            "install_mode" to installModeLabel(info.installMode).take(48),
            "source_browser" to source.take(96),
            "target_browser" to target.take(96),
            "transfer_result" to result.take(64),
            "transfer_categories" to categories.take(128)
        )
    }

    fun bugReportUrl(baseIssueUrl: String, info: DiagnosticInfo): String {
        val params = buildString {
            append("template=bug_report.yml")
            prefillParams(info).forEach { (key, value) ->
                append('&')
                append(encode(key))
                append('=')
                append(encode(value))
            }
        }
        return baseIssueUrl.trimEnd('?') + "?" + params
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
}
