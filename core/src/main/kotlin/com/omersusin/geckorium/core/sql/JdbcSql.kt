package com.omersusin.geckorium.core.sql

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.PreparedStatement
import java.sql.ResultSet
import java.util.Properties

/** SQLite on a PC and in tests. The app adds the library org.xerial:sqlite-jdbc. */
object JdbcSql : SqlDriver {
    override fun open(file: File, mode: Int): SqlDb {
        val readOnly = mode and SqlDb.OPEN_READONLY != 0
        check(file.isFile || mode and SqlDb.CREATE_IF_NECESSARY != 0) { "Database file is missing" }
        // Browser copies are private to this process, so a copy with a WAL can always be opened for writing.
        val settings = Properties().apply { if (readOnly) setProperty("open_mode", "1") }
        return JdbcDb(DriverManager.getConnection("jdbc:sqlite:${file.absolutePath}", settings))
    }
}

private class JdbcDb(private val connection: Connection) : SqlDb {
    private var successful = false

    override var version: Int
        get() = rawQuery("PRAGMA user_version", null).use { if (it.moveToFirst()) it.getInt(0) else 0 }
        set(value) = execSQL("PRAGMA user_version = $value")

    override fun rawQuery(sql: String, args: Array<String>?): Cursor {
        val statement = connection.prepareStatement(sql)
        args?.forEachIndexed { i, value -> statement.setString(i + 1, value) }
        return JdbcCursor(statement, statement.executeQuery()) { rawQuery(sql, args) }
    }

    override fun execSQL(sql: String) {
        connection.createStatement().use { it.execute(sql) }
    }

    override fun execSQL(sql: String, args: Array<out Any?>) {
        connection.prepareStatement(sql).use { statement ->
            args.forEachIndexed { i, value -> statement.bind(i + 1, value) }
            statement.execute()
        }
    }

    override fun compileStatement(sql: String): Statement = object : Statement {
        private val statement = connection.prepareStatement(sql)
        override fun bindLong(index: Int, value: Long) = statement.setLong(index, value)
        override fun bindString(index: Int, value: String) = statement.setString(index, value)
        override fun simpleQueryForLong(): Long = statement.executeQuery().use { it.next(); it.getLong(1) }
        override fun close() = statement.close()
    }

    override fun insertOrThrow(table: String, nullColumn: String?, values: ContentValues): Long {
        val names = values.keySet().toList()
        val sql = "INSERT INTO $table (${names.joinToString { quote(it) }}) VALUES (${names.joinToString { "?" }})"
        connection.prepareStatement(sql).use { statement ->
            names.forEachIndexed { i, name -> statement.bind(i + 1, values[name]) }
            statement.executeUpdate()
        }
        return rawQuery("SELECT last_insert_rowid()", null).use { it.moveToFirst(); it.getLong(0) }
    }

    override fun update(table: String, values: ContentValues, where: String?, args: Array<String>?): Int {
        val names = values.keySet().toList()
        if (names.isEmpty()) return 0
        val sql = "UPDATE $table SET ${names.joinToString { quote(it) + " = ?" }}" + where?.let { " WHERE $it" }.orEmpty()
        return connection.prepareStatement(sql).use { statement ->
            names.forEachIndexed { i, name -> statement.bind(i + 1, values[name]) }
            args?.forEachIndexed { i, value -> statement.setString(names.size + i + 1, value) }
            statement.executeUpdate()
        }
    }

    override fun delete(table: String, where: String?, args: Array<String>?): Int =
        connection.prepareStatement("DELETE FROM $table" + where?.let { " WHERE $it" }.orEmpty()).use { statement ->
            args?.forEachIndexed { i, value -> statement.setString(i + 1, value) }
            statement.executeUpdate()
        }

    override fun beginTransaction() {
        successful = false
        connection.autoCommit = false
    }

    override fun setTransactionSuccessful() {
        successful = true
    }

    override fun endTransaction() {
        if (successful) connection.commit() else connection.rollback()
        connection.autoCommit = true
    }

    override fun close() = connection.close()

    private fun quote(name: String) = "\"" + name.replace("\"", "\"\"") + "\""

    private fun PreparedStatement.bind(index: Int, value: Any?) = when (value) {
        null -> setObject(index, null)
        is ByteArray -> setBytes(index, value)
        is Long -> setLong(index, value)
        is Int -> setLong(index, value.toLong())
        is Double -> setDouble(index, value)
        else -> setString(index, value.toString())
    }
}

private class JdbcCursor(
    private val statement: PreparedStatement,
    private var rows: ResultSet,
    private val again: () -> Cursor
) : Cursor {
    private var started = false

    override val columnNames: Array<String> =
        rows.metaData.let { meta -> Array(meta.columnCount) { meta.getColumnLabel(it + 1) } }

    /** Counts with a second run. Only for small results. */
    override val count: Int
        get() = again().use { c -> generateSequence { if (c.moveToNext()) 1 else null }.count() }

    override fun moveToNext(): Boolean {
        started = true
        return rows.next()
    }

    override fun moveToFirst(): Boolean {
        if (started) {
            rows.close()
            rows = statement.executeQuery()
        }
        return moveToNext()
    }

    override fun getType(column: Int): Int = when (rows.getObject(column + 1)) {
        null -> Cursor.FIELD_TYPE_NULL
        is ByteArray -> Cursor.FIELD_TYPE_BLOB
        is Double, is Float -> Cursor.FIELD_TYPE_FLOAT
        is Number -> Cursor.FIELD_TYPE_INTEGER
        else -> Cursor.FIELD_TYPE_STRING
    }

    override fun getString(column: Int): String? = rows.getString(column + 1)
    override fun getLong(column: Int): Long = rows.getLong(column + 1)
    override fun getDouble(column: Int): Double = rows.getDouble(column + 1)
    override fun getBlob(column: Int): ByteArray? = rows.getBytes(column + 1)
    override fun close() = statement.close()
}
