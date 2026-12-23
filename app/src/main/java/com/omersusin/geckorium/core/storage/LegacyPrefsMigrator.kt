package com.omersusin.geckorium.core.storage

import android.content.SharedPreferences
import com.omersusin.geckorium.core.capability.EngineKind

/**
 * One-time, idempotent migration of the legacy SharedPreferences file
 * (`browser_relay_ui`) into the SQLite repositories.
 *
 * The planner is pure so JVM tests can verify parsing without Android
 * SQLite. Unknown or malformed history lines are kept as UNKNOWN rows with
 * their raw text instead of being dropped.
 */
object LegacyPrefsMigrator {

    const val LEGACY_PREFS_NAME = "browser_relay_ui"
    const val LEGACY_KEY_HISTORY = "recent_history"
    const val META_LEGACY_MIGRATED = "legacy_prefs_migrated_v1"

    val LEGACY_PREF_KEYS = listOf(
        "theme_mode",
        "source_package",
        "target_package",
        LEGACY_KEY_HISTORY
    )

    data class PlannedSetting(val key: String, val encodedValue: String)

    data class MigrationPlan(
        val settings: List<PlannedSetting>,
        val history: List<HistoryRecord>,
        val warnings: List<String>
    )

    fun plan(
        prefs: Map<String, Any?>,
        frameworkLocaleTag: String?,
        nowMillis: Long
    ): MigrationPlan {
        val settings = ArrayList<PlannedSetting>()
        val history = ArrayList<HistoryRecord>()
        val warnings = ArrayList<String>()

        for (spec in SettingsSchema.all) {
            when (val migration = spec.migration) {
                is SettingMigration.LegacyPref -> {
                    val rawValue = prefs[migration.prefKey]
                    if (rawValue == null) continue
                    val rawString = when (migration.prefType) {
                        PrefType.INT -> (rawValue as? Number)?.toInt()?.toString()
                        PrefType.STRING -> rawValue as? String
                        PrefType.BOOLEAN -> (rawValue as? Boolean)?.toString()
                    }
                    if (rawString == null) {
                        warnings.add(
                            "Legacy setting '${migration.prefKey}' had an unexpected type; default kept."
                        )
                        continue
                    }
                    if (spec.acceptsStored(rawString)) {
                        settings.add(PlannedSetting(spec.key, rawString.trim()))
                    } else {
                        warnings.add(
                            "Legacy setting '${migration.prefKey}' was out of range; default kept."
                        )
                    }
                }
                is SettingMigration.FrameworkLocale -> {
                    val tag = frameworkLocaleTag?.trim()?.lowercase().orEmpty()
                    if (tag.isEmpty()) continue
                    if (spec.acceptsStored(tag)) {
                        settings.add(PlannedSetting(spec.key, tag))
                    } else {
                        warnings.add(
                            "Existing app language '${tag.take(16)}' is not selectable; default kept."
                        )
                    }
                }
                SettingMigration.DefaultOnly -> Unit
            }
        }

        val rawHistory = prefs[LEGACY_KEY_HISTORY] as? String
        if (!rawHistory.isNullOrBlank()) {
            val lines = rawHistory.lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
            for (line in lines) {
                history.add(parseLegacyLine(line, nowMillis, warnings))
            }
        }

        return MigrationPlan(settings, history, warnings)
    }

    internal fun parseLegacyLine(
        line: String,
        nowMillis: Long,
        warnings: MutableList<String>
    ): HistoryRecord {
        val parts = line.split('|')
        if (parts.size == 4) {
            val stamp = parts[0].trim()
            val source = parts[1].trim()
            val target = parts[2].trim()
            val statusText = parts[3].trim()
            val status = parseStatus(statusText)
            if (source.isNotEmpty() && target.isNotEmpty() && stamp.isNotEmpty()) {
                if (status == HistoryStatus.UNKNOWN) {
                    warnings.add("Legacy history entry had an unknown status; preserved as UNKNOWN.")
                }
                return HistoryRecord(
                    createdAt = nowMillis,
                    sourceLabel = source,
                    targetLabel = target,
                    route = "LEGACY",
                    mode = TransferMode.UNKNOWN.name,
                    status = status,
                    errorCode = if (status == HistoryStatus.UNKNOWN) {
                        "LEGACY_UNKNOWN_STATUS"
                    } else {
                        "LEGACY"
                    },
                    summary = "$source -> $target ($statusText)",
                    legacyStamp = stamp,
                    rawLegacy = if (status == HistoryStatus.UNKNOWN) line else null
                )
            }
        }
        warnings.add("Unrecognized legacy history line preserved as UNKNOWN.")
        return HistoryRecord(
            createdAt = nowMillis,
            sourceEngine = EngineKind.UNKNOWN.name,
            targetEngine = EngineKind.UNKNOWN.name,
            route = "LEGACY",
            mode = TransferMode.UNKNOWN.name,
            status = HistoryStatus.UNKNOWN,
            errorCode = "LEGACY_MALFORMED",
            summary = line,
            rawLegacy = line
        )
    }

