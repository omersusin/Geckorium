package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.CookieReadResult

/**
 * Opt-in adapter for ordinary WebView apps without a verified app-specific
 * history/bookmark layout. Only the WebView cookie database has a stable
 * Chromium schema, so this adapter transfers readable plaintext cookies only.
 */
internal class GenericWebViewSourceAdapter : WebViewSourceAdapter {

    override val id: SourceAdapterId = SourceAdapterId.GENERIC

    /** Never auto-classified; the user must opt in to a manual WebView source. */
    override fun matchesPackage(packageName: String): Boolean = false

    override suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile? {
        val cookieCandidates = webViewCookieCandidates(dataDir)
        val found = existing(cookieCandidates)
        val cookies = cookieCandidates.firstOrNull { it in found } ?: return null
        return WebViewSourceProfile(
            adapter = id,
            packageName = packageName,
            dataDir = dataDir,
            cookiesDb = cookies
        )
    }

    override fun read(
        profile: WebViewSourceProfile,
        rows: SqliteRowReader,
        readCookies: (String) -> CookieReadResult,
        nowMillis: Long
    ): WebViewSourceData {
        val warnings = mutableListOf<String>()
        val cookieResult = readCookiesFrom(profile.cookiesDb, readCookies, warnings)
        return WebViewSourceData(
            cookies = cookieResult.cookies,
            encryptedCookiesSkipped = cookieResult.encryptedSkipped,
            encryptedCookieHosts = cookieResult.encryptedHosts,
            warnings = warnings
        )
    }
}

internal interface WebViewSourceAdapter {
    val id: SourceAdapterId

    /** True only for packages verified by this adapter. */
    fun matchesPackage(packageName: String): Boolean

    /**
     * Probes candidate paths. [existing] returns the subset of the given
     * absolute paths that exist (on-device this is a single root shell check).
     */
    suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile?

    /**
     * Reads data from the located files. Production passes a reader over
     * private cache copies and a cookie reader over an exported cookie DB.
     */
    fun read(
        profile: WebViewSourceProfile,
        rows: SqliteRowReader,
        readCookies: (String) -> CookieReadResult = { CookieReadResult(emptyList()) },
        nowMillis: Long = System.currentTimeMillis()
    ): WebViewSourceData
}

internal object WebViewSourceAdapters {

    val MAGLEV: WebViewSourceAdapter = MaglevSourceAdapter()
    val ONE_DM_PLUS: WebViewSourceAdapter = OneDmPlusSourceAdapter()
    val GENERIC: WebViewSourceAdapter = GenericWebViewSourceAdapter()

    /** Adapters that own their package without any user opt-in. */
    val explicit: List<WebViewSourceAdapter> = listOf(MAGLEV, ONE_DM_PLUS)

    val all: List<WebViewSourceAdapter> = listOf(MAGLEV, ONE_DM_PLUS, GENERIC)

    fun forPackage(packageName: String): WebViewSourceAdapter? =
        explicit.firstOrNull { it.matchesPackage(packageName) }

    fun forId(id: SourceAdapterId): WebViewSourceAdapter = when (id) {
        SourceAdapterId.MAGLEV -> MAGLEV
        SourceAdapterId.ONE_DM_PLUS -> ONE_DM_PLUS
        SourceAdapterId.GENERIC -> GENERIC
    }

    fun forId(id: String?): WebViewSourceAdapter? =
        SourceAdapterId.fromId(id)?.let { forId(it) }

    /**
     * Resolves a source profile through root. Explicit adapters are always
     * eligible; the generic WebView probe requires [includeGeneric] opt-in.
     */
    suspend fun resolve(
        packageName: String,
        includeGeneric: Boolean = false
    ): WebViewSourceProfile? {
        val adapter = forPackage(packageName)
            ?: if (includeGeneric) GENERIC else return null
        val dataDir = BrowserPaths.dataDir(packageName) ?: return null
        return adapter.locate(packageName, dataDir) { candidates ->
            BrowserPaths.existsAll(candidates)
        }
    }
}
