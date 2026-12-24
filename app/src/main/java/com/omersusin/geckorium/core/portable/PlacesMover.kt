package com.omersusin.geckorium.core.portable

/** History and bookmarks of one browser. Null means: the browser has no such file. */
class SavedPlaces(val pages: List<SavedPage>?, val bookmarks: BookmarkTree?)

data class PlacesOutcome(
    val history: HistoryWriteResult? = null,
    val bookmarks: BookmarkWriteResult? = null,
    val historyFailed: Boolean = false,
    val bookmarksFailed: Boolean = false
)

/** Copies history and bookmarks between any two browsers. */
class PlacesMover(private val files: RootFiles) {

    suspend fun read(source: BrowserPlace, history: Boolean, bookmarks: Boolean): SavedPlaces = when (source) {
        is BrowserPlace.Chromium -> SavedPlaces(
            pages = if (!history) null
            else files.pull(source.profile.history, "source_history.db")?.let(ChromiumHistoryStore::read),
            bookmarks = if (!bookmarks) null else readBookmarks(source)
        )
        is BrowserPlace.Gecko -> {
            val file = files.pull(source.profile.placesDb, "source_places.db")?.takeIf(GeckoPlacesStore::canUse)
            SavedPlaces(
                pages = if (history) file?.let(GeckoPlacesStore::readHistory) else null,
                bookmarks = if (bookmarks) file?.let(GeckoPlacesStore::readBookmarks) else null
            )
        }
    }

    suspend fun write(target: BrowserPlace, places: SavedPlaces, sameEngine: Boolean, nowMillis: Long): PlacesOutcome =
        when (target) {
            is BrowserPlace.Chromium -> {
                val history = places.pages?.let { writeHistory(target, it, sameEngine) }
                val marks = places.bookmarks?.let { writeBookmarks(target, it, nowMillis) }
                PlacesOutcome(
                    history, marks,
                    historyFailed = places.pages != null && history == null,
                    bookmarksFailed = places.bookmarks != null && marks == null
                )
            }
            is BrowserPlace.Gecko -> writeFirefox(target, places, sameEngine, nowMillis)
        }

    // ---- Chromium ---------------------------------------------------------

    /** A signed-in Chrome keeps the bookmarks of the account in a second file. */
    private suspend fun readBookmarks(source: BrowserPlace.Chromium): BookmarkTree? {
        val trees = listOf(source.profile.bookmarks, "${source.profile.profileDir}/AccountBookmarks")
            .mapNotNull { ChromiumBookmarks.read(files.pullText(it)) }
        if (trees.isEmpty()) return null
        return BookmarkTree(BookmarkRoot.values().associateWith { root -> trees.flatMap { it.roots[root].orEmpty() } })
    }

    private suspend fun writeHistory(target: BrowserPlace.Chromium, pages: List<SavedPage>, sameEngine: Boolean): HistoryWriteResult? {
        if (pages.isEmpty()) return HistoryWriteResult(0, 0)
        val file = files.pull(target.profile.history, "target_history.db") ?: return null
        val result = ChromiumHistoryStore.merge(file, pages, sameEngine)
        if (result.visits == 0) return result
        return result.takeIf { files.push(file, target.profile.history, target.packageName) }
    }

    private suspend fun writeBookmarks(target: BrowserPlace.Chromium, tree: BookmarkTree, nowMillis: Long): BookmarkWriteResult? {
        if (tree.isEmpty) return BookmarkWriteResult(0, 0)
        val path = target.profile.bookmarks
        val old = files.pullText(path)
        // The file may be missing in a new browser. It may not be unreadable.
        if (old == null && files.names(target.profile.profileDir).contains(path.substringAfterLast('/'))) return null
        val merged = ChromiumBookmarks.merge(old, tree, nowMillis) ?: return null
        if (merged.result.added == 0) return merged.result
        if (!files.pushText(merged.json, path, target.packageName)) return null
        // Chromium would prefer this older copy after a crash.
        files.delete("$path.bak")
        return merged.result
    }

    // ---- Firefox for Android ------------------------------------------------

    private suspend fun writeFirefox(
        target: BrowserPlace.Gecko,
        places: SavedPlaces,
        sameEngine: Boolean,
        nowMillis: Long
    ): PlacesOutcome {
        val failed = PlacesOutcome(historyFailed = places.pages != null, bookmarksFailed = places.bookmarks != null)
        val pages = places.pages.orEmpty()
        val tree = places.bookmarks ?: BookmarkTree.EMPTY
        if (pages.isEmpty() && tree.isEmpty) {
            return PlacesOutcome(places.pages?.let { HistoryWriteResult(0, 0) }, places.bookmarks?.let { BookmarkWriteResult(0, 0) })
        }
        val file = files.pull(target.profile.placesDb, "target_places.db")?.takeIf(GeckoPlacesStore::canUse) ?: return failed
        val (history, marks) = GeckoPlacesStore.merge(file, pages, tree, sameEngine, nowMillis)
        if (history.visits + (marks?.added ?: 0) > 0 && !files.push(file, target.profile.placesDb, target.packageName)) {
            return failed
        }
        return PlacesOutcome(
            history = history.takeIf { places.pages != null },
            bookmarks = marks.takeIf { places.bookmarks != null },
            bookmarksFailed = places.bookmarks != null && marks == null
        )
    }
}
