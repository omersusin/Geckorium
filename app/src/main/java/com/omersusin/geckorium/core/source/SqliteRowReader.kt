package com.omersusin.geckorium.core.source

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase

/**
 * Read-only, schema-tolerant access to a SQLite database copied into the
 * app's private cache. Production uses Android's SQLiteDatabase; unit tests
 * supply an in-memory fake so adapter parsers stay verifiable without a
 * device sqlite3 binary.
 */
internal interface SqliteRowReader {
    /**
     * Streams every column of [table] to [onRow] as a column-name map.
     * Returning false from [onRow] stops reading. Returns false when the file
     * cannot be opened or the table does not exist.
     */
    fun forEachRow(dbPath: String, table: String, onRow: (Map<String, Any?>) -> Boolean): Boolean
}

internal class AndroidSqliteRowReader : SqliteRowReader {

    override fun forEachRow(
        dbPath: String,
        table: String,
        onRow: (Map<String, Any?>) -> Boolean
    ): Boolean {
        if (!TABLE_NAME.matches(table)) return false
        var database: SQLiteDatabase? = null
        return try {
            val db = SQLiteDatabase.openDatabase(
                dbPath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
            database = db
            val exists = db.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
                arrayOf(table)
            ).use { it.moveToFirst() }
            if (!exists) {
                false
            } else {
                db.rawQuery("SELECT * FROM \"$table\"", null).use { cursor ->
                    val columnNames = Array(cursor.columnCount) { cursor.getColumnName(it) }
                    while (cursor.moveToNext()) {
                        val row = HashMap<String, Any?>(columnNames.size)
                        for (index in columnNames.indices) {
                            row[columnNames[index]] = when (cursor.getType(index)) {
                                Cursor.FIELD_TYPE_NULL -> null
                                Cursor.FIELD_TYPE_INTEGER -> cursor.getLong(index)
                                Cursor.FIELD_TYPE_FLOAT -> cursor.getDouble(index)
                                Cursor.FIELD_TYPE_BLOB -> cursor.getBlob(index)
                                else -> cursor.getString(index)
                            }
                        }
                        if (!onRow(row)) break
                    }
                }
                true
            }
        } catch (_: Exception) {
            false
        } finally {
            try {
                database?.close()
            } catch (_: Exception) {
            }
        }
    }

    private companion object {
        val TABLE_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")
    }
}
