package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Small databases of Gecko browsers. All of them move in the same way: rows
 * that the target does not have are added, everything else stays.
 */
object GeckoSmallTables {

    /**
     * Permissions that the user gave or refused to a website for good.
     * permissions.sqlite in the profile. Add-ons bring their own.
     */
    fun addPermissions(source: File, target: File): Int = addRows(
        source, target, "moz_perms", listOf("origin", "type"),
        "expireType = 0 AND type NOT LIKE 'WebExtensions-%' AND origin NOT LIKE 'moz-extension:%'"
    )

    /** Shortcuts on the home screen of the browser. databases/top_sites. */
    fun addShortcuts(source: File, target: File): Int =
        addRows(source, target, "top_sites", listOf("url"), "is_default = 0")

    private fun addRows(source: File, target: File, table: String, same: List<String>, where: String = "1"): Int =
        open(source, SQLiteDatabase.OPEN_READONLY).use { from ->
            open(target, SQLiteDatabase.OPEN_READWRITE).use { to ->
                val rows = Table(to, table)
                if (!rows.exists || columns(from, table).isEmpty()) return 0
                val known = HashSet<List<String?>>()
                to.rawQuery("SELECT * FROM $table", null).use { c ->
                    while (c.moveToNext()) known.add(same.map { c.text(it) })
                }
                to.write {
                    var added = 0
                    from.rawQuery("SELECT * FROM $table WHERE $where", null).use { c ->
                        while (c.moveToNext()) {
                            if (!known.add(same.map { c.text(it) })) continue
                            val row = ContentValues().also { DatabaseUtils.cursorRowToContentValues(c, it) }
                            // The number of the row belongs to the old file.
                            row.remove("id")
                            rows.insert(row)
                            added++
                        }
                    }
                    added
                }
            }
        }
}
