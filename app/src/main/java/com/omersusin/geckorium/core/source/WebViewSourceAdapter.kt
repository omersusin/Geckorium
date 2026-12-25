package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.BrowserPaths

/**
 * Knows how one app stores what a person would call browser data.
 *
 * To support another app: write an adapter with [locate] and [read], add an id
 * to [SourceAdapterId] and a line to [WebViewSourceAdapters]. Cookies need no
 * code, they work for every app with a WebView.
 */
internal interface WebViewSourceAdapter {
    val id: SourceAdapterId

    /** True only for packages whose files were really looked at. */
    fun matchesPackage(packageName: String): Boolean

    /**
     * Finds the files of the app, or null when it has none of them. [existing]
     * returns those of the given paths that exist, with one root command.
     */
    suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile?

    /** Reads the copies of the files that [locate] found. */
    fun read(profile: WebViewSourceProfile, rows: SqliteRowReader, nowMillis: Long): WebViewSourceData
}

/**
 * Any other app with a WebView. Only cookies have the same place and format
 * everywhere, so only they move. The user has to choose such an app by hand.
 */
internal class GenericWebViewSourceAdapter : WebViewSourceAdapter {

    override val id: SourceAdapterId = SourceAdapterId.GENERIC

    override fun matchesPackage(packageName: String): Boolean = false

    override suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile? {
        val candidates = webViewCookieCandidates(dataDir)
        val found = existing(candidates)
        val cookies = candidates.firstOrNull { it in found } ?: return null
        return WebViewSourceProfile(id, packageName, dataDir, cookiesDb = cookies)
    }

    override fun read(profile: WebViewSourceProfile, rows: SqliteRowReader, nowMillis: Long) = WebViewSourceData()
}

internal object WebViewSourceAdapters {

    val MAGLEV: WebViewSourceAdapter = MaglevSourceAdapter()
    val ONE_DM_PLUS: WebViewSourceAdapter = OneDmPlusSourceAdapter()
    val GENERIC: WebViewSourceAdapter = GenericWebViewSourceAdapter()

    /** Adapters that recognise their app without help from the user. */
    val explicit: List<WebViewSourceAdapter> = listOf(MAGLEV, ONE_DM_PLUS)

    val all: List<WebViewSourceAdapter> = explicit + GENERIC

    fun forPackage(packageName: String): WebViewSourceAdapter? =
        explicit.firstOrNull { it.matchesPackage(packageName) }

    fun forId(id: SourceAdapterId): WebViewSourceAdapter = all.first { it.id == id }

    fun forId(id: String?): WebViewSourceAdapter? = SourceAdapterId.fromId(id)?.let { forId(it) }

    /** Looks for the files of an app. The app was chosen as a source, so the generic adapter may try too. */
    suspend fun resolve(packageName: String): WebViewSourceProfile? {
        val dataDir = BrowserPaths.dataDir(packageName) ?: return null
        val adapter = forPackage(packageName) ?: GENERIC
        return adapter.locate(packageName, dataDir) { BrowserPaths.existsAll(it) }
    }
}
