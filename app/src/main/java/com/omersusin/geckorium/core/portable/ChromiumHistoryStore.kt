package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** The "History" database of Chromium browsers. Works on a copy. */
object ChromiumHistoryStore {

    /** ui/base/page_transition_types.h */
    private const val CORE_MASK = 0xFF
    private const val LINK = 0
    private const val TYPED = 1
    private const val AUTO_BOOKMARK = 2
    private const val AUTO_SUBFRAME = 3
    private const val MANUAL_SUBFRAME = 4
    private const val KEYWORD_GENERATED = 10

    /** The history page lists only the last page of a redirect chain. */
    private const val CHAIN_END = 0x20000000
    private const val WHOLE_CHAIN = 0x30000000

    fun read(file: File): List<SavedPage> = open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
        if (!Table(db, "urls").exists) return emptyList()
        val visits = HashMap<Long, ArrayList<SavedVisit>>()
        db.rawQuery("SELECT url, visit_time, transition FROM visits ORDER BY visit_time", null).use { c ->
            while (c.moveToNext()) {
                val time = ChromiumTime.toMillis(c.getLong(1))
                if (time <= 0) continue
                val transition = c.getInt(2)
                visits.getOrPut(c.getLong(0)) { ArrayList() }.add(SavedVisit(time, kindOf(transition), transition))
            }
        }
        val pages = ArrayList<SavedPage>()
        db.rawQuery("SELECT id, url, title, visit_count, last_visit_time FROM urls WHERE hidden = 0", null).use { c ->
            while (c.moveToNext()) {
                val url = c.getString(1)?.takeIf(::isPortablePage) ?: continue
                val known = visits[c.getLong(0)] ?: listOfNotNull(
                    ChromiumTime.toMillis(c.getLong(4)).takeIf { it > 0 }?.let { SavedVisit(it, VisitKind.LINK, WHOLE_CHAIN) }
                )
                if (known.isNotEmpty()) pages.add(SavedPage(url, c.getString(2).orEmpty(), known, c.getInt(3)))
            }
        }
        pages
    }

    fun merge(file: File, pages: List<SavedPage>, sameEngine: Boolean): HistoryWriteResult =
        open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val urls = Table(db, "urls")
            val visits = Table(db, "visits")
            check(urls.exists && visits.exists) { "Not a History database" }
            var visitsAdded = 0
            var pagesTouched = 0
            Lookup(db, "urls", "url = ?").use { urlIds ->
                db.write {
                    repairOldImports(db)
                    for (page in pages) {
                        val moving = if (sameEngine) page.visits else page.visits.filter { it.kind != VisitKind.HIDDEN }
                        if (moving.isEmpty()) continue
                        val known = urlIds.find(page.url)
                        val present = if (known < 0) emptySet() else visitTimes(db, known)
                        val fresh = moving.filter { it.timeMillis !in present }.distinctBy { it.timeMillis }
                        if (fresh.isEmpty()) continue
                        val id = if (known < 0) urls.insert(newUrl(page)) else known.also { grow(db, it, page, fresh) }
                        for (visit in fresh) visits.insert(newVisit(id, visit, sameEngine))
                        visitsAdded += fresh.size
                        pagesTouched++
                    }
                }
            }
            HistoryWriteResult(pagesTouched, visitsAdded)
        }

    /** Version 2.2.4 read milliseconds as microseconds, so those visits sit in January 1970. */
    private fun repairOldImports(db: SQLiteDatabase) {
        val epoch = ChromiumTime.EPOCH_OFFSET_MICROS
        for ((table, column) in listOf("visits" to "visit_time", "urls" to "last_visit_time")) {
            db.execSQL(
                "UPDATE $table SET $column = $epoch + ($column - $epoch) * 1000 " +
                    "WHERE $column - $epoch BETWEEN 100000000000 AND 9999999999999"
            )
        }
    }

    private fun visitTimes(db: SQLiteDatabase, url: Long): Set<Long> =
        db.rawQuery("SELECT visit_time FROM visits WHERE url = ?", arrayOf(url.toString())).use { c ->
            val times = HashSet<Long>()
            while (c.moveToNext()) times.add(ChromiumTime.toMillis(c.getLong(0)))
            times
        }

    private fun newUrl(page: SavedPage) = ContentValues().apply {
        put("url", page.url)
        put("title", page.title)
        put("visit_count", maxOf(page.visitCount, page.visits.size))
        put("typed_count", page.visits.count { it.kind == VisitKind.TYPED })
        put("last_visit_time", ChromiumTime.fromMillis(page.visits.maxOf { it.timeMillis }))
        put("hidden", 0)
    }

    private fun grow(db: SQLiteDatabase, id: Long, page: SavedPage, fresh: List<SavedVisit>) = db.execSQL(
        "UPDATE urls SET visit_count = visit_count + ?, typed_count = typed_count + ?, " +
            "last_visit_time = MAX(last_visit_time, ?), " +
            "title = CASE WHEN COALESCE(title, '') = '' THEN ? ELSE title END WHERE id = ?",
        arrayOf<Any>(
            fresh.size,
            fresh.count { it.kind == VisitKind.TYPED },
            ChromiumTime.fromMillis(fresh.maxOf { it.timeMillis }),
            page.title,
            id
        )
    )

    private fun newVisit(url: Long, visit: SavedVisit, sameEngine: Boolean) = ContentValues().apply {
        put("url", url)
        put("visit_time", ChromiumTime.fromMillis(visit.timeMillis))
        put("from_visit", 0)
        put("transition", if (sameEngine) visit.raw else WHOLE_CHAIN or coreOf(visit.kind))
        put("segment_id", 0)
        put("visit_duration", 0)
    }

    private fun kindOf(transition: Int): VisitKind = when {
        transition and CHAIN_END == 0 -> VisitKind.HIDDEN
        else -> when (transition and CORE_MASK) {
            TYPED -> VisitKind.TYPED
            AUTO_BOOKMARK -> VisitKind.BOOKMARK
            AUTO_SUBFRAME, MANUAL_SUBFRAME, KEYWORD_GENERATED -> VisitKind.HIDDEN
            else -> VisitKind.LINK
        }
    }

    private fun coreOf(kind: VisitKind) = when (kind) {
        VisitKind.TYPED -> TYPED
        VisitKind.BOOKMARK -> AUTO_BOOKMARK
        else -> LINK
    }
}
