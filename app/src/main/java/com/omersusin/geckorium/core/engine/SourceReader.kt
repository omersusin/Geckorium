package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.TabMigrator
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumCookieStore
import com.omersusin.geckorium.core.portable.CookieMover
import com.omersusin.geckorium.core.portable.CookieReadResult
import com.omersusin.geckorium.core.portable.LoginReadResult
import com.omersusin.geckorium.core.portable.PlacesMover
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.SavedPlaces
import com.omersusin.geckorium.core.portable.TabMover
import com.omersusin.geckorium.core.source.AndroidSqliteRowReader
import com.omersusin.geckorium.core.source.WebViewSourceAdapters
import com.omersusin.geckorium.core.source.WebViewSourceData
import com.omersusin.geckorium.core.source.WebViewSourceProfile

/**
 * The side of a transfer that is only read. A browser and an app with a WebView
 * look the same from here, so the steps that write need no special cases.
 */
internal interface SourceReader {
    val packageName: String

    /** The name people know. */
    val label: String

    /** Null for apps with a WebView. They have no passwords, extensions or settings to offer. */
    val place: BrowserPlace?

    suspend fun places(history: Boolean, bookmarks: Boolean): SavedPlaces

    /** Null when the source never stored a cookie. */
    suspend fun cookies(): CookieReadResult?

    suspend fun tabs(): List<PortableTab>

    /** Passwords that need no unlocking, because they come from a file. */
    val passwords: LoginReadResult? get() = null
}

/** A CSV file that another browser or a password manager exported. It holds passwords and nothing else. */
internal class PasswordFileSource(override val passwords: LoginReadResult) : SourceReader {
    override val packageName get() = ""
    override val label get() = ""
    override val place: BrowserPlace? get() = null
    override suspend fun places(history: Boolean, bookmarks: Boolean) = SavedPlaces(null, null)
    override suspend fun cookies(): CookieReadResult? = null
    override suspend fun tabs(): List<PortableTab> = emptyList()
}

internal class BrowserSource(override val place: BrowserPlace, private val files: RootFiles) : SourceReader {

    override val packageName get() = place.packageName
    override val label get() = place.label

    override suspend fun places(history: Boolean, bookmarks: Boolean) =
        PlacesMover(files).read(place, history, bookmarks)

    override suspend fun cookies() = CookieMover(files).read(place)

    override suspend fun tabs(): List<PortableTab> = TabMover(files).read(place) ?: oldTabs()

    /** Session files of the kind that desktop browsers write. A few forks still use them. */
    private suspend fun oldTabs(): List<PortableTab> {
        val copy: suspend (String, String) -> String? = { path, name -> files.pull(path, name)?.absolutePath }
        val read = when (val place = place) {
            is BrowserPlace.Chromium -> TabMigrator.collectChromium(place.profile, copy)
            is BrowserPlace.Gecko -> TabMigrator.collectGecko(place.profile, copy)
        }
        return read.tabs.map { PortableTab(it.url, it.title, it.lastAccessMillis) }
    }
}

internal class WebViewSource(
    private val found: WebViewSourceProfile,
    override val label: String,
    private val files: RootFiles
) : SourceReader {

    override val packageName get() = found.packageName
    override val place: BrowserPlace? get() = null
    private var data: WebViewSourceData? = null

    override suspend fun places(history: Boolean, bookmarks: Boolean) = SavedPlaces(
        pages = if (history) data().pages else null,
        bookmarks = if (bookmarks) data().bookmarks else null
    )

    override suspend fun cookies(): CookieReadResult? {
        val path = found.cookiesDb ?: return null
        val file = files.pull(path, "webview_cookies.db") ?: return CookieReadResult(emptyList(), unreadable = 1)
        return ChromiumCookieStore.read(file)
    }

    override suspend fun tabs(): List<PortableTab> = data().tabs

    /** Reads the app's files once. Two kinds of data can be in the same database. */
    private suspend fun data(): WebViewSourceData {
        data?.let { return it }
        val copies = HashMap<String, String?>()
        for (path in listOfNotNull(found.historyDb, found.tabsDb, found.bookmarksDb).distinct()) {
            copies[path] = files.pull(path, "webview_${copies.size}.db")?.absolutePath
        }
        val local = found.copy(
            historyDb = copies[found.historyDb],
            tabsDb = copies[found.tabsDb],
            bookmarksDb = copies[found.bookmarksDb]
        )
        return WebViewSourceAdapters.forId(found.adapter)
            .read(local, AndroidSqliteRowReader(), System.currentTimeMillis())
            .also { data = it }
    }
}
