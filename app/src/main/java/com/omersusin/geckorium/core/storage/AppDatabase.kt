package com.omersusin.geckorium.core.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * App-private SQLite database for durable settings, transfer history and
 * one-time migration markers. Backups only ever cover browser profiles, never
 * this database.
 */
class AppDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(CREATE_SETTINGS)
        db.execSQL(CREATE_HISTORY)
        db.execSQL(CREATE_META)
        db.execSQL(CREATE_HISTORY_INDEX)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        for (step in migrationSteps(oldVersion, newVersion)) {
            for (sql in step.statements) db.execSQL(sql)
        }
    }

    companion object {
        const val DATABASE_NAME = "geckorium.db"
        const val DATABASE_VERSION = 2

        internal data class SchemaMigration(
            val fromVersion: Int,
            val toVersion: Int,
            val statements: List<String>
        )

        /**
         * Explicit forward-only migrations keyed by the schema version they
         * upgrade from. Add a step here and bump DATABASE_VERSION together;
         * never drop user history or meta rows.
         */
        private val MIGRATIONS: Map<Int, SchemaMigration>
            get() = mapOf(
                1 to SchemaMigration(
                    fromVersion = 1,
                    toVersion = 2,
                    statements = V2_HISTORY_COLUMNS.map { (name, type) ->
                        "ALTER TABLE $TABLE_HISTORY ADD COLUMN $name $type"
                    }
                )
            )

        internal fun migrationSteps(fromVersion: Int, toVersion: Int): List<SchemaMigration> {
            require(fromVersion >= 1) { "Invalid database version $fromVersion" }
            require(toVersion >= fromVersion) {
                "Database downgrade is not supported: $fromVersion -> $toVersion"
            }
            val steps = ArrayList<SchemaMigration>()
            var version = fromVersion
            while (version < toVersion) {
                val step = MIGRATIONS[version]
                    ?: error("Missing database migration from $version to ${version + 1}")
                require(step.toVersion == version + 1) {
                    "Migration from $version must target ${version + 1}"
                }
                steps.add(step)
                version = step.toVersion
            }
            return steps
        }

        const val TABLE_SETTINGS = "settings"
        const val TABLE_HISTORY = "history"
        const val TABLE_META = "meta"

        /** Persisted launcher icon id and reconciliation marker. */
        const val META_LAUNCHER_ICON_ID = "launcher_icon_id"
        const val META_LAUNCHER_ICON_RECONCILED = "launcher_icon_reconciled"

        const val COL_SETTINGS_KEY = "key"
        const val COL_SETTINGS_VALUE = "value"
        const val COL_SETTINGS_UPDATED_AT = "updated_at"

        const val COL_HISTORY_ID = "id"
        const val COL_HISTORY_CREATED_AT = "created_at"
        const val COL_HISTORY_SOURCE_PACKAGE = "source_package"
        const val COL_HISTORY_SOURCE_LABEL = "source_label"
        const val COL_HISTORY_SOURCE_ENGINE = "source_engine"
        const val COL_HISTORY_TARGET_PACKAGE = "target_package"
        const val COL_HISTORY_TARGET_LABEL = "target_label"
        const val COL_HISTORY_TARGET_ENGINE = "target_engine"
        const val COL_HISTORY_ROUTE = "route"
        const val COL_HISTORY_MODE = "mode"
        const val COL_HISTORY_CATEGORIES = "selected_categories"
        const val COL_HISTORY_EXTENSIONS = "extension_decisions"
        const val COL_HISTORY_STATUS = "status"
        const val COL_HISTORY_ERROR_CODE = "error_code"
        const val COL_HISTORY_SUMMARY = "summary"
        const val COL_HISTORY_SAFE_LOG = "safe_log"
        const val COL_HISTORY_LEGACY_STAMP = "legacy_stamp"
        const val COL_HISTORY_RAW_LEGACY = "raw_legacy"

        // Added in schema version 2.
        const val COL_HISTORY_DURATION = "duration_ms"
        const val COL_HISTORY_BACKUP = "backup_path"
        const val COL_HISTORY_TALLIES = "tallies"
        const val COL_HISTORY_WARNINGS = "warnings"

        private val V2_HISTORY_COLUMNS = listOf(
            COL_HISTORY_DURATION to "INTEGER NOT NULL DEFAULT 0",
            COL_HISTORY_BACKUP to "TEXT NOT NULL DEFAULT ''",
            COL_HISTORY_TALLIES to "TEXT NOT NULL DEFAULT '[]'",
            COL_HISTORY_WARNINGS to "TEXT NOT NULL DEFAULT '[]'"
        )

        const val COL_META_KEY = "key"
        const val COL_META_VALUE = "value"

        val CREATE_SETTINGS = """
            CREATE TABLE IF NOT EXISTS $TABLE_SETTINGS (
                $COL_SETTINGS_KEY TEXT PRIMARY KEY NOT NULL,
                $COL_SETTINGS_VALUE TEXT NOT NULL,
                $COL_SETTINGS_UPDATED_AT INTEGER NOT NULL
            )
        """.trimIndent()

        val CREATE_HISTORY = """
            CREATE TABLE IF NOT EXISTS $TABLE_HISTORY (
                $COL_HISTORY_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_HISTORY_CREATED_AT INTEGER NOT NULL,
                $COL_HISTORY_SOURCE_PACKAGE TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_SOURCE_LABEL TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_SOURCE_ENGINE TEXT NOT NULL DEFAULT 'UNKNOWN',
                $COL_HISTORY_TARGET_PACKAGE TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_TARGET_LABEL TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_TARGET_ENGINE TEXT NOT NULL DEFAULT 'UNKNOWN',
                $COL_HISTORY_ROUTE TEXT NOT NULL DEFAULT 'UNKNOWN',
                $COL_HISTORY_MODE TEXT NOT NULL DEFAULT 'UNKNOWN',
                $COL_HISTORY_CATEGORIES TEXT NOT NULL DEFAULT '[]',
                $COL_HISTORY_EXTENSIONS TEXT NOT NULL DEFAULT '[]',
                $COL_HISTORY_STATUS TEXT NOT NULL DEFAULT 'UNKNOWN',
                $COL_HISTORY_ERROR_CODE TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_SUMMARY TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_SAFE_LOG TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_LEGACY_STAMP TEXT NOT NULL DEFAULT '',
                $COL_HISTORY_RAW_LEGACY TEXT,
                ${V2_HISTORY_COLUMNS.joinToString(", ") { (name, type) -> "$name $type" }}
            )
        """.trimIndent()

        val CREATE_META = """
            CREATE TABLE IF NOT EXISTS $TABLE_META (
                $COL_META_KEY TEXT PRIMARY KEY NOT NULL,
                $COL_META_VALUE TEXT NOT NULL
            )
        """.trimIndent()

        val CREATE_HISTORY_INDEX = """
            CREATE INDEX IF NOT EXISTS idx_history_created
            ON $TABLE_HISTORY ($COL_HISTORY_CREATED_AT DESC, $COL_HISTORY_ID DESC)
        """.trimIndent()

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            val appContext = context.applicationContext
            return instance ?: synchronized(this) {
                instance ?: AppDatabase(appContext).also { instance = it }
            }
        }
    }
}
