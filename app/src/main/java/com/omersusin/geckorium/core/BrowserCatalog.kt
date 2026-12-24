package com.omersusin.geckorium.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.core.source.WebViewSourceAdapters
import java.util.Locale

/** Trusted, catalog-defined browser identity used by diagnostics allowlists. */
data class BrowserCatalogEntry(
    val packageName: String,
    val label: String,
    val engine: EngineKind
)

/** An engine app that is actually installed on the device. */
data class InstalledBrowser(
    val packageName: String,
    val label: String,
    val engine: EngineKind,
    val icon: Drawable?,
    val isKnown: Boolean = true,
    /** Present for WebView source apps: maglev, 1dm_plus or generic_webview. */
    val sourceAdapterId: String? = null
) {
    val canBeSource: Boolean
        get() = TransferCapabilities.canBeSource(engine)

    val canBeTarget: Boolean
        get() = TransferCapabilities.canBeTarget(engine)

    val isWebViewSource: Boolean
        get() = engine == EngineKind.WEBVIEW
}

/**
 * Known engine packages plus a package-manager lookup. The manifest declares
 * these packages in <queries>, so no QUERY_ALL_PACKAGES permission is needed.
 *
 * GECKO and CHROMIUM browsers are migration sources and targets. Explicit
 * WebView adapters (Maglev, 1DM+) are read-only sources and cannot be targets.
 */
object BrowserCatalog {

    private data class Known(
        val pkg: String,
        val label: String,
        val engine: EngineKind,
        val sourceAdapterId: String? = null
    )

    private val KNOWN = listOf(
        Known("org.mozilla.firefox", "Firefox", EngineKind.GECKO),
        Known("org.mozilla.firefox_beta", "Firefox Beta", EngineKind.GECKO),
        Known("org.mozilla.fenix.nightly", "Firefox Nightly", EngineKind.GECKO),
        Known("org.mozilla.fenix", "Firefox Preview", EngineKind.GECKO),
        Known("org.mozilla.focus", "Firefox Focus", EngineKind.GECKO),
        Known("org.mozilla.klar", "Klar", EngineKind.GECKO),
        Known("org.mozilla.fennec_fdroid", "Fennec F-Droid", EngineKind.GECKO),
        Known("eu.weblibre.gecko", "WebLibre", EngineKind.GECKO),
        Known("org.torproject.torbrowser", "Tor Browser", EngineKind.GECKO),
        Known("org.torproject.torbrowser_alpha", "Tor Browser Alpha", EngineKind.GECKO),
        Known("us.spotco.fennec_dos", "Mull", EngineKind.GECKO),
        Known("io.github.forkmaintainers.iceraven", "Iceraven", EngineKind.GECKO),
        Known("app.sideraven.browser", "Sideraven", EngineKind.GECKO),
        Known("net.waterfox.android.release", "Waterfox", EngineKind.GECKO),
        Known("org.gnu.icecat", "IceCat", EngineKind.GECKO),
        Known("com.jhaiian.clint.gecko", "Clint Gecko", EngineKind.GECKO),
        Known("io.github.nicothin.nicofox", "NicoFox", EngineKind.GECKO),
        Known("io.github.nicothin.nicofox.debug", "NicoFox Debug", EngineKind.GECKO),
        Known("com.android.chrome", "Chrome", EngineKind.CHROMIUM),
        Known("com.chrome.beta", "Chrome Beta", EngineKind.CHROMIUM),
        Known("com.chrome.dev", "Chrome Dev", EngineKind.CHROMIUM),
        Known("com.chrome.canary", "Chrome Canary", EngineKind.CHROMIUM),
        Known("org.barebrowser", "Bare Browser", EngineKind.CHROMIUM),
        Known("com.brave.browser", "Brave", EngineKind.CHROMIUM),
        Known("com.brave.browser_beta", "Brave Beta", EngineKind.CHROMIUM),
        Known("com.brave.browser_nightly", "Brave Nightly", EngineKind.CHROMIUM),
        Known("com.kiwibrowser.browser", "Kiwi Browser", EngineKind.CHROMIUM),
        Known("com.vivaldi.browser", "Vivaldi", EngineKind.CHROMIUM),
        Known("com.vivaldi.browser.snapshot", "Vivaldi Snapshot", EngineKind.CHROMIUM),
        Known("com.microsoft.emmx", "Microsoft Edge", EngineKind.CHROMIUM),
        Known("com.opera.browser", "Opera", EngineKind.CHROMIUM),
        Known("com.sec.android.app.sbrowser", "Samsung Internet", EngineKind.CHROMIUM),
        Known("com.duckduckgo.mobile.android", "DuckDuckGo", EngineKind.CHROMIUM),
        Known("com.yandex.browser", "Yandex Browser", EngineKind.CHROMIUM),
        Known("com.mi.globalbrowser", "Mi Browser", EngineKind.CHROMIUM),
        Known("com.uc.browser.en", "UC Browser", EngineKind.CHROMIUM),
        Known("com.quark.browser", "Quark", EngineKind.CHROMIUM),
        Known("io.github.jqssun.helium", "Helium", EngineKind.CHROMIUM),
        Known("org.cromite.cromite", "Cromite", EngineKind.CHROMIUM),
        Known("org.bromite.bromite", "Bromite", EngineKind.CHROMIUM),
        // Read-only WebView sources with verified adapters.
        Known(
            "com.maglev", "Maglev", EngineKind.WEBVIEW,
            SourceAdapterId.MAGLEV.id
        ),
        Known(
            "idm.internet.download.manager.plus", "1DM+", EngineKind.WEBVIEW,
            SourceAdapterId.ONE_DM_PLUS.id
        )
    )

