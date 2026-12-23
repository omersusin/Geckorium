package com.browserrelay.app.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import com.browserrelay.app.model.BrowserType
import java.util.Locale

/** A browser that is actually installed on the device. */
data class InstalledBrowser(
    val packageName: String,
    val label: String,
    val type: BrowserType,
    val icon: Drawable?,
    val isKnown: Boolean = true
)

/**
 * Known browser packages plus a package-manager lookup. The manifest declares
 * these packages in <queries>, so no QUERY_ALL_PACKAGES permission is needed.
 */
object BrowserCatalog {

    private data class Known(val pkg: String, val label: String, val type: BrowserType)

    private val KNOWN = listOf(
        Known("org.mozilla.firefox", "Firefox", BrowserType.GECKO),
        Known("org.mozilla.firefox_beta", "Firefox Beta", BrowserType.GECKO),
        Known("org.mozilla.fenix.nightly", "Firefox Nightly", BrowserType.GECKO),
        Known("org.mozilla.fenix", "Firefox Preview", BrowserType.GECKO),
        Known("org.mozilla.focus", "Firefox Focus", BrowserType.GECKO),
        Known("org.mozilla.klar", "Klar", BrowserType.GECKO),
        Known("org.mozilla.fennec_fdroid", "Fennec F-Droid", BrowserType.GECKO),
        Known("eu.weblibre.gecko", "WebLibre", BrowserType.GECKO),
        Known("org.torproject.torbrowser", "Tor Browser", BrowserType.GECKO),
        Known("org.torproject.torbrowser_alpha", "Tor Browser Alpha", BrowserType.GECKO),
        Known("us.spotco.fennec_dos", "Mull", BrowserType.GECKO),
        Known("io.github.forkmaintainers.iceraven", "Iceraven", BrowserType.GECKO),
        Known("net.waterfox.android.release", "Waterfox", BrowserType.GECKO),
        Known("org.gnu.icecat", "IceCat", BrowserType.GECKO),
        Known("com.jhaiian.clint.gecko", "Clint Gecko", BrowserType.GECKO),
        Known("io.github.nicothin.nicofox", "NicoFox", BrowserType.GECKO),
        Known("io.github.nicothin.nicofox.debug", "NicoFox Debug", BrowserType.GECKO),
        Known("com.android.chrome", "Chrome", BrowserType.CHROMIUM),
        Known("com.chrome.beta", "Chrome Beta", BrowserType.CHROMIUM),
        Known("com.chrome.dev", "Chrome Dev", BrowserType.CHROMIUM),
        Known("com.chrome.canary", "Chrome Canary", BrowserType.CHROMIUM),
        Known("org.barebrowser", "Bare Browser", BrowserType.CHROMIUM),
        Known("com.brave.browser", "Brave", BrowserType.CHROMIUM),
        Known("com.brave.browser_beta", "Brave Beta", BrowserType.CHROMIUM),
        Known("com.brave.browser_nightly", "Brave Nightly", BrowserType.CHROMIUM),
        Known("com.kiwibrowser.browser", "Kiwi Browser", BrowserType.CHROMIUM),
        Known("com.vivaldi.browser", "Vivaldi", BrowserType.CHROMIUM),
        Known("com.vivaldi.browser.snapshot", "Vivaldi Snapshot", BrowserType.CHROMIUM),
        Known("com.microsoft.emmx", "Microsoft Edge", BrowserType.CHROMIUM),
        Known("com.opera.browser", "Opera", BrowserType.CHROMIUM),
        Known("com.sec.android.app.sbrowser", "Samsung Internet", BrowserType.CHROMIUM),
        Known("com.duckduckgo.mobile.android", "DuckDuckGo", BrowserType.CHROMIUM),
        Known("com.yandex.browser", "Yandex Browser", BrowserType.CHROMIUM),
        Known("com.mi.globalbrowser", "Mi Browser", BrowserType.CHROMIUM),
        Known("com.uc.browser.en", "UC Browser", BrowserType.CHROMIUM),
        Known("com.quark.browser", "Quark", BrowserType.CHROMIUM),
        Known("io.github.jqssun.helium", "Helium", BrowserType.CHROMIUM),
        Known("org.cromite.cromite", "Cromite", BrowserType.CHROMIUM),
        Known("org.bromite.bromite", "Bromite", BrowserType.CHROMIUM)
    )

    private val knownByPackage = KNOWN.associateBy { it.pkg }

    fun installed(context: Context): List<InstalledBrowser> {
        val pm = context.packageManager
        val result = LinkedHashMap<String, InstalledBrowser>()

        KNOWN.forEach { known ->
            val info = applicationInfo(pm, known.pkg) ?: return@forEach
            result[known.pkg] = InstalledBrowser(
                packageName = known.pkg,
                label = runCatching { pm.getApplicationLabel(info).toString() }
                    .getOrDefault(known.label),
                type = known.type,
                icon = runCatching { pm.getApplicationIcon(info) }.getOrNull()
            )
        }

        // Android 11+ hides undeclared packages from the package manager.
        // The manifest asks for web-link handlers, so browser forks that are
        // not hard-coded in the catalog still show up here.
        queryWebBrowsers(pm).forEach { pkg ->
            if (pkg == context.packageName || result.containsKey(pkg)) return@forEach
            val info = applicationInfo(pm, pkg) ?: return@forEach
            val label = runCatching { pm.getApplicationLabel(info).toString() }
                .getOrDefault(pkg)
            val type = EngineDetector.detect(context, pkg, label)
            // http/https link handlers also include download managers and media
            // apps (1DM+, Maglev, ...). Only keep packages where a real browser
            // engine was detected; otherwise the picker offers non-browsers as
            // targets and migration fails inside the wrong app's data dir.
            if (!isSupportedBrowser(type)) return@forEach
            result[pkg] = InstalledBrowser(
                packageName = pkg,
                label = label,
                type = type,
                icon = runCatching { pm.getApplicationIcon(info) }.getOrNull(),
                isKnown = false
            )
        }

        return result.values.sortedWith(
            compareBy({ it.type.ordinal }, { it.label.lowercase(Locale.ROOT) })
        )
    }

