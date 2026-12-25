package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.Cursor
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import org.json.JSONException
import org.json.JSONObject
import java.io.File

/**
 * What add-ons of a Gecko browser have saved with the storage API of browser
 * extensions: storage.local is an IndexedDB file for each add-on, storage.sync
 * is one table for all of them.
 */
object GeckoAddonStorage {

    const val SYNC_FILE = "storage-sync-v2.sqlite"
    private const val SYNC_TABLE = "storage_sync_data"

    /** Folders in storage/default that belong to an add-on. The one with its settings comes first. */
    fun folders(names: List<String>, uuid: String): List<String> = names
        .filter { it == "moz-extension+++$uuid" || it.startsWith("moz-extension+++$uuid^") }
        .sortedByDescending { "^userContextId" in it }

    /**
     * Values of storage.local from one .sqlite file of an "idb" folder. Null when
     * the file belongs to another database of the add-on, for example a cache.
     */
    fun local(file: File): Map<String, Any?>? = open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
        val store = db.rawQuery("SELECT id FROM object_store WHERE name = 'storage-local-data'", null)
            .use { if (it.moveToFirst()) it.getLong(0) else null } ?: return null
        val values = LinkedHashMap<String, Any?>()
        db.rawQuery("SELECT key, data FROM object_data WHERE object_store_id = $store", null).use { c ->
            while (c.moveToNext()) {
                val key = key(c.getBlob(0) ?: continue) ?: continue
                // Values above one megabyte are in a file beside the database. The column is a number then.
                if (c.getType(1) != Cursor.FIELD_TYPE_BLOB) continue
                try {
                    values[key] = StructuredClone.decode(c.getBlob(1))
                } catch (_: Exception) {
                    continue
                }
            }
        }
        values
    }

    /** Profiles from before 2019 keep the same values as text. */
    fun legacy(json: String?): Map<String, Any?> = try {
        val values = JSONObject(json.orEmpty().ifBlank { "{}" })
        values.keys().asSequence().associateWith { name -> values.get(name).takeIf { it != JSONObject.NULL } }
    } catch (_: JSONException) {
        emptyMap()
    }

    /** The form in which Chromium keeps one value of an extension. */
    fun json(value: Any?): String = when (value) {
        null -> "null"
        is String -> JSONObject.quote(value)
        is Number -> JSONObject.numberToString(value)
        is Map<*, *>, is List<*> -> JSONObject.wrap(value).toString()
        else -> value.toString()
    }

    /**
     * IndexedDB writes a type byte and then the text with every byte moved by
     * one, so that a zero can end it (dom/indexedDB/Key.cpp).
     */
    internal fun key(raw: ByteArray): String? {
        if (raw.isEmpty() || (raw[0].toInt() and 0xFF) != KEY_IS_TEXT) return null
        // Zeros at the end of a key are cut off in the file.
        fun at(i: Int) = if (i < raw.size) raw[i].toInt() and 0xFF else 0
        val text = StringBuilder(raw.size)
        var i = 1
        while (at(i) != 0) {
            val b = at(i)
            when {
                b < 0x80 -> text.append((b - 1).toChar()).also { i += 1 }
                b < 0xC0 -> text.append((((b shl 8) or at(i + 1)) - 0x8000 + 0x7F).toChar()).also { i += 2 }
                else -> text.append((((b shl 16) or (at(i + 1) shl 8) or at(i + 2)) shr 6).toChar()).also { i += 3 }
            }
        }
        return text.toString()
    }

    private const val KEY_IS_TEXT = 0x30

    /** Takes over the storage.sync rows of these add-ons. Returns how many there were. */
    fun mergeSync(source: File, target: File, ids: Set<String>): Int = open(source, SQLiteDatabase.OPEN_READONLY).use { from ->
        open(target, SQLiteDatabase.OPEN_READWRITE).use { to ->
            val table = Table(to, SYNC_TABLE)
            if (!table.exists || columns(from, SYNC_TABLE).isEmpty()) return 0
            to.write {
                var moved = 0
                from.rawQuery("SELECT * FROM $SYNC_TABLE", null).use { c ->
                    while (c.moveToNext()) {
                        val id = c.text("ext_id") ?: continue
                        if (id !in ids) continue
                        val row = ContentValues().also { DatabaseUtils.cursorRowToContentValues(c, it) }
                        to.delete(SYNC_TABLE, "ext_id = ?", arrayOf(id))
                        table.insert(row)
                        moved++
                    }
                }
                moved
            }
        }
    }
}
