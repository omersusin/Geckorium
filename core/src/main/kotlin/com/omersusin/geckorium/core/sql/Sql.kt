package com.omersusin.geckorium.core.sql

import java.io.Closeable
import java.io.File

/*
 * The few database calls that Geckorium needs. The names are the names of
 * Android's SQLite classes, so code and examples for Android work here too.
 *
 * Android: AndroidSql (app). PC and tests: JdbcSql (this package).
 */

/** Values for one row, by column name. */
class ContentValues() {
    private val map = LinkedHashMap<String, Any?>()

    constructor(other: ContentValues) : this() {
        map.putAll(other.map)
    }

    val size: Int get() = map.size

    fun put(column: String, value: String?) { map[column] = value }
    fun put(column: String, value: Int) { map[column] = value.toLong() }
    fun put(column: String, value: Long) { map[column] = value }
    fun put(column: String, value: Double) { map[column] = value }
    fun put(column: String, value: ByteArray?) { map[column] = value }
    fun putNull(column: String) { map[column] = null }
    fun putAll(other: ContentValues) { map.putAll(other.map) }
    fun remove(column: String) { map.remove(column) }
    fun keySet(): Set<String> = map.keys.toSet()
    fun containsKey(column: String): Boolean = map.containsKey(column)
    operator fun get(column: String): Any? = map[column]
}

/** The result of a query. Starts before the first row. */
interface Cursor : Closeable {
    val count: Int
    val columnNames: Array<String>
    fun moveToNext(): Boolean
    fun moveToFirst(): Boolean
    fun getType(column: Int): Int
    fun getString(column: Int): String?

    /** For columns that cannot be NULL. */
    fun requireString(column: Int): String = checkNotNull(getString(column)) { "Column ${columnNames[column]} is NULL" }
    fun getLong(column: Int): Long
    fun getInt(column: Int): Int = getLong(column).toInt()
    fun getDouble(column: Int): Double
    fun getBlob(column: Int): ByteArray?
    fun isNull(column: Int): Boolean = getType(column) == FIELD_TYPE_NULL

    fun getColumnIndex(name: String): Int = columnNames.indexOfFirst { it.equals(name, ignoreCase = true) }
    fun getColumnIndexOrThrow(name: String): Int =
        getColumnIndex(name).also { require(it >= 0) { "No column $name" } }

    /** Every column of the current row. */
    fun copyRowTo(values: ContentValues) {
        columnNames.forEachIndexed { i, name ->
            when (getType(i)) {
                FIELD_TYPE_NULL -> values.putNull(name)
                FIELD_TYPE_INTEGER -> values.put(name, getLong(i))
                FIELD_TYPE_FLOAT -> values.put(name, getDouble(i))
                FIELD_TYPE_BLOB -> values.put(name, getBlob(i))
                else -> values.put(name, getString(i))
            }
        }
    }

    companion object {
        const val FIELD_TYPE_NULL = 0
        const val FIELD_TYPE_INTEGER = 1
        const val FIELD_TYPE_FLOAT = 2
        const val FIELD_TYPE_STRING = 3
        const val FIELD_TYPE_BLOB = 4
    }
}

/** A prepared "SELECT one number". */
interface Statement : Closeable {
    fun bindLong(index: Int, value: Long)
    fun bindString(index: Int, value: String)
    fun simpleQueryForLong(): Long
}

interface SqlDb : Closeable {
    /** PRAGMA user_version */
    var version: Int
    fun rawQuery(sql: String, args: Array<String>?): Cursor
    fun execSQL(sql: String)
    fun execSQL(sql: String, args: Array<out Any?>)
    fun compileStatement(sql: String): Statement
    fun insertOrThrow(table: String, nullColumn: String?, values: ContentValues): Long
    fun update(table: String, values: ContentValues, where: String?, args: Array<String>?): Int
    fun delete(table: String, where: String?, args: Array<String>?): Int
    fun beginTransaction()
    fun setTransactionSuccessful()
    fun endTransaction()

    companion object {
        const val OPEN_READWRITE = 0
        const val OPEN_READONLY = 1
        const val CREATE_IF_NECESSARY = 0x10000000
    }
}

fun interface SqlDriver {
    fun open(file: File, mode: Int): SqlDb
}

/** Each app sets the driver once when it starts. */
object Sql {
    @Volatile
    var driver: SqlDriver = JdbcSql
}
