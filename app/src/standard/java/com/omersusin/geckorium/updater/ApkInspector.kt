package com.omersusin.geckorium.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File

internal object ApkInspector {
    data class InstalledApp(
        val packageName: String,
        val versionName: String,
        val versionCode: Int,
        val signerDigests: Set<String>,
        val signerHistory: Set<String>
    )

    fun installed(context: Context): InstalledApp {
        val pm = context.packageManager
        val flags = signerFlags()
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, flags)
        }
        val signing = extractSigning(info)
        return InstalledApp(
            packageName = context.packageName,
            versionName = info.versionName ?: "unknown",
            versionCode = versionCodeOf(info),
            signerDigests = signing.first,
            signerHistory = signing.second
        )
    }

    fun archive(context: Context, apk: File): ApkInfoData? {
        val pm = context.packageManager
        val flags = signerFlags()
        val info: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(flags.toLong())
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, flags)
        } ?: return null
        val signing = extractSigning(info)
        val packageName = info.packageName
        if (packageName.isBlank()) return null
        return ApkInfoData(
            packageName = packageName,
            versionCode = versionCodeOf(info),
            signerDigests = signing.first,
            signerHistoryDigests = signing.second
        )
    }

    private fun signerFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun versionCodeOf(info: PackageInfo): Int {
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return code.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    private fun extractSigning(info: PackageInfo): Pair<Set<String>, Set<String>> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            if (signingInfo != null) {
                val currentSigs = runCatching { signingInfo.apkContentsSigners }
                    .getOrNull()
                    ?.toList()
                    .orEmpty()
                val historySigs = runCatching { signingInfo.signingCertificateHistory }
                    .getOrNull()
                    ?.toList()
                    .orEmpty()
                val current = currentSigs.map { digest(it) }.toSet()
                    .ifEmpty { historySigs.map { digest(it) }.toSet() }
                val history = historySigs.map { digest(it) }.toSet()
                    .ifEmpty { current }
                if (current.isNotEmpty()) return current to history
            }
        }
        @Suppress("DEPRECATION")
        val legacy = info.signatures
            ?.map { digest(it) }
            ?.toSet()
            .orEmpty()
        return legacy to legacy
    }

    private fun digest(signature: Signature): String =
        Sha256Utils.digestHex(signature.toByteArray())
}
