package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.SavedPage
import com.omersusin.geckorium.core.portable.SavedVisit
import com.omersusin.geckorium.core.portable.VisitKind

/**
 * 1DM+ (idm.internet.download.manager.plus). What the app writes:
 *  - databases/historyManager: table "history", one row per visit, time in ms
 *  - databases/download.db: table "browser_tab_urls". Incognito tabs are in a
 *    table of their own, and this code never reads it.
 * The app has no bookmarks.
 */
internal class OneDmPlusSourceAdapter : WebViewSourceAdapter {

    override val id: SourceAdapterId = SourceAdapterId.ONE_DM_PLUS

    override fun matchesPackage(packageName: String): Boolean = packageName == PACKAGE

    override suspend fun locate(
        packageName: String,
        dataDir: String,
        existing: suspend (List<String>) -> Set<String>
    ): WebViewSourceProfile? {
        val history = "$dataDir/databases/historyManager"
        val tabs = "$dataDir/databases/download.db"
        val cookies = webViewCookieCandidates(dataDir)
        val found = existing(cookies + history + tabs)
        if (found.isEmpty()) return null
        return WebViewSourceProfile(
            adapter = id,
            packageName = packageName,
            dataDir = dataDir,
            historyDb = history.takeIf { it in found },
            tabsDb = tabs.takeIf { it in found },
            cookiesDb = cookies.firstOrNull { it in found }
        )
    }

    override fun read(profile: WebViewSourceProfile, rows: SqliteRowReader, nowMillis: Long) = WebViewSourceData(
        pages = profile.historyDb?.let { readHistory(it, rows, nowMillis) }.orEmpty(),
        tabs = profile.tabsDb?.let { readTabs(it, rows) }.orEmpty()
    )

    private fun readHistory(path: String, rows: SqliteRowReader, nowMillis: Long): List<SavedPage> {
        val times = LinkedHashMap<String, MutableList<Long>>()
        val titles = HashMap<String, String>()
        rows.forEachRow(path, "history") { row ->
            val url = row.rowString("url")?.trim().orEmpty()
            val time = SourceTimestamps.toUnixMillis(row.rowLong("time"), nowMillis)
            if (SourceUrls.isImportable(url) && time > 0) {
                times.getOrPut(url) { ArrayList() }.add(time)
                row.rowString("title")?.trim()?.takeIf { it.isNotEmpty() }?.let { titles[url] = it }
            }
            true
        }
        return times.map { (url, visits) ->
            SavedPage(
                url = url,
                title = SourceUrls.cleanTitle(titles[url], SourceUrls.hostOf(url)),
                visits = visits.sorted().map { SavedVisit(it, VisitKind.LINK, 0) }
            )
        }
    }

    private fun readTabs(path: String, rows: SqliteRowReader): List<PortableTab> {
        val tabs = ArrayList<Pair<Long, PortableTab>>()
        rows.forEachRow(path, "browser_tab_urls") { row ->
            val url = row.rowString("url")?.trim().orEmpty()
            if (SourceUrls.isImportable(url)) {
                val order = row.rowLong("order_id") ?: row.rowLong("tab_id") ?: tabs.size.toLong()
                val title = SourceUrls.cleanTitle(row.rowString("title"), SourceUrls.hostOf(url))
                // The app does not store when a tab was last used.
                tabs.add(order to PortableTab(url, title, lastAccessMillis = 0))
            }
            true
        }
        return tabs.sortedBy { it.first }.map { it.second }
    }

    companion object {
        const val PACKAGE = "idm.internet.download.manager.plus"
    }
}