    private val knownByPackage = KNOWN.associateBy { it.pkg }

    /**
     * Lists installed engines. Explicit WebView sources are included as
     * read-only sources when [includeWebViewSources] is true. Ordinary WebView
     * apps are only offered as generic sources when the user opts in through
     * [includeManualWebViewSources].
     */
    fun installed(
        context: Context,
        includeWebViewSources: Boolean = true
    ): List<InstalledBrowser> {
        val pm = context.packageManager
        val result = LinkedHashMap<String, InstalledBrowser>()

        KNOWN.forEach { known ->
            if (known.engine == EngineKind.WEBVIEW && !includeWebViewSources) return@forEach
            val info = applicationInfo(pm, known.pkg) ?: return@forEach
            result[known.pkg] = InstalledBrowser(
                packageName = known.pkg,
                label = runCatching { pm.getApplicationLabel(info).toString() }
                    .getOrDefault(known.label),
                engine = known.engine,
                icon = runCatching { pm.getApplicationIcon(info) }.getOrNull(),
                sourceAdapterId = known.sourceAdapterId
            )
        }

        // Android 11+ hides undeclared packages from the package manager.
        // The manifest asks for web-link handlers, so browser forks and
        // WebView apps that are not hard-coded in the catalog still show up.
        queryWebBrowsers(pm).forEach { pkg ->
            if (pkg == context.packageName || result.containsKey(pkg)) return@forEach
            if (knownByPackage.containsKey(pkg)) return@forEach
            val info = applicationInfo(pm, pkg) ?: return@forEach
            val label = runCatching { pm.getApplicationLabel(info).toString() }
                .getOrDefault(pkg)
            val adapter = WebViewSourceAdapters.forPackage(pkg)
            if (adapter != null) {
                if (includeWebViewSources) {
                    result[pkg] = InstalledBrowser(
                        packageName = pkg,
                        label = label,
                        engine = EngineKind.WEBVIEW,
                        icon = runCatching { pm.getApplicationIcon(info) }.getOrNull(),
                        isKnown = false,
                        sourceAdapterId = adapter.id.id
                    )
                }
                return@forEach
            }
            val engine = EngineDetector.detect(context, pkg, label)
            if (engine == EngineKind.GECKO || engine == EngineKind.CHROMIUM) {
                result[pkg] = InstalledBrowser(
                    packageName = pkg,
                    label = label,
                    engine = engine,
                    icon = runCatching { pm.getApplicationIcon(info) }.getOrNull(),
                    isKnown = false
                )
            }
        }

        return result.values.sortedWith(
            compareBy({ it.engine.ordinal }, { it.label.lowercase(Locale.ROOT) })
        )
    }