    private fun parseStatus(raw: String): HistoryStatus {
        val normalized = raw.trim().lowercase(java.util.Locale.ROOT)
            .replace('ı', 'i')
            .replace('ş', 's')
            .replace('ç', 'c')
            .replace('ğ', 'g')
            .replace('ö', 'o')
            .replace('ü', 'u')
        return when (normalized) {
            "complete", "completed", "tamamlandi" -> HistoryStatus.COMPLETE
            "partial", "kismi" -> HistoryStatus.PARTIAL
            "failed", "failure", "basarisiz" -> HistoryStatus.FAILED
            "cancelled", "canceled", "iptal" -> HistoryStatus.CANCELLED
            else -> HistoryStatus.UNKNOWN
        }
    }

    /**
     * Applies the migration once inside a single SQLite transaction. Returns
     * true when rows were migrated in this call. Legacy keys are removed only
     * after the transaction commits.
     */
    fun migrateIfNeeded(
        helper: AppDatabase,
        prefs: SharedPreferences,
        frameworkLocaleTag: String?,
        nowMillis: Long = System.currentTimeMillis()
    ): Boolean {
        val settingsRepository = SettingsRepository(helper)
        val historyRepository = HistoryRepository(helper)
        val db = helper.writableDatabase
        var migrated = false
        db.beginTransaction()
        try {
            if (readMeta(db, META_LEGACY_MIGRATED) != "1") {
                val migrationPlan = plan(prefs.all, frameworkLocaleTag, nowMillis)
                for (planned in migrationPlan.settings) {
                    val spec = SettingsSchema.byKey(planned.key) ?: continue
                    settingsRepository.putEncodedInTransaction(
                        db, spec, planned.encodedValue, nowMillis
                    )
                }
                // Legacy lines are stored newest first. Inserting in reverse means
                // the newest line gets the highest id, so the default
                // (created_at DESC, id DESC) query preserves the original order.
                for (record in migrationPlan.history.asReversed()) {
                    historyRepository.insert(db, record)
                }
                writeMeta(db, META_LEGACY_MIGRATED, "1")
                migrated = true
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        if (migrated) {
            val editor = prefs.edit()
            for (key in LEGACY_PREF_KEYS) editor.remove(key)
            editor.apply()
        }
        return migrated
    }

    fun isMigrated(helper: AppDatabase): Boolean = try {
        readMeta(helper.readableDatabase, META_LEGACY_MIGRATED) == "1"
    } catch (_: Exception) {
        false
    }

    /**
     * Night mode must be chosen before `super.onCreate`. On the first launch
     * after upgrading, the SQLite migration has not run yet, so read the
     * legacy value directly; later launches read the migrated row.
     */
    fun themeForStartup(helper: AppDatabase, prefs: SharedPreferences): Int {
        val spec = SettingsSchema.THEME_MODE
        return try {
            if (isMigrated(helper)) {
                spec.sanitizeStored(
                    SettingsRepository.readRaw(helper.readableDatabase, spec.key)
                )
            } else {
                val raw = prefs.all["theme_mode"]
                spec.sanitizeStored((raw as? Number)?.toInt()?.toString())
            }
        } catch (_: Exception) {
            spec.defaultValue
        }
    }

    internal fun readMeta(db: android.database.sqlite.SQLiteDatabase, key: String): String? {
        db.rawQuery(
            "SELECT ${AppDatabase.COL_META_VALUE} FROM ${AppDatabase.TABLE_META} " +
                "WHERE ${AppDatabase.COL_META_KEY} = ?",
            arrayOf(key)
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }

    internal fun writeMeta(db: android.database.sqlite.SQLiteDatabase, key: String, value: String) {
        db.execSQL(
            "INSERT OR REPLACE INTO ${AppDatabase.TABLE_META} " +
                "(${AppDatabase.COL_META_KEY}, ${AppDatabase.COL_META_VALUE}) VALUES (?, ?)",
            arrayOf(key, value)
        )
    }
}
