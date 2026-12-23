package com.browserrelay.app.core.storage

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

/**
 * Typed access to the app-private settings table. All values pass through
 * their [SettingSpec] validator, both when written and when read back.
 */
class SettingsRepository(private val helper: AppDatabase) {

    fun <T> get(spec: SettingSpec<T>): T {
        val raw = readRaw(helper.readableDatabase, spec.key)
        return spec.sanitizeStored(raw)
    }

    fun <T> put(spec: SettingSpec<T>, value: T) {
        val normalized = spec.normalize(value)
            ?: throw IllegalArgumentException("Invalid value for setting '${spec.key}'")
        writeRaw(helper.writableDatabase, spec.key, spec.encode(normalized))
    }

    fun <T> reset(spec: SettingSpec<T>) {
        writeRaw(helper.writableDatabase, spec.key, spec.encode(spec.defaultValue))
    }

    fun putEncodedInTransaction(
        db: SQLiteDatabase,
        spec: SettingSpec<*>,
        rawValue: String,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        if (!spec.acceptsStored(rawValue)) return false
        writeEncoded(db, spec.key, rawValue, nowMillis)
        return true
    }

    private fun <T> writeRaw(db: SQLiteDatabase, key: String, encoded: String) {
        writeEncoded(db, key, encoded, System.currentTimeMillis())
    }

    companion object {
        internal fun readRaw(db: SQLiteDatabase, key: String): String? {
            db.rawQuery(
                "SELECT ${AppDatabase.COL_SETTINGS_VALUE} FROM ${AppDatabase.TABLE_SETTINGS} " +
                    "WHERE ${AppDatabase.COL_SETTINGS_KEY} = ?",
                arrayOf(key)
            ).use { cursor ->
                return if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }

        internal fun writeEncoded(
            db: SQLiteDatabase,
            key: String,
            encoded: String,
            nowMillis: Long
        ) {
            val values = ContentValues().apply {
                put(AppDatabase.COL_SETTINGS_KEY, key)
                put(AppDatabase.COL_SETTINGS_VALUE, encoded)
                put(AppDatabase.COL_SETTINGS_UPDATED_AT, nowMillis)
            }
            db.insertWithOnConflict(
                AppDatabase.TABLE_SETTINGS,
                null,
                values,
                SQLiteDatabase.CONFLICT_REPLACE
            )
        }
    }
}
