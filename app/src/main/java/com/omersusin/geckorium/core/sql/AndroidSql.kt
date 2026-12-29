package com.omersusin.geckorium.core.sql

import android.database.sqlite.SQLiteDatabase
import java.io.File
import android.content.ContentValues as AndroidValues
import android.database.Cursor as AndroidCursor

/** Android's own SQLite behind the small interface that the shared module uses. */
object AndroidSql : SqlDriver {
    /**
     * Without NO_LOCALIZED_COLLATORS Android adds its own table
     * (android_metadata) to the browser's file.
     */
    override fun open(file: File, mode: Int): SqlDb = AndroidDb(
        SQLiteDatabase.openDatabase(file.absolutePath, null, mode or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    )
}

private class AndroidDb(private val db: SQLiteDatabase) : SqlDb {
    override var version: Int
        get() = db.version
        set(value) { db.version = value }

    override fun rawQuery(sql: String, args: Array<String>?): Cursor = Rows(db.rawQuery(sql, args))
    override fun execSQL(sql: String) = db.execSQL(sql)
    override fun execSQL(sql: String, args: Array<out Any?>) = db.execSQL(sql, args)

    override fun compileStatement(sql: String): Statement = object : Statement {
        private val statement = db.compileStatement(sql)
        override fun bindLong(index: Int, value: Long) = statement.bindLong(index, value)
        override fun bindString(index: Int, value: String) = statement.bindString(index, value)
        override fun simpleQueryForLong(): Long = statement.simpleQueryForLong()
        override fun close() = statement.close()
    }

    override fun insertOrThrow(table: String, nullColumn: String?, values: ContentValues): Long =
        db.insertOrThrow(table, nullColumn, values.toAndroid())

    override fun update(table: String, values: ContentValues, where: String?, args: Array<String>?): Int =
        if (values.size == 0) 0 else db.update(table, values.toAndroid(), where, args)

    override fun delete(table: String, where: String?, args: Array<String>?): Int = db.delete(table, where, args)
    override fun beginTransaction() = db.beginTransaction()
    override fun setTransactionSuccessful() = db.setTransactionSuccessful()
    override fun endTransaction() = db.endTransaction()
    override fun close() = db.close()

    private fun ContentValues.toAndroid() = AndroidValues().also { to ->
        for (name in keySet()) when (val value = get(name)) {
            null -> to.putNull(name)
            is Long -> to.put(name, value)
            is Double -> to.put(name, value)
            is ByteArray -> to.put(name, value)
            else -> to.put(name, value.toString())
        }
    }
}

private class Rows(private val c: AndroidCursor) : Cursor {
    override val count: Int get() = c.count
    override val columnNames: Array<String> = c.columnNames
    override fun moveToNext(): Boolean = c.moveToNext()
    override fun moveToFirst(): Boolean = c.moveToFirst()
    override fun getType(column: Int): Int = c.getType(column)
    override fun getString(column: Int): String? = c.getString(column)
    override fun getLong(column: Int): Long = c.getLong(column)
    override fun getDouble(column: Int): Double = c.getDouble(column)
    override fun getBlob(column: Int): ByteArray? = c.getBlob(column)
    override fun close() = c.close()
}
