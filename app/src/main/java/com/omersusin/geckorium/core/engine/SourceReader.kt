package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.TabMigrator
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumAddressStore
import com.omersusin.geckorium.core.portable.ChromiumCookieStore
import com.omersusin.geckorium.core.portable.CookieMover
import com.omersusin.geckorium.core.portable.CookieReadResult
import com.omersusin.geckorium.core.portable.GeckoAddressStore
import com.omersusin.geckorium.core.portable.LoginReadResult
import com.omersusin.geckorium.core.portable.PlacesMover
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.SavedAddress
import com.omersusin.geckorium.core.portable.SavedPlaces
import com.omersusin.geckorium.core.portable.TabMover
import com.omersusin.geckorium.core.portable.sameEngine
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

    /** Null for apps that know no addresses. */
    suspend fun addresses(): List<SavedAddress>? = null

    /** Passwords that need no unlocking, because they come from a file or another device. */
    val passwords: LoginReadResult? get() = null

    /** Extensions of a browser on another device. Only their names came along. */
    val extensions: List<BrowserExtension>? get() = null

    /** Details that only one browser family understands survive a transfer inside this family. */
    fun isLike(target: BrowserPlace): Boolean = place?.let { sameEngine(it, target) } ?: false
}

/** Data that another device sent, or that was in a .geckorium file. */
internal class ParcelReader(override val packageName: String, private val parcel: Parcel) : SourceReader {
    override val label get() = parcel.source.label
    override val place: BrowserPlace? get() = null
    override suspend fun places(history: Boolean, bookmarks: Boolean) =
        SavedPlaces(parcel.pages.takeIf { history }, parcel.bookmarks.takeIf { bookmarks })
    override suspend fun cookies() = parcel.cookies?.let { CookieReadResult(it) }
    override suspend fun tabs() = parcel.tabs.orEmpty()
    override suspend fun addresses() = parcel.addresses
    override val passwords get() = parcel.logins?.let { LoginReadResult(it) }
    override val extensions get() = parcel.extensions
    override fun isLike(target: BrowserPlace) = when (target) {
        is BrowserPlace.Gecko -> parcel.source.engine == EngineKind.GECKO
        is BrowserPlace.Chromium -> parcel.source.engine == EngineKind.CHROMIUM
    }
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

    /** Neither browser creates the file before the first address or form was saved. */
    override suspend fun addresses(): List<SavedAddress> = files.pull(addressFile(place), "addresses_source.db")?.let {
        if (place is BrowserPlace.Gecko) GeckoAddressStore.read(it) else ChromiumAddressStore.read(it)
    }.orEmpty().filter { !it.isEmpty }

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

internal fun addressFile(place: BrowserPlace) = when (place) {
    is BrowserPlace.Gecko -> "${place.profile.dataDir}/databases/${GeckoAddressStore.FILE}"
    is BrowserPlace.Chromium -> "${place.profile.profileDir}/${ChromiumAddressStore.FILE}"
}
