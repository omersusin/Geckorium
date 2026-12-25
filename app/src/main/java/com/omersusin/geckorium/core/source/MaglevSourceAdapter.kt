package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.portable.BookmarkRoot
import com.omersusin.geckorium.core.portable.BookmarkTree
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.SavedBookmark
import com.omersusin.geckorium.core.portable.SavedPage
import com.omersusin.geckorium.core.portable.SavedVisit
import com.omersusin.geckorium.core.portable.VisitKind
import org.json.JSONArray
import org.json.JSONException

/**
 * Maglev (com.maglev). What the app writes:
 *  - files/SQLite/maglev-history.db: tables "pages" and "tabs", times in ms
 *  - files/SQLite/ExpoSQLiteStorage (older: maglev-storage.db): table
 *    "storage" with keys and values. One value holds the bookmarks as JSON.
 */
internal class MaglevSourceAdapter : WebViewSourceAdapter {

    override val id: SourceAdapterId = SourceAdapterId.MAGLEV

    override fun matchesPackage(packageName: String): Boolean = packageName == PACKAGE

    override suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile? {
        val history = "$dataDir/files/SQLite/maglev-history.db"
        val storage = listOf(
            "$dataDir/files/SQLite/ExpoSQLiteStorage",
            "$dataDir/files/SQLite/maglev-storage.db",
            "$dataDir/databases/ExpoSQLiteStorage"
        )
        val cookies = webViewCookieCandidates(dataDir)
        val found = existing(storage + cookies + history)
        if (found.isEmpty()) return null
        return WebViewSourceProfile(
            adapter = id,
            packageName = packageName,
            dataDir = dataDir,
            historyDb = history.takeIf { it in found },
            tabsDb = history.takeIf { it in found },
            bookmarksDb = storage.firstOrNull { it in found },
            cookiesDb = cookies.firstOrNull { it in found }
        )
    }

    override fun read(profile: WebViewSourceProfile, rows: SqliteRowReader, nowMillis: Long) = WebViewSourceData(
        pages = profile.historyDb?.let { readPages(it, rows, nowMillis) }.orEmpty(),
        bookmarks = profile.bookmarksDb?.let { readBookmarks(it, rows, nowMillis) } ?: BookmarkTree.EMPTY,
        tabs = profile.tabsDb?.let { readTabs(it, rows, nowMillis) }.orEmpty()
    )

    /** The app stores the first and the last visit of a page, and how many there were. */
    private fun readPages(path: String, rows: SqliteRowReader, nowMillis: Long): List<SavedPage> {
        val pages = LinkedHashMap<String, SavedPage>()
        rows.forEachRow(path, "pages") { row ->
            val url = row.rowString("url")?.trim().orEmpty()
            val times = listOf("first_visited", "last_visited")
                .map { SourceTimestamps.toUnixMillis(row.rowLong(it), nowMillis) }
            val visits = (pages[url]?.visits.orEmpty().map { it.timeMillis } + times).filter { it > 0 }.distinct().sorted()
            if (SourceUrls.isImportable(url) && visits.isNotEmpty()) {
                val count = row.rowLong("visits")?.coerceIn(1, 1_000_000)?.toInt() ?: 1
                pages[url] = SavedPage(
                    url = url,
                    title = SourceUrls.cleanTitle(row.rowString("title"), SourceUrls.hostOf(url)),
                    visits = visits.map { SavedVisit(it, VisitKind.LINK, 0) },
                    visitCount = maxOf(count, visits.size, pages[url]?.visitCount ?: 0)
                )
            }
            true
        }
        return pages.values.toList()
    }

    private fun readTabs(path: String, rows: SqliteRowReader, nowMillis: Long): List<PortableTab> {
        val tabs = ArrayList<Pair<Long, PortableTab>>()
        rows.forEachRow(path, "tabs") { row ->
            val url = row.rowString("url")?.trim().orEmpty()
            if (SourceUrls.isImportable(url)) {
                val tab = PortableTab(
                    url = url,
                    title = SourceUrls.cleanTitle(row.rowString("title"), SourceUrls.hostOf(url)),
                    lastAccessMillis = SourceTimestamps.toUnixMillis(row.rowLong("last_active"), nowMillis)
                )
                tabs.add((row.rowLong("position") ?: tabs.size.toLong()) to tab)
            }
            true
        }
        return tabs.sortedBy { it.first }.map { it.second }
    }

    private fun readBookmarks(path: String, rows: SqliteRowReader, nowMillis: Long): BookmarkTree {
        var json: String? = null
        rows.forEachRow(path, "storage") { row ->
            if (row.rowString("key") == BOOKMARKS_KEY) json = row.rowString("value")
            json == null
        }
        val array = try {
            JSONArray(json ?: return BookmarkTree.EMPTY)
        } catch (_: JSONException) {
            return BookmarkTree.EMPTY
        }
        val seen = HashSet<String>()
        val marks = (0 until array.length()).mapNotNull { array.optJSONObject(it) }.mapNotNull { entry ->
            val url = entry.optString("url").trim()
            if (!SourceUrls.isImportable(url) || !seen.add(SourceUrls.normalizeKey(url))) return@mapNotNull null
            val added = when (val value = entry.opt("addedAt")) {
                is Number -> value.toLong()
                is String -> value.trim().toLongOrNull()
                else -> null
            }
            SavedBookmark(
                title = SourceUrls.cleanTitle(entry.optString("title"), SourceUrls.hostOf(url)),
                url = url,
                addedMillis = SourceTimestamps.toUnixMillis(added, nowMillis)
            )
        }
        return if (marks.isEmpty()) BookmarkTree.EMPTY else BookmarkTree(mapOf(BookmarkRoot.MOBILE to marks))
    }

    companion object {
        const val PACKAGE = "com.maglev"
        const val BOOKMARKS_KEY = "maglev.browser.bookmarks.v1"
    }
}
