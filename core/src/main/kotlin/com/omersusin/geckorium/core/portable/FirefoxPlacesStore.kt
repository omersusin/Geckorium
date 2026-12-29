package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.sql.ContentValues
import com.omersusin.geckorium.core.sql.SqlDb
import java.io.File

/**
 * places.sqlite of desktop Firefox and its forks. Works on a copy.
 *
 * Differences from the phone ([GeckoPlacesStore]): times are microseconds, the
 * counters have other names, and there is no is_local column. The TEMP triggers
 * that keep counters right exist only while the browser runs, so their work is
 * done here (toolkit/components/places/nsPlacesTriggers.h).
 */
object FirefoxPlacesStore {

    private const val MICROS = 1000L
    private const val MAX_DEPTH = 64
    private const val BOOKMARK = 1
    private const val FOLDER = 2
    private const val SYNC_NEW = 1

    private val ROOTS = mapOf(
        BookmarkRoot.BAR to "toolbar_____",
        BookmarkRoot.MENU to "menu________",
        BookmarkRoot.OTHER to "unfiled_____",
        BookmarkRoot.MOBILE to "mobile______"
    )

    fun canUse(file: File): Boolean = open(file, SqlDb.OPEN_READONLY).use { db ->
        columns(db, "moz_places").containsAll(listOf("url", "url_hash", "visit_count", "last_visit_date", "rev_host")) &&
            "guid" in columns(db, "moz_bookmarks")
    }

    fun readHistory(file: File): List<SavedPage> = open(file, SqlDb.OPEN_READONLY).use { db ->
        val visits = HashMap<Long, ArrayList<SavedVisit>>()
        db.rawQuery("SELECT place_id, visit_date, visit_type FROM moz_historyvisits ORDER BY visit_date", null).use { c ->
            while (c.moveToNext()) {
                val time = c.getLong(1) / MICROS
                if (time <= 0) continue
                visits.getOrPut(c.getLong(0)) { ArrayList() }.add(SavedVisit(time, GeckoVisits.kindOf(c.getInt(2)), c.getInt(2)))
            }
        }
        val pages = ArrayList<SavedPage>()
        db.rawQuery("SELECT id, url, title FROM moz_places WHERE hidden = 0", null).use { c ->
            while (c.moveToNext()) {
                val url = c.getString(1)?.takeIf(::isPortablePage) ?: continue
                pages.add(SavedPage(url, c.getString(2).orEmpty(), visits[c.getLong(0)] ?: continue))
            }
        }
        pages
    }

