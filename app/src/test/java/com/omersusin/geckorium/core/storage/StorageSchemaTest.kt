package com.omersusin.geckorium.core.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageSchemaTest {

    @Test
    fun settingsTableStoresTypedKeyValueRowsWithTimestamp() {
        val sql = AppDatabase.CREATE_SETTINGS
        assertTrue(sql.contains("CREATE TABLE IF NOT EXISTS ${AppDatabase.TABLE_SETTINGS}"))
        assertTrue(sql.contains("${AppDatabase.COL_SETTINGS_KEY} TEXT PRIMARY KEY NOT NULL"))
        assertTrue(sql.contains("${AppDatabase.COL_SETTINGS_VALUE} TEXT NOT NULL"))
        assertTrue(sql.contains("${AppDatabase.COL_SETTINGS_UPDATED_AT} INTEGER NOT NULL"))
    }

    @Test
    fun historyTablePersistsRouteCategoriesDecisionsStatusAndSafeLogs() {
        val sql = AppDatabase.CREATE_HISTORY
        val required = listOf(
            AppDatabase.COL_HISTORY_CREATED_AT,
            AppDatabase.COL_HISTORY_SOURCE_PACKAGE,
            AppDatabase.COL_HISTORY_SOURCE_LABEL,
            AppDatabase.COL_HISTORY_SOURCE_ENGINE,
            AppDatabase.COL_HISTORY_TARGET_PACKAGE,
            AppDatabase.COL_HISTORY_TARGET_LABEL,
            AppDatabase.COL_HISTORY_TARGET_ENGINE,
            AppDatabase.COL_HISTORY_ROUTE,
            AppDatabase.COL_HISTORY_MODE,
            AppDatabase.COL_HISTORY_CATEGORIES,
            AppDatabase.COL_HISTORY_EXTENSIONS,
            AppDatabase.COL_HISTORY_STATUS,
            AppDatabase.COL_HISTORY_ERROR_CODE,
            AppDatabase.COL_HISTORY_SUMMARY,
            AppDatabase.COL_HISTORY_SAFE_LOG,
            AppDatabase.COL_HISTORY_LEGACY_STAMP,
            AppDatabase.COL_HISTORY_RAW_LEGACY
        )
        for (column in required) {
            assertTrue("history schema missing $column", sql.contains(column))
        }
        assertTrue(sql.contains("INTEGER PRIMARY KEY AUTOINCREMENT"))
    }

    @Test
    fun databaseIsPrivateAndHasMigrationMetaTable() {
        assertFalse(AppDatabase.DATABASE_NAME.contains('/'))
        assertTrue(AppDatabase.DATABASE_NAME.endsWith(".db"))
        val meta = AppDatabase.CREATE_META
        assertTrue(meta.contains("CREATE TABLE IF NOT EXISTS ${AppDatabase.TABLE_META}"))
        assertTrue(meta.contains("${AppDatabase.COL_META_KEY} TEXT PRIMARY KEY NOT NULL"))
        assertTrue(meta.contains("${AppDatabase.COL_META_VALUE} TEXT NOT NULL"))
        assertEquals(2, AppDatabase.DATABASE_VERSION)
    }

    @Test
    fun migrationPathIsExplicitAndMissingStepsFailLoudly() {
        assertTrue(AppDatabase.migrationSteps(1, 1).isEmpty())
        val upgrade = AppDatabase.migrationSteps(1, 2).single().statements
        assertEquals(4, upgrade.size)
        for (sql in upgrade) {
            // Version 2 only adds columns; it must never touch existing rows.
            assertTrue(sql.startsWith("ALTER TABLE ${AppDatabase.TABLE_HISTORY} ADD COLUMN"))
            assertTrue(sql.contains("DEFAULT"))
            val column = sql.substringAfter("ADD COLUMN ").substringBefore(' ')
            assertTrue("fresh installs need $column too", AppDatabase.CREATE_HISTORY.contains(column))
        }
        val error = try {
            AppDatabase.migrationSteps(2, 3)
            null
        } catch (e: IllegalStateException) {
            e
        }
        assertTrue(
            "Missing migration must fail loudly",
            error?.message?.contains("Missing database migration from 2 to 3") == true
        )
        val badVersion = try {
            AppDatabase.migrationSteps(0, 1)
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertTrue(badVersion != null)
    }
}