    fun findByPackage(
        context: Context,
        pkg: String,
        includeGenericWebView: Boolean = false
    ): InstalledBrowser? {
        val pm = context.packageManager
        val info = applicationInfo(pm, pkg) ?: return null
        val known = knownByPackage[pkg]
        val adapter = WebViewSourceAdapters.forPackage(pkg)
        val label = runCatching { pm.getApplicationLabel(info).toString() }
            .getOrDefault(known?.label ?: pkg)
        val detected = when {
            known != null -> known.engine
            adapter != null -> EngineKind.WEBVIEW
            else -> EngineDetector.detect(context, pkg, label)
        }
        val isGeneric = detected == EngineKind.UNKNOWN && includeGenericWebView
        val engine = if (isGeneric) EngineKind.WEBVIEW else detected
        return InstalledBrowser(
            packageName = pkg,
            label = label,
            engine = engine,
            icon = runCatching { pm.getApplicationIcon(info) }.getOrNull(),
            isKnown = known != null,
            sourceAdapterId = known?.sourceAdapterId
                ?: adapter?.id?.id
                ?: if (isGeneric) SourceAdapterId.GENERIC.id else null
        )
    }

    fun labelFor(pkg: String): String = knownByPackage[pkg]?.label ?: pkg

    /** Catalog-only lookup for trust boundaries such as diagnostics. */
    fun catalogEntry(pkg: String): BrowserCatalogEntry? =
        knownByPackage[pkg.trim()]?.let {
            BrowserCatalogEntry(it.pkg, it.label, it.engine)
        }

    /** Explicit source adapter registered for [pkg], if any. */
    fun adapterIdFor(pkg: String): String? =
        knownByPackage[pkg]?.sourceAdapterId
            ?: WebViewSourceAdapters.forPackage(pkg)?.id?.id

    /** Read-only catalog snapshot for consistency tests. */
    internal fun knownTypes(): Map<String, EngineKind> =
        knownByPackage.mapValues { it.value.engine }

    /**
     * Resolve an engine from the catalog first, then from the package name
     * and (when available) the app's own display label. Passing the real
     * label is important for forks such as Waterfox whose package name is not
     * always enough on its own.
     */
    fun typeFor(pkg: String, label: String? = null): EngineKind =
        knownByPackage[pkg]?.engine
            ?: WebViewSourceAdapters.forPackage(pkg)?.let { EngineKind.WEBVIEW }
            ?: detectType(pkg, label ?: labelFor(pkg))

    fun isInstalled(context: Context, pkg: String): Boolean =
        applicationInfo(context.packageManager, pkg) != null

    /** True for a known engine or a read-only WebView source. */
    fun isSupportedBrowser(engine: EngineKind): Boolean =
        TransferCapabilities.canBeSource(engine) || TransferCapabilities.canBeTarget(engine)

    /** Role-aware check used by the pickers and route guards. */
    fun canSelectBrowser(engine: EngineKind, asSource: Boolean): Boolean =
        if (asSource) TransferCapabilities.canBeSource(engine)
        else TransferCapabilities.canBeTarget(engine)

    fun chromiumExtensionUiAvailable(pkg: String): Boolean =
        TransferCapabilities.chromiumExtensionUiAvailable(pkg)

    fun geckoExtensionUiAvailable(pkg: String): Boolean =
        TransferCapabilities.geckoExtensionUiAvailable(pkg)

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

    internal fun detectType(pkg: String, label: String): EngineKind {
        val value = "$pkg $label".lowercase(Locale.ROOT)
        return when {
            GECKO_TOKENS.any { containsToken(value, it) } -> EngineKind.GECKO
            CHROMIUM_TOKENS.any { containsToken(value, it) } -> EngineKind.CHROMIUM
            else -> EngineKind.UNKNOWN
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
