package com.omersusin.geckorium.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.core.storage.AppDatabase

/**
 * Persists support prompt state in the app-private SQLite meta table.
 * No user content is stored here; only counters, timestamps and dismissal flags.
 */
object SupportPromptStore {
    const val META_INSTALL_FIRST_SEEN = "install_first_seen_at"
    const val META_APP_LAUNCH_COUNT = "app_launch_count"
    const val META_SUCCESSFUL_TRANSFER_COUNT = "successful_transfer_count"
    const val META_PROMPT_LAST_SHOWN_AT = "support_prompt_last_shown_at"
    const val META_PROMPT_LAST_SHOWN_VERSION = "support_prompt_last_shown_version"
    const val META_PROMPT_SNOOZED_UNTIL = "support_prompt_snoozed_until"
    const val META_PROMPT_DONT_SHOW = "support_prompt_dont_show"
    const val META_LAST_COUNTED_TRANSFER = "support_prompt_last_counted_transfer"

    fun read(context: Context): SupportPromptData {
        val db = AppDatabase.getInstance(context.applicationContext).readableDatabase
        return read(db)
    }

    private fun read(db: SQLiteDatabase): SupportPromptData =
        SupportPromptData(
            installFirstSeenAt = readLong(db, META_INSTALL_FIRST_SEEN),
            appLaunchCount = readInt(db, META_APP_LAUNCH_COUNT),
            successfulTransferCount = readInt(db, META_SUCCESSFUL_TRANSFER_COUNT),
            lastShownAt = readLong(db, META_PROMPT_LAST_SHOWN_AT),
            lastShownVersion = readString(db, META_PROMPT_LAST_SHOWN_VERSION),
            snoozedUntil = readLong(db, META_PROMPT_SNOOZED_UNTIL),
            dontShow = readString(db, META_PROMPT_DONT_SHOW) == "1",
            lastCountedTransferId = readString(db, META_LAST_COUNTED_TRANSFER)
        )

    fun recordLaunch(context: Context, nowMillis: Long): SupportPromptData =
        mutate(context) { SupportPromptPolicy.recordLaunch(it, nowMillis) }

    fun recordSuccessfulTransfer(
        context: Context,
        transferId: String? = null
    ): SupportPromptData =
        mutate(context) { SupportPromptPolicy.recordSuccessfulTransfer(it, transferId) }

    fun recordShown(context: Context, nowMillis: Long, versionName: String): SupportPromptData =
        mutate(context) { SupportPromptPolicy.recordShown(it, nowMillis, versionName) }

    fun recordSnooze(context: Context, nowMillis: Long): SupportPromptData =
        mutate(context) { SupportPromptPolicy.recordSnooze(it, nowMillis) }

    fun recordDontShowAgain(context: Context, nowMillis: Long): SupportPromptData =
        mutate(context) { SupportPromptPolicy.recordDontShowAgain(it, nowMillis) }

    private fun mutate(
        context: Context,
        transform: (SupportPromptData) -> SupportPromptData
    ): SupportPromptData {
        val app = context.applicationContext
        val db = AppDatabase.getInstance(app).writableDatabase
        db.beginTransaction()
        try {
            val current = read(db)
            val next = transform(current)
            put(db, META_INSTALL_FIRST_SEEN, next.installFirstSeenAt.toString())
            put(db, META_APP_LAUNCH_COUNT, next.appLaunchCount.toString())
            put(db, META_SUCCESSFUL_TRANSFER_COUNT, next.successfulTransferCount.toString())
            put(db, META_PROMPT_LAST_SHOWN_AT, next.lastShownAt.toString())
            put(db, META_PROMPT_LAST_SHOWN_VERSION, next.lastShownVersion)
            put(db, META_PROMPT_SNOOZED_UNTIL, next.snoozedUntil.toString())
            put(db, META_PROMPT_DONT_SHOW, if (next.dontShow) "1" else "0")
            put(db, META_LAST_COUNTED_TRANSFER, next.lastCountedTransferId)
            db.setTransactionSuccessful()
            return next
        } finally {
            db.endTransaction()
        }
    }

    private fun readString(db: SQLiteDatabase, key: String): String =
        db.rawQuery(
            "SELECT ${AppDatabase.COL_META_VALUE} FROM ${AppDatabase.TABLE_META} " +
                "WHERE ${AppDatabase.COL_META_KEY} = ?",
            arrayOf(key)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) ?: "" else ""
        }

    private fun readLong(db: SQLiteDatabase, key: String): Long =
        readString(db, key).toLongOrNull() ?: 0L

    private fun readInt(db: SQLiteDatabase, key: String): Int =
        readString(db, key).toIntOrNull() ?: 0

    private fun put(db: SQLiteDatabase, key: String, value: String) {
        db.execSQL(
            "INSERT OR REPLACE INTO ${AppDatabase.TABLE_META} " +
                "(${AppDatabase.COL_META_KEY}, ${AppDatabase.COL_META_VALUE}) VALUES (?, ?)",
            arrayOf(key, value)
        )
    }
}
