package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.security.SecureRandom

/**
 * Text that a person typed into forms, offered again the next time. Firefox
 * keeps it in formhistory.sqlite, Chromium in the table "autofill" of Web Data.
 */
object FormEntries {

    const val GECKO_FILE = "formhistory.sqlite"
    private const val GECKO = "moz_formhistory"
    private const val CHROMIUM = "autofill"

    class Entry(val field: String, val text: String, val times: Long, val firstMillis: Long, val lastMillis: Long)

    fun read(file: File): List<Entry> = open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
        val gecko = columns(db, GECKO).isNotEmpty()
        if (!gecko && columns(db, CHROMIUM).isEmpty()) return emptyList()
        db.rawQuery("SELECT * FROM ${if (gecko) GECKO else CHROMIUM}", null).use { c ->
            val found = ArrayList<Entry>()
            while (c.moveToNext()) {
                found.add(
                    if (gecko) Entry(
                        c.text("fieldname").orEmpty(), c.text("value").orEmpty(), c.long("timesUsed"),
                        c.long("firstUsed") / 1000, c.long("lastUsed") / 1000
                    ) else Entry(
                        c.text("name").orEmpty(), c.text("value").orEmpty(), c.long("count"),
                        c.long("date_created") * 1000, c.long("date_last_used") * 1000
                    )
                )
            }
            found.filter { it.field.isNotBlank() && it.text.isNotBlank() }
        }
    }

    /** Adds what the target does not have and returns how many there were. */
    fun merge(file: File, entries: List<Entry>): Int {
        val known = read(file).mapTo(HashSet()) { it.field to it.text }
        val new = entries.filter { known.add(it.field to it.text) }
        if (new.isEmpty()) return 0
        return open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val gecko = Table(db, GECKO)
            val chromium = Table(db, CHROMIUM)
            if (!gecko.exists && !chromium.exists) return 0
            db.write { for (entry in new) if (gecko.exists) gecko.insert(geckoRow(entry)) else chromium.insert(chromiumRow(entry)) }
            new.size
        }
    }

    private fun geckoRow(entry: Entry) = ContentValues().apply {
        put("fieldname", entry.field)
        put("value", entry.text)
        put("timesUsed", entry.times.coerceAtLeast(1))
        put("firstUsed", entry.firstMillis * 1000)
        put("lastUsed", entry.lastMillis * 1000)
        put("guid", String(CharArray(16) { GUID[random.nextInt(GUID.length)] }))
    }

    private fun chromiumRow(entry: Entry) = ContentValues().apply {
        put("name", entry.field)
        put("value", entry.text)
        put("value_lower", entry.text.lowercase())
        put("date_created", entry.firstMillis / 1000)
        put("date_last_used", entry.lastMillis / 1000)
        put("count", entry.times.coerceAtLeast(1))
    }

    private val random = SecureRandom()
    private const val GUID = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
}
