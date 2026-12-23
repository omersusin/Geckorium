package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.CookieReadResult
import com.omersusin.geckorium.core.SourcePlace

/**
 * Explicit read-only adapter for 1DM+ (idm.internet.download.manager.plus).
 *
 * Verified layout:
 *  - databases/historyManager: history(id, url, title, time), time in Unix ms
 *  - databases/download.db: browser_tab_urls(tab_id, url, title, d_mode, order_id)
 *    Incognito tabs live in a separate table and are deliberately never read.
 *  - app_webview/.../Cookies: Chromium-format WebView cookie database
 *  - no bookmark database is provided by the app
 */
internal class OneDmPlusSourceAdapter : WebViewSourceAdapter {

    override val id: SourceAdapterId = SourceAdapterId.ONE_DM_PLUS

    override fun matchesPackage(packageName: String): Boolean = packageName == PACKAGE

    override suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile? {
        val historyCandidates = listOf("$dataDir/databases/historyManager")
        val tabsCandidates = listOf("$dataDir/databases/download.db")
        val cookieCandidates = webViewCookieCandidates(dataDir)
        val found = existing(historyCandidates + tabsCandidates + cookieCandidates)
        val history = historyCandidates.firstOrNull { it in found }
        val tabs = tabsCandidates.firstOrNull { it in found }
        val cookies = cookieCandidates.firstOrNull { it in found }
        if (history == null && tabs == null && cookies == null) return null
        return WebViewSourceProfile(
            adapter = id,
            packageName = packageName,
            dataDir = dataDir,
            historyDb = history,
            tabsDb = tabs,
            bookmarksDb = null,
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
        val places = profile.historyDb?.let { readHistory(it, rows, nowMillis, warnings) }.orEmpty()
        val tabs = profile.tabsDb?.let { readTabs(it, rows, nowMillis, warnings) }.orEmpty()
        val cookieResult = readCookiesFrom(profile.cookiesDb, readCookies, warnings)
        return WebViewSourceData(
            places = places,
            bookmarks = emptyList(),
            tabs = tabs,
            cookies = cookieResult.cookies,
            encryptedCookiesSkipped = cookieResult.encryptedSkipped,
            encryptedCookieHosts = cookieResult.encryptedHosts,
            warnings = warnings
        )
    }

    private data class MutableHistory(
        val url: String,
        var title: String = "",
        var lastMillis: Long = 0,
        val timesMillis: MutableList<Long> = mutableListOf()
    )

    private fun readHistory(
        path: String,
        rows: SqliteRowReader,
        nowMillis: Long,
        warnings: MutableList<String>
    ): List<SourcePlace> {
        val byUrl = LinkedHashMap<String, MutableHistory>()
        var invalidTimestamps = 0
        var totalRows = 0
        var truncated = false
        rows.forEachRow(path, "history") { row ->
            if (totalRows >= MAX_HISTORY_ROWS) {
                truncated = true
                return@forEachRow false
            }
            totalRows++
            val url = row.rowString("url")?.trim().orEmpty()
            if (!SourceUrls.isImportable(url)) return@forEachRow true
            val time = SourceTimestamps.toUnixMillis(row.rowLong("time"), nowMillis)
            if (time <= 0) {
                invalidTimestamps++
                return@forEachRow true
            }
            val entry = byUrl.getOrPut(url) { MutableHistory(url) }
            val title = row.rowString("title").orEmpty().trim()
            if (title.isNotEmpty()) entry.title = title
            entry.timesMillis.add(time)
            if (time > entry.lastMillis) entry.lastMillis = time
            true
        }
        if (invalidTimestamps > 0) {
            warnings.add("$invalidTimestamps history row(s) without a valid timestamp were skipped.")
        }
        if (truncated) {
            warnings.add("History exceeded $MAX_HISTORY_ROWS rows; extra rows were skipped.")
        }
        return byUrl.values.map { entry ->
            val times = entry.timesMillis.sorted()
            SourcePlace(
                url = entry.url,
                title = SourceUrls.cleanTitle(
                    entry.title, SourceUrls.hostOf(entry.url), MAX_TITLE_LENGTH
                ),
                visitCount = times.size.coerceAtLeast(1),
                lastVisitMicros = entry.lastMillis * 1000L,
                typed = false,
                visits = times.map { it * 1000L }.toMutableList()
            )
        }
    }

    private fun readTabs(
        path: String,
        rows: SqliteRowReader,
        nowMillis: Long,
        warnings: MutableList<String>
    ): List<SourceTab> {
        val tabs = ArrayList<SourceTab>()
        var truncated = false
        rows.forEachRow(path, "browser_tab_urls") { row ->
            if (tabs.size >= MAX_TABS) {
                truncated = true
                return@forEachRow false
            }
            val url = row.rowString("url")?.trim().orEmpty()
            if (!SourceUrls.isImportable(url)) return@forEachRow true
            val title = SourceUrls.cleanTitle(
                row.rowString("title"), SourceUrls.hostOf(url), MAX_TITLE_LENGTH
            )
            val order = row.rowLong("order_id")
                ?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()
                ?: row.rowLong("tab_id")
                    ?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()
                ?: tabs.size
            tabs.add(
                SourceTab(
                    url = url,
                    title = title,
                    order = order,
                    // 1DM+ does not store a per-tab access timestamp.
                    lastAccessMillis = 0L
                )
            )
            true
        }
        if (truncated) {
            warnings.add("Open tabs exceeded $MAX_TABS rows; extra rows were skipped.")
        }
        return tabs.sortedWith(compareBy({ it.order }, { it.url }))
    }

    companion object {
        const val PACKAGE = "idm.internet.download.manager.plus"
        private const val MAX_HISTORY_ROWS = 50_000
        private const val MAX_TABS = 1_000
        private const val MAX_TITLE_LENGTH = 1_000
    }
}