    fun readBookmarks(file: File): BookmarkTree = open(file, SqlDb.OPEN_READONLY).use { db ->
        class Row(val id: Long, val folder: Boolean, val title: String, val url: String, val added: Long)

        val children = HashMap<Long, ArrayList<Row>>()
        val rootIds = HashMap<String, Long>()
        db.rawQuery(
            "SELECT b.id, b.parent, b.type, COALESCE(b.title, p.title, ''), COALESCE(p.url, ''), b.dateAdded, b.guid " +
                "FROM moz_bookmarks b LEFT JOIN moz_places p ON p.id = b.fk ORDER BY b.parent, b.position",
            null
        ).use { c ->
            while (c.moveToNext()) {
                rootIds[c.getString(6).orEmpty()] = c.getLong(0)
                val type = c.getInt(2)
                if (type != BOOKMARK && type != FOLDER) continue
                children.getOrPut(c.getLong(1)) { ArrayList() }.add(
                    Row(c.getLong(0), type == FOLDER, c.requireString(3), c.requireString(4), c.getLong(5) / MICROS)
                )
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

        BookmarkTree(ROOTS.mapNotNull { (root, guid) ->
            rootIds[guid]?.let { nodes(it, 0) }?.takeIf { it.isNotEmpty() }?.let { root to it }
        }.toMap())
    }

    /** Null in the second place when the browser has no bookmark folders yet. */
    fun merge(
        file: File,
        pages: List<SavedPage>,
        bookmarks: BookmarkTree,
        sameEngine: Boolean,
        nowMillis: Long
    ): Pair<HistoryWriteResult, BookmarkWriteResult?> = open(file, SqlDb.OPEN_READWRITE).use { db ->
        db.write { Writer(db, nowMillis).use { it.addHistory(pages, sameEngine) to it.addBookmarks(bookmarks) } }
    }

    private class Writer(private val db: SqlDb, private val nowMillis: Long) : AutoCloseable {
        private val places = Table(db, "moz_places")
        private val visits = Table(db, "moz_historyvisits")
        private val marks = Table(db, "moz_bookmarks")
        private val origins = Table(db, "moz_origins")
        private val placeIds = Lookup(db, places.name, "url_hash = ? AND url = ?")
        private val originIds = if (origins.exists) Lookup(db, origins.name, "host = ? AND prefix = ?") else null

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
                val id = if (known < 0) insertPage(page.url, page.title) else known
                for (visit in fresh) visits.insert(ContentValues().apply {
                    put("from_visit", 0)
                    put("place_id", id)
                    put("visit_date", visit.timeMillis * MICROS)
                    put("visit_type", GeckoVisits.typeOf(visit, sameEngine))
                    put("session", 0)
                    put("source", 0)
                })
                val counted = fresh.count { GeckoVisits.typeOf(it, sameEngine) !in GeckoVisits.NOT_COUNTED }
                db.execSQL(
                    "UPDATE moz_places SET visit_count = visit_count + ?, typed = MAX(typed, ?), " +
                        "last_visit_date = MAX(COALESCE(last_visit_date, 0), ?), frecency = MAX(frecency, ?), " +
                        "title = CASE WHEN COALESCE(title, '') = '' THEN ? ELSE title END WHERE id = ?",
                    arrayOf<Any?>(
                        counted, if (fresh.any { it.kind == VisitKind.TYPED }) 1 else 0, fresh.maxOf { it.timeMillis } * MICROS,
                        PlacesFormat.frecency(fresh, counted, false, nowMillis), page.title, id
                    )
                )
                recalculate(id)
                pageCount++
                visitCount += fresh.size
            }
            return HistoryWriteResult(pageCount, visitCount)
        }

        fun addBookmarks(tree: BookmarkTree): BookmarkWriteResult? {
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
                        if (c.getInt(1) == FOLDER) folders.getOrPut(c.requireString(2)) { c.getLong(0) }
                        else urls.add(c.requireString(3))
                        position = c.getLong(4) + 1
                    }
                }
                val before = position
                for (node in nodes) when (node) {
                    is SavedBookmark ->
                        if (urls.add(node.url)) {
                            val place = find(node.url).takeIf { it >= 0 } ?: insertPage(node.url, node.title)
                            insertNode(parent, position++, node, place)
                            db.execSQL(
                                "UPDATE moz_places SET foreign_count = foreign_count + 1, frecency = MAX(frecency, 140) WHERE id = ?",
                                arrayOf(place)
                            )
                            added++
                        } else {
                            alreadyThere++
                        }
                    is BookmarkFolder ->
                        addTo(folders.getOrPut(node.title) { insertNode(parent, position++, node, null) }, node.children, depth + 1)
                }
                if (position != before) db.execSQL(
                    "UPDATE moz_bookmarks SET lastModified = ?, syncChangeCounter = syncChangeCounter + 1 WHERE id = ?",
                    arrayOf(nowMillis * MICROS, parent)
                )
            }

            for ((root, nodes) in tree.roots) {
                val id = Lookup(db, marks.name, "guid = ?").use { it.find(ROOTS.getValue(root)) }
                if (id < 0) return null
                addTo(id, nodes, 0)
            }
            return BookmarkWriteResult(added, alreadyThere)
        }

        private fun find(url: String): Long = placeIds.find(PlacesFormat.urlHash(url), url)

        private fun insertPage(url: String, title: String): Long {
            val origin = PlacesFormat.originOf(url)
            val host = origin.host.substringBefore(':')
            return places.insert(ContentValues().apply {
                put("url", url)
                put("title", title)
                put("rev_host", if (host.isEmpty()) "" else host.reversed() + ".")
                put("url_hash", PlacesFormat.urlHash(url))
                put("guid", PlacesFormat.newGuid())
                put("frecency", 0)
                originId(origin)?.let { put("origin_id", it) }
            }).also(::recalculate)
        }

        /** Firefox ranks the page itself in the background when this is set. */
        private fun recalculate(id: Long) {
            for (column in listOf("recalc_frecency", "recalc_alt_frecency")) {
                if (column in places.columns) db.execSQL("UPDATE moz_places SET $column = 1 WHERE id = ?", arrayOf(id))
            }
        }

        private fun originId(origin: PlacesFormat.Origin): Long? {
            val ids = originIds ?: return null
            val known = ids.find(origin.host, origin.prefix)
            return if (known >= 0) known else origins.insert(ContentValues().apply {
                put("prefix", origin.prefix)
                put("host", origin.host)
                put("frecency", 1)
                put("recalc_frecency", 1)
                put("recalc_alt_frecency", 1)
            })
        }

        private fun insertNode(parent: Long, position: Long, node: BookmarkNode, place: Long?): Long =
            marks.insert(ContentValues().apply {
                put("type", if (place == null) FOLDER else BOOKMARK)
                if (place != null) put("fk", place)
                put("parent", parent)
                put("position", position)
                put("title", node.title)
                put("dateAdded", (node.addedMillis.takeIf { it > 0 } ?: nowMillis) * MICROS)
                put("lastModified", nowMillis * MICROS)
                put("guid", PlacesFormat.newGuid())
                put("syncStatus", SYNC_NEW)
                put("syncChangeCounter", 1)
            })

        private fun visitTimes(place: Long): Set<Long> =
            db.rawQuery("SELECT visit_date FROM moz_historyvisits WHERE place_id = ?", arrayOf(place.toString())).use { c ->
                val times = HashSet<Long>()
                while (c.moveToNext()) times.add(c.getLong(0) / MICROS)
                times
            }

        override fun close() {
            placeIds.close()
            originIds?.close()
        }
    }
}
