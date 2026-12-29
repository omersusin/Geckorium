package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.sql.ContentValues
import com.omersusin.geckorium.core.sql.Cursor
import com.omersusin.geckorium.core.sql.Sql
import com.omersusin.geckorium.core.sql.SqlDb
import java.io.File

/** Opens a copied browser database. */
fun open(file: File, mode: Int): SqlDb = Sql.driver.open(file, mode)

fun columns(db: SqlDb, table: String): Set<String> =
    db.rawQuery("PRAGMA table_info($table)", null).use { c ->
        val names = LinkedHashSet<String>()
        while (c.moveToNext()) names.add(c.requireString(c.getColumnIndexOrThrow("name")))
        names
    }

/**
 * A table of a browser that Geckorium writes to. Browsers add and drop columns
 * between versions, so [insert] and [update] use only the columns that exist
 * and give every other required column a neutral value.
 */
class Table(private val db: SqlDb, val name: String) {

    val columns: Set<String>
    private val required = ContentValues()

    init {
        val names = LinkedHashSet<String>()
        db.rawQuery("PRAGMA table_info($name)", null).use { c ->
            while (c.moveToNext()) {
                val column = c.requireString(c.getColumnIndexOrThrow("name"))
                names.add(column)
                val needsValue = c.getInt(c.getColumnIndexOrThrow("notnull")) != 0 &&
                    c.getInt(c.getColumnIndexOrThrow("pk")) == 0 &&
                    c.isNull(c.getColumnIndexOrThrow("dflt_value"))
                if (!needsValue) continue
                val type = c.requireString(c.getColumnIndexOrThrow("type")).uppercase()
                when {
                    "INT" in type || "REAL" in type || "BOOL" in type || "NUM" in type -> required.put(column, 0)
                    "BLOB" in type -> required.put(column, ByteArray(0))
                    else -> required.put(column, "")
                }
            }
        }
        columns = names
    }

    val exists: Boolean get() = columns.isNotEmpty()

    fun insert(values: ContentValues): Long {
        val row = ContentValues(required)
        row.putAll(known(values))
        return db.insertOrThrow(name, null, row)
    }

    fun update(id: Long, values: ContentValues): Int =
        db.update(name, known(values), "rowid=?", arrayOf(id.toString()))

    private fun known(values: ContentValues) = ContentValues(values).apply {
        for (key in values.keySet()) if (key !in columns) remove(key)
    }
}

/** "SELECT one number" that runs thousands of times. Returns -1 when there is no row. */
class Lookup(db: SqlDb, table: String, where: String) : AutoCloseable {
    private val statement = db.compileStatement("SELECT COALESCE((SELECT id FROM $table WHERE $where LIMIT 1), -1)")

    fun find(vararg args: Any): Long {
        args.forEachIndexed { i, value ->
            if (value is Long) statement.bindLong(i + 1, value) else statement.bindString(i + 1, value.toString())
        }
        return statement.simpleQueryForLong()
    }

    override fun close() = statement.close()
}

/** All or nothing, then the file is checked. An exception means: do not use this copy. */
fun <T> SqlDb.write(block: () -> T): T {
    beginTransaction()
    val result = try {
        block().also { setTransactionSuccessful() }
    } finally {
        endTransaction()
    }
    rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
    val state = rawQuery("PRAGMA quick_check", null).use { if (it.moveToFirst()) it.getString(0) else null }
    check(state == "ok") { "The merged copy is damaged" }
    return result
}

fun Cursor.text(column: String): String? =
    getColumnIndex(column).let { if (it < 0 || isNull(it)) null else getString(it) }

fun Cursor.long(column: String): Long =
    getColumnIndex(column).let { if (it < 0 || isNull(it)) 0L else getLong(it) }

fun Cursor.blob(column: String): ByteArray? =
    getColumnIndex(column).let {
        when {
            it < 0 || isNull(it) -> null
            getType(it) == Cursor.FIELD_TYPE_STRING -> requireString(it).toByteArray(Charsets.UTF_8)
            else -> getBlob(it)
        }
    }

fun userVersion(db: SqlDb): Int = try {
    db.version
} catch (_: Exception) {
    0
}

/** The "version" value of Chromium's meta table, 0 when it is missing. */
fun chromiumSchema(db: SqlDb): Int = try {
    db.rawQuery("SELECT value FROM meta WHERE key = 'version'", null).use { c ->
        if (c.moveToFirst()) c.getString(0)?.toIntOrNull() ?: 0 else 0
    }
} catch (_: Exception) {
    0
}
