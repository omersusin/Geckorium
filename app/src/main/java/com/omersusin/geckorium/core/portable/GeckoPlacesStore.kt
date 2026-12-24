package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * files/places.sqlite of Firefox for Android and its forks. Works on a copy.
 *
 * The browser keeps counters, origins and bookmark references up to date with
 * TEMP triggers. Those exist only while the browser runs, so this class does
 * their work itself. Rules: components/places in mozilla/application-services.
 */
object GeckoPlacesStore {

    private const val LINK = 1
    private const val TYPED = 2
    private const val BOOKMARK = 3

    /** Frames, redirects and downloads: Firefox never lists them. */
    private val HIDDEN = setOf(0, 4, 5, 6, 7, 8)

    /** EXCLUDED_VISIT_TYPES: these do not count as a visit. */
    private val NOT_COUNTED = setOf(0, 4, 7, 8, 9)

    private const val TYPE_BOOKMARK = 1
    private const val TYPE_FOLDER = 2
    private const val SYNC_NEW = 1
    private const val MAX_DEPTH = 64

    /** The year 5138 in milliseconds. */
    private const val FAR_FUTURE = 100_000_000_000_000L

    private val TIME_COLUMNS = listOf(
        "moz_historyvisits" to "visit_date",
        "moz_places" to "last_visit_date_local",
        "moz_bookmarks" to "dateAdded",
        "moz_bookmarks" to "lastModified"
    )

    private val ROOT_GUIDS = mapOf(
        BookmarkRoot.BAR to "toolbar_____",
        BookmarkRoot.MENU to "menu________",
        BookmarkRoot.OTHER to "unfiled_____",
        BookmarkRoot.MOBILE to "mobile______"
    )

