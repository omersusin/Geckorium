package com.omersusin.geckorium.core

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import com.omersusin.geckorium.core.capability.EngineKind
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipFile

/**
 * Evidence-based engine detection for browser forks that are missing from the
 * curated catalog or have an opaque package/label.
 *
 * Strong native libraries inside the installed base + split APKs are read with
 * [ZipFile] (installed APKs are world-readable, so this works without root).
 * Signals are weighted so one strong engine library wins over weaker label or
 * profile hints, and weak-only evidence stays [EngineKind.UNKNOWN] instead of
 * misclassifying an unrelated app. Marker scans are cached per package
 * version; catalog/manual overrides always win at the call site.
 */
object EngineDetector {

    internal enum class ApkMarker {
        XUL,
        MOZGLUE,
        CHROME,
        MONOCHROME,
        CHROMIUM_LINKER,
        WEBVIEW_CHROMIUM
    }

    data class ProfileSignals(
        val gecko: Boolean = false,
        val chromium: Boolean = false
    )

    private data class CachedMarkers(
        val versionCode: Long,
        val lastUpdateTime: Long,
        val sourceDir: String,
        val markers: Set<ApkMarker>
    )

    private const val WEIGHT_STRONG_LIB = 6
    private const val WEIGHT_SECONDARY_LIB = 2
    private const val WEIGHT_PROFILE = 2
    private const val WEIGHT_HINT = 2
    private const val MIN_DECISIVE_SCORE = 4

    private val cache = ConcurrentHashMap<String, CachedMarkers>()

    fun detect(
        context: Context,
        pkg: String,
        label: String? = null,
        profile: ProfileSignals = ProfileSignals()
    ): EngineKind {
        val packageInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    pkg, PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(pkg, 0)
            }
        } catch (_: Exception) {
            null
        }
        val markers = packageInfo?.applicationInfo?.let { info ->
            val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                packageInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                packageInfo.versionCode.toLong()
            }
            markersFor(pkg, info, versionCode, packageInfo.lastUpdateTime)
        }.orEmpty()
        return score(pkg, label, markers, profile)
    }

    /** Pure scoring function, kept internal for unit tests. */
    internal fun score(
        pkg: String,
        label: String?,
        markers: Set<ApkMarker>,
        profile: ProfileSignals = ProfileSignals()
    ): EngineKind {
        var gecko = 0
        var chromium = 0
        if (ApkMarker.XUL in markers) gecko += WEIGHT_STRONG_LIB
        if (ApkMarker.MOZGLUE in markers) gecko += WEIGHT_SECONDARY_LIB
        val chromiumLibrary = ApkMarker.CHROME in markers || ApkMarker.MONOCHROME in markers
        if (ApkMarker.CHROME in markers) chromium += WEIGHT_STRONG_LIB
        if (ApkMarker.MONOCHROME in markers) chromium += WEIGHT_STRONG_LIB
        val webViewOnly = ApkMarker.WEBVIEW_CHROMIUM in markers && !chromiumLibrary
        // Chrome/Chromium browsers using Trichrome or a shared Monochrome
        // library can keep the engine in a shared APK. Their own APK still
        // ships Chromium's linker (and a browser web-link intent filter).
        if (ApkMarker.CHROMIUM_LINKER in markers && !webViewOnly) {
            chromium += WEIGHT_STRONG_LIB
        }
        if (profile.gecko) gecko += WEIGHT_PROFILE
        if (profile.chromium) chromium += WEIGHT_PROFILE

        when (BrowserCatalog.detectType(pkg, label.orEmpty())) {
            EngineKind.GECKO -> gecko += WEIGHT_HINT
            EngineKind.CHROMIUM -> chromium += WEIGHT_HINT
            EngineKind.WEBVIEW, EngineKind.UNKNOWN -> Unit
        }

        // A WebView provider ships libwebviewchromium.so without the browser
        // profile markers. It is not a browser engine we can migrate, so the
        // marker is deliberately not converted into a Chromium verdict.
        if (webViewOnly && gecko == 0 && chromium == 0) {
            return EngineKind.UNKNOWN
        }

        return when {
            gecko >= MIN_DECISIVE_SCORE && gecko > chromium -> EngineKind.GECKO
            chromium >= MIN_DECISIVE_SCORE && chromium > gecko -> EngineKind.CHROMIUM
            else -> EngineKind.UNKNOWN
        }
    }

    private fun markersFor(
        pkg: String,
        info: ApplicationInfo,
        versionCode: Long,
        lastUpdateTime: Long
    ): Set<ApkMarker> {
        val sourceDir = info.sourceDir.orEmpty()
        val cached = cache[pkg]
        if (cached != null &&
            cached.versionCode == versionCode &&
            cached.lastUpdateTime == lastUpdateTime &&
            cached.sourceDir == sourceDir
        ) {
            return cached.markers
        }
        val apks = buildList {
            if (sourceDir.isNotBlank()) add(sourceDir)
            info.splitSourceDirs?.filter { it.isNotBlank() }?.let(::addAll)
            info.sharedLibraryFiles?.filter { it.isNotBlank() }?.let(::addAll)
        }.distinct()
        val markers = LinkedHashSet<ApkMarker>()
        val nativeDir = info.nativeLibraryDir?.takeIf { it.isNotBlank() }?.let(::File)
        nativeDir?.listFiles()?.forEach { file ->
            if (file.isFile) markerForLibraryName(file.name)?.let(markers::add)
        }
        for (apk in apks) {
            scanApk(File(apk), markers)
            if (markers.size == ApkMarker.values().size) break
        }
        cache[pkg] = CachedMarkers(
            versionCode = versionCode,
            lastUpdateTime = lastUpdateTime,
            sourceDir = sourceDir,
            markers = markers.toSet()
        )
        return cache[pkg]?.markers.orEmpty()
    }

    private fun scanApk(file: File, out: MutableSet<ApkMarker>) {
        if (!file.isFile || !file.canRead()) return
        try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val name = entries.nextElement().name
                    if (!name.startsWith("lib/") || !name.endsWith(".so")) continue
                    markerForLibraryName(name.substringAfterLast('/'))?.let(out::add)
                    if (out.size == ApkMarker.values().size) return
                }
            }
        } catch (_: Exception) {
            // A corrupt or unreadable split just contributes no markers.
        }
    }

    /** Maps a native library file name to its engine evidence, or null. */
    internal fun markerForLibraryName(name: String): ApkMarker? = when {
        name == "libxul.so" -> ApkMarker.XUL
        name == "libmozglue.so" -> ApkMarker.MOZGLUE
        name == "libchrome.so" -> ApkMarker.CHROME
        name == "libwebviewchromium.so" -> ApkMarker.WEBVIEW_CHROMIUM
        name.startsWith("libmonochrome") && name.endsWith(".so") -> ApkMarker.MONOCHROME
        name == "libchromium_android_linker.so" -> ApkMarker.CHROMIUM_LINKER
        else -> null
    }
}