    fun findByPackage(context: Context, pkg: String): InstalledBrowser? {
        val pm = context.packageManager
        val info = applicationInfo(pm, pkg) ?: return null
        val known = knownByPackage[pkg]
        val label = runCatching { pm.getApplicationLabel(info).toString() }
            .getOrDefault(known?.label ?: pkg)
        return InstalledBrowser(
            packageName = pkg,
            label = label,
            type = known?.type ?: EngineDetector.detect(context, pkg, label),
            icon = runCatching { pm.getApplicationIcon(info) }.getOrNull(),
            isKnown = known != null
        )
    }

    fun labelFor(pkg: String): String = knownByPackage[pkg]?.label ?: pkg

    /** Read-only catalog snapshot for consistency tests. */
    internal fun knownTypes(): Map<String, BrowserType> =
        knownByPackage.mapValues { it.value.type }

    /** Discovered link handlers are listed only when an engine was detected. */
    internal fun isSupportedBrowser(type: BrowserType): Boolean =
        type != BrowserType.UNKNOWN

    /**
     * Resolve an engine from the catalog first, then from the package name and
     * (when available) the app's own display label. Passing the real label is
     * important for forks such as Waterfox whose package name is not always
     * enough on its own.
     */
    fun typeFor(pkg: String, label: String? = null): BrowserType =
        knownByPackage[pkg]?.type ?: detectType(pkg, label ?: labelFor(pkg))

    fun isInstalled(context: Context, pkg: String): Boolean =
        applicationInfo(context.packageManager, pkg) != null

    /**
     * Chrome for Android deliberately does not load desktop extension
     * packages. Copying Extensions/ into its profile is harmless, but the
     * user will never see them in the UI. Say so instead of reporting a
     * successful extension migration.
     */
    private val CHROMIUM_WITHOUT_EXTENSION_UI = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary"
    )

    fun chromiumExtensionUiAvailable(pkg: String): Boolean =
        pkg !in CHROMIUM_WITHOUT_EXTENSION_UI

    private fun queryWebBrowsers(pm: PackageManager): Set<String> {
        val packages = LinkedHashSet<String>()
        listOf("https", "http").forEach { scheme ->
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("$scheme://example.com"))
                .addCategory(Intent.CATEGORY_BROWSABLE)
            val resolved = runCatching {
                // Plain web-link queries are filtered by the platform down to
                // the current default browser. MATCH_ALL prevents that filter
                // so the picker also surfaces newly installed browser forks
                // that are already visible through the <queries> declaration.
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(
                        intent,
                        PackageManager.ResolveInfoFlags.of(
                            PackageManager.MATCH_ALL.toLong()
                        )
                    )
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(intent, PackageManager.MATCH_ALL)
                }
            }.getOrDefault(emptyList())
            resolved.forEach { info ->
                info.activityInfo?.packageName?.let(packages::add)
            }
        }
        return packages
    }

    // Gecko/Fenix forks use many package prefixes and display names. Match
    // whole words when a token is short so a label such as "Knowledge" is
    // never mistaken for Edge or Mull.
    private val GECKO_TOKENS = listOf(
        "mozilla", "firefox", "fenix", "fennec", "gecko", "waterfox",
        "iceraven", "icecat", "torbrowser", "tor browser", "torproject",
        "nicofox", "mull", "klar", "iceweasel", "librewolf"
    )

    private val CHROMIUM_TOKENS = listOf(
        "chrome", "chromium", "cromite", "bromite", "brave", "vivaldi",
        "edge", "emmx", "opera", "samsung", "sbrowser", "duckduckgo",
        "yandex", "quark", "uc browser", "uc.browser", "helium",
        "barebrowser", "kiwi", "ecosia", "ghostery", "aloha", "mises",
        "startpage"
    )

    internal fun detectType(pkg: String, label: String): BrowserType {
        val value = "$pkg $label".lowercase(Locale.ROOT)
        return when {
            GECKO_TOKENS.any { containsToken(value, it) } -> BrowserType.GECKO
            CHROMIUM_TOKENS.any { containsToken(value, it) } -> BrowserType.CHROMIUM
            else -> BrowserType.UNKNOWN
        }
    }

    private fun containsToken(value: String, token: String): Boolean {
        var index = value.indexOf(token)
        while (index >= 0) {
            val end = index + token.length
            val beforeOk = index == 0 || !value[index - 1].isLetterOrDigit()
            val afterOk = end == value.length || !value[end].isLetterOrDigit()
            if (beforeOk && afterOk) return true
            index = value.indexOf(token, index + 1)
        }
        return false
    }

    private fun applicationInfo(pm: PackageManager, pkg: String): android.content.pm.ApplicationInfo? =
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
        }.getOrNull()
}