    /** True for the database of Firefox for Android. Desktop Firefox has other columns. */
    fun canUse(file: File): Boolean = open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
        columns(db, "moz_places").containsAll(listOf("url", "url_hash", "visit_count_local")) &&
            "is_local" in columns(db, "moz_historyvisits") && "guid" in columns(db, "moz_bookmarks")
    }

    fun readHistory(file: File): List<SavedPage> = open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
        val visits = HashMap<Long, ArrayList<SavedVisit>>()
        db.rawQuery("SELECT place_id, visit_date, visit_type FROM moz_historyvisits ORDER BY visit_date", null).use { c ->
            while (c.moveToNext()) {
                val time = c.getLong(1)
                if (time <= 0) continue
                val type = c.getInt(2)
                visits.getOrPut(c.getLong(0)) { ArrayList() }.add(SavedVisit(time, kindOf(type), type))
            }
        }
        val pages = ArrayList<SavedPage>()
        db.rawQuery("SELECT id, url, title FROM moz_places WHERE hidden = 0", null).use { c ->
            while (c.moveToNext()) {
                val url = c.getString(1)?.takeIf(::isPortablePage) ?: continue
                val known = visits[c.getLong(0)] ?: continue
                pages.add(SavedPage(url, c.getString(2).orEmpty(), known))
            }
        }
        pages
    }

    fun readBookmarks(file: File): BookmarkTree = open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
        class Row(val id: Long, val folder: Boolean, val title: String, val url: String, val added: Long)

        val children = HashMap<Long, ArrayList<Row>>()
        val rootIds = HashMap<String, Long>()
        db.rawQuery(
            "SELECT b.id, b.parent, b.type, COALESCE(b.title, p.title, ''), COALESCE(p.url, ''), b.dateAdded, b.guid " +
                "FROM moz_bookmarks b LEFT JOIN moz_places p ON p.id = b.fk ORDER BY b.parent, b.position",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rootIds[c.getString(6)] = c.getLong(0)
                val type = c.getInt(2)
                if (type != TYPE_BOOKMARK && type != TYPE_FOLDER) continue
                children.getOrPut(c.getLong(1)) { ArrayList() }
                    .add(Row(c.getLong(0), type == TYPE_FOLDER, c.getString(3), c.getString(4), c.getLong(5)))
            }
        }

        fun nodes(parent: Long, depth: Int): List<BookmarkNode> =
            if (depth > MAX_DEPTH) emptyList() else children[parent].orEmpty().mapNotNull { row ->
                when {
                    row.folder -> BookmarkFolder(row.title, nodes(row.id, depth + 1), row.added)
                    isPortableBookmark(row.url) -> SavedBookmark(row.title, row.url, row.added)
                    else -> null
                }
            }

        BookmarkTree(
            ROOT_GUIDS.mapNotNull { (root, guid) ->
                rootIds[guid]?.let { id -> nodes(id, 0) }?.takeIf { it.isNotEmpty() }?.let { root to it }
            }.toMap()
        )
    }

    /** Null in the second place when the browser has no bookmark folders yet. */
    fun merge(
        file: File,
        pages: List<SavedPage>,
        bookmarks: BookmarkTree,
        sameEngine: Boolean,
        nowMillis: Long
    ): Pair<HistoryWriteResult, BookmarkWriteResult?> = open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
        db.write {
            Writer(db, nowMillis).use { writer ->
                writer.repairOldImports()
                val history = writer.addHistory(pages, sameEngine)
                val marks = writer.addBookmarks(bookmarks)
                writer.refreshOrigins()
                history to marks
            }
        }
    }

    private class Writer(private val db: SQLiteDatabase, private val nowMillis: Long) : AutoCloseable {
        private val places = Table(db, "moz_places")
        private val visits = Table(db, "moz_historyvisits")
        private val marks = Table(db, "moz_bookmarks")
        private val origins = Table(db, "moz_origins")
        private val stale = Table(db, "moz_places_stale_frecencies")
        private val placeIds = Lookup(db, places.name, "url_hash = ? AND url = ?")
        private val originIds = if (origins.exists) Lookup(db, origins.name, "host = ? AND prefix = ?") else null
        private val touchedOrigins = HashSet<Long>()

        fun addHistory(pages: List<SavedPage>, sameEngine: Boolean): HistoryWriteResult {
            var pageCount = 0
            var visitCount = 0
            for (page in pages) {
                val moving = if (sameEngine) page.visits else page.visits.filter { it.kind != VisitKind.HIDDEN }
                if (moving.isEmpty()) continue
                val known = find(page.url)
                val present = if (known < 0) emptySet() else visitTimes(known)
                val fresh = moving.filter { it.timeMillis !in present }.distinctBy { it.timeMillis }
                if (fresh.isEmpty()) continue
                val id = if (known < 0) insertPage(page.url, page.title, fresh, sameEngine) else known.also {
                    grow(it, page.title, fresh, sameEngine)
                }
                for (visit in fresh) {
                    visits.insert(ContentValues().apply {
                        put("place_id", id)
                        put("visit_date", visit.timeMillis)
                        put("visit_type", typeOf(visit, sameEngine))
                        put("is_local", 1)
                    })
                }
                pageCount++
                visitCount += fresh.size
            }
            return HistoryWriteResult(pageCount, visitCount)
        }

        fun addBookmarks(tree: BookmarkTree): BookmarkWriteResult? {
            if (tree.isEmpty) return BookmarkWriteResult(0, 0)
            var added = 0
            var alreadyThere = 0

            fun addTo(parent: Long, nodes: List<BookmarkNode>, depth: Int) {
                if (depth > MAX_DEPTH) return
                val urls = HashSet<String>()
                val folders = HashMap<String, Long>()
                var position = 0L
                db.rawQuery(
                    "SELECT b.id, b.type, COALESCE(b.title, ''), COALESCE(p.url, ''), b.position FROM moz_bookmarks b " +
                        "LEFT JOIN moz_places p ON p.id = b.fk WHERE b.parent = ? ORDER BY b.position",
                    arrayOf(parent.toString())
                ).use { c ->
                    while (c.moveToNext()) {
                        if (c.getInt(1) == TYPE_FOLDER) folders.getOrPut(c.getString(2)) { c.getLong(0) }
                        else urls.add(c.getString(3))
                        position = c.getLong(4) + 1
                    }
                }
                val before = position
                for (node in nodes) {
                    when (node) {
                        is SavedBookmark ->
                            if (urls.add(node.url)) {
                                val place = find(node.url).takeIf { it >= 0 } ?: insertPage(node.url, node.title, emptyList(), false)
                                insertNode(parent, position++, node, place)
                                // Firefox refuses to delete the history of a page whose count is too low.
                                db.execSQL("UPDATE moz_places SET foreign_count = foreign_count + 1 WHERE id = ?", arrayOf(place))
                                added++
                            } else {
                                alreadyThere++
                            }
                        is BookmarkFolder -> {
                            val folder = folders.getOrPut(node.title) { insertNode(parent, position++, node, null) }
                            addTo(folder, node.children, depth + 1)
                        }
                    }
                }
                if (position != before) {
                    db.execSQL(
                        "UPDATE moz_bookmarks SET lastModified = ?, syncChangeCounter = syncChangeCounter + 1 WHERE id = ?",
                        arrayOf(nowMillis, parent)
                    )
                }
            }

            for ((root, nodes) in tree.roots) {
                val id = Lookup(db, marks.name, "guid = ?").use { it.find(ROOT_GUIDS.getValue(root)) }
                if (id < 0) return null
                addTo(id, nodes, 0)
            }
            return BookmarkWriteResult(added, alreadyThere)
        }

        /**
         * Older versions of Geckorium left rows that Firefox could not rank, and
         * bookmarked pages that it refused to delete. The next transfer heals them.
         */
        fun repairOldImports() {
            // Version 2.2.4 wrote microseconds into millisecond columns.
            for ((table, column) in TIME_COLUMNS) {
                db.execSQL("UPDATE $table SET $column = $column / 1000 WHERE $column > $FAR_FUTURE")
            }
            db.execSQL(
                "UPDATE moz_places SET foreign_count = (SELECT COUNT(*) FROM moz_bookmarks b WHERE b.fk = moz_places.id) " +
                    "WHERE foreign_count = 0 AND id IN (SELECT fk FROM moz_bookmarks WHERE fk IS NOT NULL)"
            )
            if (!origins.exists) return
            val orphans = ArrayList<Pair<Long, String>>()
            db.rawQuery("SELECT id, url FROM moz_places WHERE origin_id IS NULL", null).use { c ->
                while (c.moveToNext()) orphans.add(c.getLong(0) to c.getString(1))
            }
            for ((id, url) in orphans) {
                db.execSQL("UPDATE moz_places SET origin_id = ? WHERE id = ?", arrayOf(originOf(url), id))
            }
        }

        /** Sums of sums that Firefox uses to pick the site it completes in the address bar. */
        fun refreshOrigins() {
            if (touchedOrigins.isEmpty()) return
            for (chunk in touchedOrigins.chunked(500)) {
                db.execSQL(
                    "UPDATE moz_origins SET frecency = (SELECT COALESCE(SUM(MAX(p.frecency, 0)), 0) " +
                        "FROM moz_places p WHERE p.origin_id = moz_origins.id) WHERE id IN (${chunk.joinToString()})"
                )
            }
            if (!Table(db, "moz_meta").exists) return
            for ((key, sum) in listOf(
                "origin_frecency_count" to "COUNT(*)",
                "origin_frecency_sum" to "COALESCE(SUM(frecency), 0)",
                "origin_frecency_sum_of_squares" to "COALESCE(SUM(frecency * frecency), 0)"
            )) {
                db.execSQL("INSERT OR REPLACE INTO moz_meta (key, value) SELECT '$key', $sum FROM moz_origins WHERE frecency > 0")
            }
        }

        private fun find(url: String): Long = placeIds.find(PlacesFormat.urlHash(url), url)

        private fun insertPage(url: String, title: String, fresh: List<SavedVisit>, sameEngine: Boolean): Long {
            val counted = fresh.count { typeOf(it, sameEngine) !in NOT_COUNTED }
            val origin = originOf(url)
            return places.insert(ContentValues().apply {
                put("url", url)
                put("title", title)
                put("url_hash", PlacesFormat.urlHash(url))
                put("guid", PlacesFormat.newGuid())
                put("visit_count_local", counted)
                put("last_visit_date_local", fresh.maxOfOrNull { it.timeMillis } ?: 0L)
                put("typed", fresh.count { it.kind == VisitKind.TYPED })
                put("frecency", PlacesFormat.frecency(fresh, counted, fresh.isEmpty(), nowMillis))
                put("hidden", 0)
                put("sync_status", SYNC_NEW)
                put("sync_change_counter", 1)
                if (origin != null) put("origin_id", origin)
            })
        }

        private fun grow(id: Long, title: String, fresh: List<SavedVisit>, sameEngine: Boolean) {
            db.execSQL(
                "UPDATE moz_places SET visit_count_local = visit_count_local + ?, typed = typed + ?, " +
                    "last_visit_date_local = MAX(last_visit_date_local, ?), sync_change_counter = sync_change_counter + 1, " +
                    "title = CASE WHEN COALESCE(title, '') = '' THEN ? ELSE title END WHERE id = ?",
                arrayOf<Any>(
                    fresh.count { typeOf(it, sameEngine) !in NOT_COUNTED },
                    fresh.count { it.kind == VisitKind.TYPED },
                    fresh.maxOf { it.timeMillis },
                    title,
                    id
                )
            )
            // The browser recalculates the rank of these pages itself.
            if (stale.exists) {
                db.execSQL("INSERT OR IGNORE INTO moz_places_stale_frecencies (place_id, stale_at) VALUES (?, ?)", arrayOf(id, nowMillis))
            }
        }

        private fun originOf(url: String): Long? {
            val ids = originIds ?: return null
            val origin = PlacesFormat.originOf(url)
            var id = ids.find(origin.host, origin.prefix)
            if (id < 0) {
                id = origins.insert(ContentValues().apply {
                    put("prefix", origin.prefix)
                    put("host", origin.host)
                    put("rev_host", origin.reversedHost)
                    put("frecency", 0)
                })
            }
            touchedOrigins.add(id)
            return id
        }

        private fun insertNode(parent: Long, position: Long, node: BookmarkNode, place: Long?): Long =
            marks.insert(ContentValues().apply {
                put("type", if (place == null) TYPE_FOLDER else TYPE_BOOKMARK)
                if (place != null) put("fk", place)
                put("parent", parent)
                put("position", position)
                put("title", node.title)
                put("dateAdded", node.addedMillis.takeIf { it > 0 } ?: nowMillis)
                put("lastModified", nowMillis)
                put("guid", PlacesFormat.newGuid())
                put("syncStatus", SYNC_NEW)
                put("syncChangeCounter", 1)
            })

        private fun visitTimes(place: Long): Set<Long> =
            db.rawQuery("SELECT visit_date FROM moz_historyvisits WHERE place_id = ?", arrayOf(place.toString())).use { c ->
                val times = HashSet<Long>()
                while (c.moveToNext()) times.add(c.getLong(0))
                times
            }

        override fun close() {
            placeIds.close()
            originIds?.close()
        }
    }

    private fun kindOf(type: Int): VisitKind = when (type) {
        in HIDDEN -> VisitKind.HIDDEN
        TYPED -> VisitKind.TYPED
        BOOKMARK -> VisitKind.BOOKMARK
        else -> VisitKind.LINK
    }

    private fun typeOf(visit: SavedVisit, sameEngine: Boolean): Int = when {
        sameEngine -> visit.raw
        visit.kind == VisitKind.TYPED -> TYPED
        visit.kind == VisitKind.BOOKMARK -> BOOKMARK
        else -> LINK
    }
}
