package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.model.BrowserType

/** Read-only preflight information shown before a migration starts. */
internal object BrowserInspector {

    data class ExtensionPreview(
        val report: ExtensionMigrator.Report?,
        val warning: String? = null
    )

    suspend fun extensions(
        sourcePkg: String,
        sourceEngine: EngineKind,
        targetPkg: String,
        targetEngine: EngineKind
    ): ExtensionPreview {
        if (sourceEngine == EngineKind.UNKNOWN || targetEngine == EngineKind.UNKNOWN) {
            return ExtensionPreview(null, "Unknown browser engine")
        }
        if (sourceEngine == EngineKind.WEBVIEW || targetEngine == EngineKind.WEBVIEW) {
            return ExtensionPreview(null, "WebView apps do not provide browser extensions")
        }
        val sourceType = TransferCapabilities.toBrowserType(sourceEngine)
            ?: return ExtensionPreview(null, "Unknown browser engine")
        val targetType = TransferCapabilities.toBrowserType(targetEngine)
            ?: return ExtensionPreview(null, "Unknown browser engine")
        return try {
            val source = when (sourceType) {
                BrowserType.GECKO -> BrowserPaths.geckoProfile(sourcePkg)
                    ?.let { ExtensionMigrator.collectGecko(it) }
                BrowserType.CHROMIUM -> BrowserPaths.chromiumProfile(sourcePkg)
                    ?.let { ExtensionMigrator.collectChromium(it) }
                else -> null
            } ?: return ExtensionPreview(null, "Source profile is not available")
            val target = when (targetType) {
                BrowserType.GECKO -> BrowserPaths.geckoProfile(targetPkg)
                    ?.let { ExtensionMigrator.collectGecko(it) }
                BrowserType.CHROMIUM -> BrowserPaths.chromiumProfile(targetPkg)
                    ?.let { ExtensionMigrator.collectChromium(it) }
                else -> emptyList()
            } ?: emptyList()
            ExtensionPreview(
                ExtensionMigrator.buildReport(
                    sourceType, targetType, source, target,
                    targetPackage = targetPkg
                )
            )
        } catch (e: Exception) {
            ExtensionPreview(null, e.message)
        }
    }
}
