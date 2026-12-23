package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.CookieReadResult
import com.omersusin.geckorium.core.SourceBookmark
import com.omersusin.geckorium.core.SourcePlace
import org.json.JSONArray

/**
 * Explicit read-only adapter for Maglev (com.maglev).
 *
 * Verified layout:
 *  - files/SQLite/maglev-history.db: pages + tabs tables (Unix milliseconds)
 *  - files/SQLite/ExpoSQLiteStorage (or legacy maglev-storage.db): storage(k,v)
 *    holding maglev.browser.bookmarks.v1 JSON
 *  - app_webview/.../Cookies: Chromium-format WebView cookie database
 */
internal class MaglevSourceAdapter : WebViewSourceAdapter {

    override val id: SourceAdapterId = SourceAdapterId.MAGLEV

    override fun matchesPackage(packageName: String): Boolean = packageName == PACKAGE

    override suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile? {
        val historyCandidates = listOf("$dataDir/files/SQLite/maglev-history.db")
        val storageCandidates = listOf(
            "$dataDir/files/SQLite/ExpoSQLiteStorage",
            "$dataDir/files/SQLite/maglev-storage.db",
            "$dataDir/databases/ExpoSQLiteStorage"
        )
        val cookieCandidates = webViewCookieCandidates(dataDir)
        val found = existing(historyCandidates + storageCandidates + cookieCandidates)
        val history = historyCandidates.firstOrNull { it in found }
        val storage = storageCandidates.firstOrNull { it in found }
        val cookies = cookieCandidates.firstOrNull { it in found }
        if (history == null && storage == null && cookies == null) return null
        return WebViewSourceProfile(
            adapter = id,
            packageName = packageName,
            dataDir = dataDir,
            historyDb = history,
            tabsDb = history,
            bookmarksDb = storage,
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
        val places = profile.historyDb?.let { readPages(it, rows, nowMillis, warnings) }.orEmpty()
        val tabs = profile.tabsDb?.let { readTabs(it, rows, nowMillis, warnings) }.orEmpty()
        val bookmarks = profile.bookmarksDb?.let { readBookmarks(it, rows, nowMillis) }.orEmpty()
        val cookieResult = readCookiesFrom(profile.cookiesDb, readCookies, warnings)
        return WebViewSourceData(
            places = places,
            bookmarks = bookmarks,
            tabs = tabs,
            cookies = cookieResult.cookies,
            encryptedCookiesSkipped = cookieResult.encryptedSkipped,
            encryptedCookieHosts = cookieResult.encryptedHosts,
            warnings = warnings
        )
    }

    private fun readPages(
        path: String,
        rows: SqliteRowReader,
        nowMillis: Long,
        warnings: MutableList<String>
    ): List<SourcePlace> {
        val places = LinkedHashMap<String, SourcePlace>()
        var invalidTimestamps = 0
        var truncated = false
        rows.forEachRow(path, "pages") { row ->
            if (places.size >= MAX_HISTORY_ROWS) {
                truncated = true
                return@forEachRow false
            }
            val url = row.rowString("url")?.trim().orEmpty()
            if (!SourceUrls.isImportable(url)) return@forEachRow true
            val first = SourceTimestamps.toUnixMillis(row.rowLong("first_visited"), nowMillis)
            val last = SourceTimestamps.toUnixMillis(row.rowLong("last_visited"), nowMillis)
            val times = ArrayList<Long>(2)
            if (first > 0) times.add(first)
            if (last > 0 && last != first) times.add(last)
            if (times.isEmpty()) {
                invalidTimestamps++
                return@forEachRow true
            }
            times.sort()
            val rawVisits = row.rowLong("visits")?.coerceIn(1L, 1_000_000L)?.toInt() ?: 1
            val title = SourceUrls.cleanTitle(
                row.rowString("title"), SourceUrls.hostOf(url), MAX_TITLE_LENGTH
            )
            val visitMicros = times.map { it * 1000L }
            val lastVisitMicros = times.last() * 1000L
            val existing = places[url]
            if (existing == null) {
                places[url] = SourcePlace(
                    url = url,
                    title = title,
                    visitCount = maxOf(rawVisits, times.size),
                    lastVisitMicros = lastVisitMicros,
                    typed = false,
                    visits = visitMicros.toMutableList()
                )
            } else {
                existing.visits.addAll(visitMicros)
                places[url] = SourcePlace(
                    url = url,
                    title = title.ifBlank { existing.title },
                    visitCount = maxOf(existing.visitCount, rawVisits, existing.visits.size),
                    lastVisitMicros = maxOf(existing.lastVisitMicros, lastVisitMicros),
                    typed = existing.typed,
                    visits = existing.visits
                )
            }
            true
        }
        if (invalidTimestamps > 0) {
            warnings.add("$invalidTimestamps history row(s) without a valid timestamp were skipped.")
        }
        if (truncated) {
            warnings.add("History exceeded $MAX_HISTORY_ROWS rows; extra rows were skipped.")
        }
        return places.values.toList()
    }

    private fun readTabs(
        path: String,
        rows: SqliteRowReader,
        nowMillis: Long,
        warnings: MutableList<String>
    ): List<SourceTab> {
        val tabs = ArrayList<SourceTab>()
        var truncated = false
        rows.forEachRow(path, "tabs") { row ->
            if (tabs.size >= MAX_TABS) {
                truncated = true
                return@forEachRow false
            }
            val url = row.rowString("url")?.trim().orEmpty()
            if (!SourceUrls.isImportable(url)) return@forEachRow true
            val title = SourceUrls.cleanTitle(
                row.rowString("title"), SourceUrls.hostOf(url), MAX_TITLE_LENGTH
            )
            val order = row.rowLong("position")
                ?.coerceIn(0L, Int.MAX_VALUE.toLong())?.toInt()
                ?: tabs.size
            val lastActive = SourceTimestamps.toUnixMillis(row.rowLong("last_active"), nowMillis)
            tabs.add(
                SourceTab(
                    url = url,
                    title = title,
                    order = order,
                    lastAccessMillis = lastActive
                )
            )
            true
        }
        if (truncated) {
            warnings.add("Open tabs exceeded $MAX_TABS rows; extra rows were skipped.")
        }
        return tabs.sortedWith(compareBy({ it.order }, { it.url }))
    }

    private fun readBookmarks(
        path: String,
        rows: SqliteRowReader,
        nowMillis: Long
    ): List<SourceBookmark> {
        var raw: String? = null
        rows.forEachRow(path, "storage") { row ->
            if (row.rowString("key") == BOOKMARKS_KEY) {
                raw = row.rowString("value")
                false
            } else {
                true
            }
        }
        return parseBookmarks(raw, nowMillis)
    }

    private fun parseBookmarks(raw: String?, nowMillis: Long): List<SourceBookmark> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = try {
            JSONArray(raw)
        } catch (_: Exception) {
            return emptyList()
        }
        val seen = LinkedHashSet<String>()
        val out = ArrayList<SourceBookmark>()
        for (index in 0 until array.length()) {
            if (out.size >= MAX_BOOKMARKS) break
            val obj = array.optJSONObject(index) ?: continue
            val url = obj.optString("url", "").trim()
            if (!SourceUrls.isImportable(url)) continue
            val key = SourceUrls.normalizeKey(url)
            if (key.isEmpty() || !seen.add(key)) continue
            val title = SourceUrls.cleanTitle(
                obj.optString("title", ""), SourceUrls.hostOf(url), 200
            )
            val addedAt = obj.opt("addedAt")
            val rawAdded = when (addedAt) {
                is Number -> addedAt.toLong()
                is String -> addedAt.trim().toLongOrNull()
                else -> null
            }
            out.add(
                SourceBookmark(
                    title = title,
                    url = url,
                    path = listOf(MOBILE_BOOKMARKS_PATH),
                    dateAddedMillis = SourceTimestamps.toUnixMillis(rawAdded, nowMillis)
                )
            )
        }
        return out
    }

    companion object {
        const val PACKAGE = "com.maglev"
        const val BOOKMARKS_KEY = "maglev.browser.bookmarks.v1"
        private const val MOBILE_BOOKMARKS_PATH = "Mobile Bookmarks"
        private const val MAX_HISTORY_ROWS = 50_000
        private const val MAX_BOOKMARKS = 5_000
        private const val MAX_TABS = 1_000
        private const val MAX_TITLE_LENGTH = 1_000
    }
}
