package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Corrects the history after tabs were opened one by one. Each opened page
 * left a visit of "now". When the moved history knows the page, that visit goes
 * away. Otherwise it gets the time when the tab was really used.
 */
object TabVisits {

    /** Returns the number of pages that got their date back. */
    fun repairChromium(file: File, tabs: List<PortableTab>, sinceMillis: Long): Int = repair(
        file, tabs, Names("urls", "visits", "url", "visit_time", "visit_count", "last_visit_time"),
        ChromiumTime.fromMillis(sinceMillis), ChromiumTime::fromMillis
    )

    /** Android Places keeps milliseconds, desktop Places microseconds. */
    fun repairFirefox(file: File, tabs: List<PortableTab>, sinceMillis: Long): Int {
        val android = open(file, SQLiteDatabase.OPEN_READONLY).use { "visit_count_local" in columns(it, "moz_places") }
        val names = if (android) {
            Names("moz_places", "moz_historyvisits", "place_id", "visit_date", "visit_count_local", "last_visit_date_local")
        } else {
            Names("moz_places", "moz_historyvisits", "place_id", "visit_date", "visit_count", "last_visit_date")
        }
        val factor = if (android) 1L else 1_000L
        return repair(file, tabs, names, sinceMillis * factor) { it * factor }
    }

    private class Names(
        val pages: String, val visits: String, val page: String,
        val time: String, val count: String, val last: String
    )

    private fun repair(file: File, tabs: List<PortableTab>, names: Names, since: Long, time: (Long) -> Long): Int =
        open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
            if (names.time !in columns(db, names.visits)) return 0
            db.write { tabs.count { it.lastAccessMillis > 0 && repair(db, names, it.url, since, time(it.lastAccessMillis)) } }
        }

    private fun repair(db: SQLiteDatabase, n: Names, url: String, since: Long, wanted: Long): Boolean {
        val page = db.rawQuery("SELECT id FROM ${n.pages} WHERE url = ? LIMIT 1", arrayOf(url))
            .use { if (it.moveToFirst()) it.getLong(0) else return false }
        val added = db.rawQuery(
            "SELECT id FROM ${n.visits} WHERE ${n.page} = $page AND ${n.time} >= $since ORDER BY id", null
        ).use { c -> List(c.count) { c.moveToNext(); c.getLong(0) } }
        if (added.isEmpty()) return false
        val known = db.rawQuery(
            "SELECT 1 FROM ${n.visits} WHERE ${n.page} = $page AND ${n.time} < $since LIMIT 1", null
        ).use { it.moveToFirst() }
        val surplus = if (known) added else {
            db.update(n.visits, ContentValues().apply { put(n.time, wanted) }, "id = ${added.first()}", null)
            added.drop(1)
        }
        if (surplus.isNotEmpty()) db.delete(n.visits, "id IN (${surplus.joinToString()})", null)
        db.execSQL(
            "UPDATE ${n.pages} SET " +
                "${n.count} = (SELECT COUNT(*) FROM ${n.visits} WHERE ${n.page} = $page), " +
                "${n.last} = COALESCE((SELECT MAX(${n.time}) FROM ${n.visits} WHERE ${n.page} = $page), 0) " +
                "WHERE id = $page"
        )
        return true
    }
}
