package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Opens a copied browser database. Without NO_LOCALIZED_COLLATORS Android adds
 * its own table (android_metadata) to the browser's file.
 */
internal fun open(file: File, mode: Int): SQLiteDatabase = SQLiteDatabase.openDatabase(
    file.absolutePath, null, mode or SQLiteDatabase.NO_LOCALIZED_COLLATORS
)

internal fun columns(db: SQLiteDatabase, table: String): Set<String> =
    db.rawQuery("PRAGMA table_info($table)", null).use { c ->
        val names = LinkedHashSet<String>()
        while (c.moveToNext()) names.add(c.getString(c.getColumnIndexOrThrow("name")))
        names
    }

/** Gives every NOT NULL column without a default a neutral value. */
internal fun fillRequired(db: SQLiteDatabase, table: String, values: ContentValues) {
    db.rawQuery("PRAGMA table_info($table)", null).use { c ->
        while (c.moveToNext()) {
            val name = c.getString(c.getColumnIndexOrThrow("name"))
            val required = c.getInt(c.getColumnIndexOrThrow("notnull")) != 0
            val isKey = c.getInt(c.getColumnIndexOrThrow("pk")) != 0
            if (!required || isKey || values.containsKey(name) ||
                !c.isNull(c.getColumnIndexOrThrow("dflt_value"))
            ) {
                continue
            }
            val type = c.getString(c.getColumnIndexOrThrow("type")).uppercase()
            when {
                "INT" in type || "REAL" in type || "BOOL" in type || "NUM" in type -> values.put(name, 0)
                "BLOB" in type -> values.put(name, ByteArray(0))
                else -> values.put(name, "")
            }
        }
    }
}

internal fun Cursor.text(column: String): String? =
    getColumnIndex(column).let { if (it < 0 || isNull(it)) null else getString(it) }

internal fun Cursor.long(column: String): Long =
    getColumnIndex(column).let { if (it < 0 || isNull(it)) 0L else getLong(it) }

internal fun Cursor.blob(column: String): ByteArray? =
    getColumnIndex(column).let {
        when {
            it < 0 || isNull(it) -> null
            getType(it) == Cursor.FIELD_TYPE_STRING -> getString(it).toByteArray(Charsets.UTF_8)
            else -> getBlob(it)
        }
    }

internal fun userVersion(db: SQLiteDatabase): Int = try {
    db.version
} catch (_: Exception) {
    0
}

/** The "version" value of Chromium's meta table, 0 when it is missing. */
internal fun chromiumSchema(db: SQLiteDatabase): Int = try {
    db.rawQuery("SELECT value FROM meta WHERE key = 'version'", null).use { c ->
        if (c.moveToFirst()) c.getString(0)?.toIntOrNull() ?: 0 else 0
    }
} catch (_: Exception) {
    0
}
