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
 * Only allowlisted technical fields may be passed here. Every string is
 * re-validated against a strict pattern or fixed enum before it is rendered or
 * put into a GitHub issue-form URL.
 */
data class DiagnosticInfo(
    val appVersionName: String,
    val appVersionCode: Long,
    val androidRelease: String,
    val androidSdk: Int,
    val installMode: InstallMode,
    val sourceEngine: String = "",
    val targetEngine: String = "",
    val lastStatus: String = "",
    val lastRoute: String = ""
)

/**
 * Builds a short, allowlist-only diagnostic summary and a prefilled GitHub
 * issue-form URL. It never accepts logs, history text, URLs, cookies, tokens,
 * emails or paths: unknown values are replaced with fixed safe fallbacks.
 */
object DiagnosticSummary {
    private val SAFE_VERSION = Regex("^[0-9A-Za-z._-]{1,24}$")
    private val SAFE_ANDROID = Regex("^[0-9A-Za-z ._-]{1,32}$")
    private val ENGINE_VALUES = setOf("GECKO", "CHROMIUM", "WEBVIEW", "UNKNOWN")
    private val STATUS_VALUES = setOf("COMPLETE", "PARTIAL", "FAILED", "CANCELLED", "UNKNOWN")
    private val ROUTE_VALUES = setOf(
        "SAME_ENGINE", "CROSS_ENGINE", "WEBVIEW_SOURCE", "UNSUPPORTED", "UNKNOWN"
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

    private fun safeSdk(raw: Int): Int = raw.takeIf { it in 1..999 } ?: 0

    private fun safeCode(raw: Long): String =
        raw.takeIf { it in 0..999_999_999L }?.toString() ?: "unknown"

    fun render(info: DiagnosticInfo): String {
        val transfer = if (info.lastStatus.isBlank()) {
            "NONE"
        } else {
            "${safeStatus(info.lastStatus)} · ${safeRoute(info.lastRoute)} · " +
                "${safeEngine(info.sourceEngine)} -> ${safeEngine(info.targetEngine)}"
        }
        return buildString {
            appendLine("Geckorium diagnostics")
            appendLine("App: ${safeVersion(info.appVersionName)} (${safeCode(info.appVersionCode)})")
            appendLine("Android: ${safeAndroidRelease(info.androidRelease)} (API ${safeSdk(info.androidSdk)})")
            appendLine("Access: ${installModeLabel(info.installMode)}")
            append("Last transfer: $transfer")
        }
    }

    fun prefillParams(info: DiagnosticInfo): Map<String, String> {
        val version = "${safeVersion(info.appVersionName)} (${safeCode(info.appVersionCode)})"
        val android = "${safeAndroidRelease(info.androidRelease)} (API ${safeSdk(info.androidSdk)})"
        val source = if (info.lastStatus.isBlank()) "UNKNOWN" else safeEngine(info.sourceEngine)
        val target = if (info.lastStatus.isBlank()) "UNKNOWN" else safeEngine(info.targetEngine)
        return linkedMapOf(
            "app_version" to version.take(48),
            "android_version" to android.take(48),
            "install_mode" to installModeLabel(info.installMode).take(48),
            "source_engine" to source,
            "target_engine" to target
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
