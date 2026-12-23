package com.omersusin.geckorium.core

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.core.storage.AppDatabase
import com.omersusin.geckorium.core.storage.HistoryRepository
import com.omersusin.geckorium.core.storage.HistoryStatus
import com.omersusin.geckorium.core.storage.LegacyPrefsMigrator
import com.omersusin.geckorium.core.storage.SettingsRepository
import com.omersusin.geckorium.core.storage.SettingsSchema
import com.omersusin.geckorium.root.RootHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Read-only root import of old Trestle data into Geckorium.
 *
 * Safety contract:
 * - Old Trestle files are only read; nothing under com.browserrelay.app or
 *   /data/local/tmp/browser_relay is modified or deleted.
 * - The old SQLite database is copied with -wal/-journal (never -shm) into an
 *   app-private temp directory, checkpointed and verified with Android SQLite.
 * - Settings, history, legacy prefs/locale and verified old backups are mapped
 *   into Geckorium once with a transaction and persisted idempotency markers.
 * - No old database values, URLs or history text are written to logs.
 */
object TrestleImporter {

    const val OLD_PACKAGE = "com.browserrelay.app"
    const val OLD_WORK_DIR = "/data/local/tmp/browser_relay"
    const val NEW_WORK_DIR = "/data/local/tmp/geckorium"

    const val META_COMPLETED_AT = "trestle_import_completed_at"
    const val META_LAST_HISTORY_ID = "trestle_import_last_history_id"
    const val META_LEGACY_PREFS_DONE = "trestle_import_legacy_prefs_done"
    const val META_SETTINGS_IMPORTED = "trestle_import_settings_imported"
    const val META_HISTORY_IMPORTED = "trestle_import_history_imported"
    const val META_PREFS_HISTORY_IMPORTED = "trestle_import_prefs_history_imported"
    const val META_BACKUPS_ADOPTED = "trestle_import_backups_adopted"
    const val META_BACKUPS_SKIPPED = "trestle_import_backups_skipped"
    const val META_SKIPPED = "trestle_import_skipped"

    private const val MAX_OLD_HISTORY_ROWS = 20_000
    private const val MAX_OLD_SETTINGS_ROWS = 2_000

    private data class SourceProbe(
        val hasDb: Boolean,
        val hasPrefs: Boolean,
        val hasBackups: Boolean
    ) {
        val any: Boolean get() = hasDb || hasPrefs || hasBackups
    }

    private data class SettingsRow(val key: String, val value: String)

    private data class OldHistoryRow(
        val id: Long,
        val createdAt: Long,
        val sourcePackage: String,
        val sourceLabel: String,
        val sourceEngine: String,
        val targetPackage: String,
        val targetLabel: String,
        val targetEngine: String,
        val route: String,
        val mode: String,
        val selectedCategories: String?,
        val extensionDecisions: String?,
        val status: String,
        val errorCode: String,
        val summary: String,
        val safeLog: String,
        val legacyStamp: String,
        val rawLegacy: String?
    )

    private data class OldDbContent(
        val settings: List<SettingsRow>,
        val history: List<OldHistoryRow>,
        val maxHistoryId: Long
    )

    private data class BackupAdoption(
        val adopted: Int,
        val skipped: Int
    )

    private class ImportFailure(val error: TrestleImportError) : Exception()

    suspend fun inspect(context: Context): TrestleImportState = withContext(Dispatchers.IO) {
        if (!RootHelper.checkRoot()) return@withContext TrestleImportState.RootRequired
        val db = AppDatabase.getInstance(context.applicationContext)
        val completedAt = readMeta(db.readableDatabase, META_COMPLETED_AT)?.toLongOrNull()
        if (completedAt != null) {
            return@withContext TrestleImportState.Success(storedSummary(db), alreadyImported = true)
        }
        val probe = probeSources()
        if (!probe.any) return@withContext TrestleImportState.OldAppMissing
        if (readMeta(db.readableDatabase, META_SKIPPED) == "1") {
            return@withContext TrestleImportState.Skipped
        }
        TrestleImportState.Ready
    }

    suspend fun markSkipped(context: Context) {
        withContext(Dispatchers.IO) {
            val db = AppDatabase.getInstance(context.applicationContext)
            putMeta(db.writableDatabase, META_SKIPPED, "1")
        }
    }

    suspend fun importNow(context: Context): TrestleImportState = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val temp = File(app.cacheDir, "trestle_import")
        try {
            if (!RootHelper.checkRoot()) return@withContext TrestleImportState.RootRequired
            val db = AppDatabase.getInstance(app)
            val completedAt = readMeta(db.readableDatabase, META_COMPLETED_AT)?.toLongOrNull()
            val probe = probeSources()
            if (!probe.any) {
                return@withContext if (completedAt != null) {
                    TrestleImportState.Success(storedSummary(db), alreadyImported = true)
                } else {
                    TrestleImportState.OldAppMissing
                }
            }
            temp.deleteRecursively()
            if (!temp.mkdirs()) {
                throw ImportFailure(TrestleImportError.IMPORT_WRITE_FAILED)
            }
            val oldDb = if (probe.hasDb) readOldDatabase(app, temp) else OldDbContent(emptyList(), emptyList(), 0L)
            val prefs = readOldPrefs(app, temp)
            val legacyPrefs = prefs.first
            val localeTag = prefs.second
            val backups = adoptOldBackups(app, temp)
            val now = System.currentTimeMillis()
            val summary = mergeIntoGeckorium(app, db, oldDb, legacyPrefs, localeTag, backups, now)
            TrestleImportState.Success(summary, alreadyImported = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImportFailure) {
            TrestleImportState.Failed(e.error)
        } catch (_: Exception) {
            TrestleImportState.Failed(TrestleImportError.UNKNOWN)
        } finally {
            runCatching { temp.deleteRecursively() }
        }
    }

    private suspend fun probeSources(): SourceProbe {
        val oldBases = listOf("/data/data/$OLD_PACKAGE", "/data/user/0/$OLD_PACKAGE")
        val cmd = buildString {
            append("db=0; prefs=0; backups=0; ")
            for (base in oldBases) {
                val dbPath = "$base/databases/trestle.db"
                val prefsPath = "$base/shared_prefs/${TrestleImportPrefs.LEGACY_PREFS_FILE}"
                append("if [ -f ${BrowserPaths.q(dbPath)} ] && [ ! -L ${BrowserPaths.q(dbPath)} ]; then db=1; fi; ")
                append("if [ -f ${BrowserPaths.q(prefsPath)} ] && [ ! -L ${BrowserPaths.q(prefsPath)} ]; then prefs=1; fi; ")
            }
            append("if [ -d ${BrowserPaths.q(OLD_WORK_DIR)} ] && [ ! -L ${BrowserPaths.q(OLD_WORK_DIR)} ] && ")
            append("find ${BrowserPaths.q(OLD_WORK_DIR)} -maxdepth 1 -type d -name 'backup_*' 2>/dev/null | grep -q .; then backups=1; fi; ")
            append("echo GECK_DB=\$db GECK_PREFS=\$prefs GECK_BACKUPS=\$backups")
        }
        val result = RootHelper.exec(cmd)
        if (!result.success) return SourceProbe(false, false, false)
        val out = result.stdout
        return SourceProbe(
            hasDb = out.contains("GECK_DB=1"),
            hasPrefs = out.contains("GECK_PREFS=1"),
            hasBackups = out.contains("GECK_BACKUPS=1")
        )
    }

    private suspend fun readOldDatabase(context: Context, temp: File): OldDbContent {
        val local = File(temp, "trestle.db")
        val uid = android.os.Process.myUid()
        val dst = local.absolutePath
        val cmd = buildString {
            append("src=''; ")
            append("for base in /data/data/$OLD_PACKAGE /data/user/0/$OLD_PACKAGE; do ")
            append("if [ -f \"\$base/databases/trestle.db\" ] && [ ! -L \"\$base/databases/trestle.db\" ]; then ")
            append("src=\"\$base/databases/trestle.db\"; break; fi; done; ")
            append("if [ -z \"\$src\" ]; then echo GECK_DB_COPY=0; exit 0; fi; ")
            append("rm -f ${BrowserPaths.q(dst)} ${BrowserPaths.q("$dst-wal")} ${BrowserPaths.q("$dst-journal")} ${BrowserPaths.q("$dst-shm")} 2>/dev/null; ")
            append("if cp -f \"\$src\" ${BrowserPaths.q(dst)} 2>/dev/null; then ")
            append("ok=1; ")
            append("if [ -f \"\$src-wal\" ] && [ ! -L \"\$src-wal\" ]; then cp -f \"\$src-wal\" ${BrowserPaths.q("$dst-wal")} 2>/dev/null || ok=0; fi; ")
            append("if [ -f \"\$src-journal\" ] && [ ! -L \"\$src-journal\" ]; then cp -f \"\$src-journal\" ${BrowserPaths.q("$dst-journal")} 2>/dev/null || ok=0; fi; ")
            append("if [ \"\$ok\" = 1 ]; then ")
            append("chown $uid:$uid ${BrowserPaths.q(dst)} ${BrowserPaths.q("$dst-wal")} ${BrowserPaths.q("$dst-journal")} 2>/dev/null || true; ")
            append("chmod 600 ${BrowserPaths.q(dst)} ${BrowserPaths.q("$dst-wal")} ${BrowserPaths.q("$dst-journal")} 2>/dev/null || true; ")
            append("echo GECK_DB_COPY=1; else rm -f ${BrowserPaths.q(dst)} ${BrowserPaths.q("$dst-wal")} ${BrowserPaths.q("$dst-journal")} 2>/dev/null; echo GECK_DB_COPY=0; fi; ")
            append("else echo GECK_DB_COPY=0; fi")
        }
        val copied = RootHelper.exec(cmd)
        if (!copied.success || !copied.stdout.contains("GECK_DB_COPY=1") || !local.isFile) {
            throw ImportFailure(TrestleImportError.OLD_DATABASE_SNAPSHOT_FAILED)
        }
        val check = SqliteSnapshot.checkpointAndCheck(local.absolutePath, fullIntegrity = true)
        if (!check.ok) throw ImportFailure(TrestleImportError.OLD_DATABASE_CORRUPT)
        val old = try {
            SQLiteDatabase.openDatabase(
                local.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
        } catch (_: Exception) {
            throw ImportFailure(TrestleImportError.OLD_DATABASE_UNREADABLE)
        }
        try {
            val settings = readOldSettings(old)
            val (history, maxId) = readOldHistory(old)
            return OldDbContent(settings, history, maxId)
        } catch (_: Exception) {
            throw ImportFailure(TrestleImportError.OLD_DATABASE_UNREADABLE)
        } finally {
            runCatching { old.close() }
        }
    }

    private fun readOldSettings(db: SQLiteDatabase): List<SettingsRow> {
        if (!tableExists(db, "settings")) return emptyList()
        val columns = tableColumns(db, "settings")
        if ("key" !in columns || "value" !in columns) return emptyList()
        val rows = ArrayList<SettingsRow>()
        db.rawQuery("SELECT key, value FROM settings LIMIT $MAX_OLD_SETTINGS_ROWS", null).use { cursor ->
            while (cursor.moveToNext()) {
                val key = cursor.getString(0)?.trim().orEmpty()
                val value = if (cursor.isNull(1)) null else cursor.getString(1)
                if (key.isNotEmpty() && value != null) rows.add(SettingsRow(key, value))
            }
        }
        return rows
    }

    private fun readOldHistory(db: SQLiteDatabase): Pair<List<OldHistoryRow>, Long> {
        if (!tableExists(db, "history")) return emptyList<OldHistoryRow>() to 0L
        val columns = tableColumns(db, "history")
        if ("id" !in columns) return emptyList<OldHistoryRow>() to 0L
        val rows = ArrayList<OldHistoryRow>()
        var maxId = 0L
        db.rawQuery(
            "SELECT * FROM history ORDER BY id ASC LIMIT $MAX_OLD_HISTORY_ROWS",
            null
        ).use { cursor ->
            fun text(name: String): String {
                val index = cursor.getColumnIndex(name)
                if (index < 0 || cursor.isNull(index)) return ""
                return cursor.getString(index).orEmpty()
            }
            fun optionalText(name: String): String? {
                val index = cursor.getColumnIndex(name)
                if (index < 0 || cursor.isNull(index)) return null
                return cursor.getString(index)
            }
            fun long(name: String): Long {
                val index = cursor.getColumnIndex(name)
                if (index < 0 || cursor.isNull(index)) return 0L
                return try { cursor.getLong(index) } catch (_: Exception) { 0L }
            }
            while (cursor.moveToNext()) {
                val id = long("id")
                if (id <= 0L) continue
                if (id > maxId) maxId = id
                rows.add(
                    OldHistoryRow(
                        id = id,
                        createdAt = long("created_at"),
                        sourcePackage = text("source_package"),
                        sourceLabel = text("source_label"),
                        sourceEngine = text("source_engine").ifBlank { "UNKNOWN" },
                        targetPackage = text("target_package"),
                        targetLabel = text("target_label"),
                        targetEngine = text("target_engine").ifBlank { "UNKNOWN" },
                        route = text("route").ifBlank { "UNKNOWN" },
                        mode = text("mode").ifBlank { "UNKNOWN" },
                        selectedCategories = optionalText("selected_categories"),
                        extensionDecisions = optionalText("extension_decisions"),
                        status = text("status").ifBlank { HistoryStatus.UNKNOWN.name },
                        errorCode = text("error_code"),
                        summary = text("summary"),
                        safeLog = text("safe_log"),
                        legacyStamp = text("legacy_stamp"),
                        rawLegacy = optionalText("raw_legacy")
                    )
                )
            }
        }
        return rows to maxId
    }

    private suspend fun readOldPrefs(
        context: Context,
        temp: File
    ): Pair<Map<String, Any?>, String?> {
        val prefsDir = File(temp, "prefs")
        if (!prefsDir.mkdirs()) return emptyMap<String, Any?>() to null
        val uid = android.os.Process.myUid()
        val target = BrowserPaths.q(prefsDir.absolutePath)
        val cmd = buildString {
            append("src=''; ")
            append("for base in /data/data/$OLD_PACKAGE /data/user/0/$OLD_PACKAGE; do ")
            append("if [ -d \"\$base/shared_prefs\" ] && [ ! -L \"\$base/shared_prefs\" ]; then ")
            append("src=\"\$base/shared_prefs\"; break; fi; done; ")
            append("if [ -n \"\$src\" ]; then ")
            append("for f in \"\$src\"/*.xml; do ")
            append("[ -f \"\$f\" ] || continue; [ -L \"\$f\" ] && continue; ")
            append("b=\${f##*/}; ")
            append("case \"\$b\" in *[!A-Za-z0-9_.-]*) continue;; esac; ")
            append("sz=\$(stat -c %s \"\$f\" 2>/dev/null || echo 0); [ \"\$sz\" -le 1048576 ] 2>/dev/null || continue; ")
            append("cp -f \"\$f\" $target/\"\$b\" 2>/dev/null || true; ")
            append("done; ")
            append("chown -R $uid:$uid $target 2>/dev/null || true; chmod 600 $target/* 2>/dev/null || true; ")
            append("fi")
        }
        RootHelper.exec(cmd)
        val files = prefsDir.listFiles()
            ?.filter { it.isFile && it.length() <= 1_048_576L }
            ?.sortedBy { it.name }
            ?.take(64)
            ?: emptyList()
        var legacy: Map<String, Any?> = emptyMap()
        val forLocale = ArrayList<Pair<String, String>>()
        for (file in files) {
            val text = runCatching { file.readText() }.getOrDefault("")
            if (text.isBlank()) continue
            forLocale.add(file.name to text)
            if (file.name == TrestleImportPrefs.LEGACY_PREFS_FILE) {
                legacy = TrestleImportPrefs.parseSharedPrefs(text)
            }
        }
        return legacy to TrestleImportPrefs.findLocaleTag(forLocale)
    }

    private suspend fun adoptOldBackups(context: Context, temp: File): BackupAdoption {
        val common = File(temp, "common.sh")
        val adopt = File(temp, "trestle_import_adopt.sh")
        try {
            common.writeText(
                context.assets.open("scripts/common.sh").bufferedReader().use { it.readText() }
            )
            adopt.writeText(
                context.assets.open("scripts/trestle_import_adopt.sh").bufferedReader().use { it.readText() }
            )
        } catch (_: Exception) {
            throw ImportFailure(TrestleImportError.BACKUP_ADOPTION_FAILED)
        }
        val result = RootHelper.exec(
            "sh ${BrowserPaths.q(adopt.absolutePath)} " +
                "${BrowserPaths.q(OLD_WORK_DIR)} ${BrowserPaths.q(NEW_WORK_DIR)} " +
                BrowserPaths.q(common.absolutePath)
        )
        if (!result.success || result.stdout.contains("GECKORIUM_ADOPT_FAILED=1")) {
            throw ImportFailure(TrestleImportError.BACKUP_ADOPTION_FAILED)
        }
        val match = Regex("""GECKORIUM_ADOPTED=(\d+) GECKORIUM_SKIPPED=(\d+) GECKORIUM_EXISTING=(\d+)""")
            .find(result.stdout)
            ?: throw ImportFailure(TrestleImportError.BACKUP_ADOPTION_FAILED)
        return BackupAdoption(match.groupValues[1].toIntOrNull() ?: 0, match.groupValues[2].toIntOrNull() ?: 0)
    }

    private fun mergeIntoGeckorium(
        context: Context,
        db: AppDatabase,
        old: OldDbContent,
        legacyPrefs: Map<String, Any?>,
        localeTag: String?,
        backups: BackupAdoption,
        now: Long
    ): TrestleImportSummary {
        val settingsRepository = SettingsRepository(db)
        val historyRepository = HistoryRepository(db)
        val writable = db.writableDatabase
        var settingsAdded = 0
        var historyAdded = 0
        var prefsHistoryAdded = 0
        var totalSettings = 0
        var totalHistory = 0
        var totalPrefsHistory = 0
        var totalBackups = 0
        writable.beginTransaction()
        try {
            val lastHistoryId = readMeta(writable, META_LAST_HISTORY_ID)?.toLongOrNull() ?: 0L
            // Old SQLite settings: only import keys that Geckorium does not have.
            for (row in old.settings) {
                val spec = SettingsSchema.byKey(row.key) ?: continue
                if (SettingsRepository.readRaw(writable, spec.key) != null) continue
                if (settingsRepository.putEncodedInTransaction(writable, spec, row.value, now)) {
                    settingsAdded++
                }
            }
            // Old SQLite history, incremental by old autoincrement id.
            val pendingHistory = old.history.filter { it.id > lastHistoryId }.sortedBy { it.id }
            for (row in pendingHistory) {
                historyRepository.insert(writable, row.toHistoryRecord(now))
                historyAdded++
            }
            val newLastHistoryId = maxOf(lastHistoryId, old.maxHistoryId)
            // Legacy SharedPreferences import exactly once.
            val legacyDone = readMeta(writable, META_LEGACY_PREFS_DONE) == "1"
            if (!legacyDone) {
                val plan = LegacyPrefsMigrator.plan(legacyPrefs, localeTag, now)
                for (planned in plan.settings) {
                    val spec = SettingsSchema.byKey(planned.key) ?: continue
                    if (SettingsRepository.readRaw(writable, spec.key) != null) continue
                    if (settingsRepository.putEncodedInTransaction(writable, spec, planned.encodedValue, now)) {
                        settingsAdded++
                    }
                }
                for (record in plan.history.asReversed()) {
                    historyRepository.insert(writable, record)
                    prefsHistoryAdded++
                }
                putMeta(writable, META_LEGACY_PREFS_DONE, "1")
            }
            totalSettings = metaInt(writable, META_SETTINGS_IMPORTED) + settingsAdded
            totalHistory = metaInt(writable, META_HISTORY_IMPORTED) + historyAdded
            totalPrefsHistory = metaInt(writable, META_PREFS_HISTORY_IMPORTED) + prefsHistoryAdded
            totalBackups = metaInt(writable, META_BACKUPS_ADOPTED) + backups.adopted
            putMeta(writable, META_SETTINGS_IMPORTED, totalSettings.toString())
            putMeta(writable, META_HISTORY_IMPORTED, totalHistory.toString())
            putMeta(writable, META_PREFS_HISTORY_IMPORTED, totalPrefsHistory.toString())
            putMeta(writable, META_BACKUPS_ADOPTED, totalBackups.toString())
            putMeta(writable, META_BACKUPS_SKIPPED, backups.skipped.toString())
            putMeta(writable, META_LAST_HISTORY_ID, newLastHistoryId.toString())
            putMeta(writable, META_COMPLETED_AT, now.toString())
            putMeta(writable, META_SKIPPED, "0")
            writable.setTransactionSuccessful()
        } catch (e: Exception) {
            throw ImportFailure(TrestleImportError.IMPORT_WRITE_FAILED)
        } finally {
            runCatching { writable.endTransaction() }
        }
        return TrestleImportSummary(
            settings = totalSettings,
            history = totalHistory,
            prefsHistory = totalPrefsHistory,
            backupsAdopted = totalBackups,
            backupsSkipped = backups.skipped
        )
    }

    private fun OldHistoryRow.toHistoryRecord(now: Long): com.omersusin.geckorium.core.storage.HistoryRecord =
        com.omersusin.geckorium.core.storage.HistoryRecord(
            createdAt = if (createdAt > 0L) createdAt else now,
            sourcePackage = sourcePackage,
            sourceLabel = sourceLabel,
            sourceEngine = sourceEngine,
            targetPackage = targetPackage,
            targetLabel = targetLabel,
            targetEngine = targetEngine,
            route = route,
            mode = mode,
            selectedCategories = HistoryRepository.decodeCategories(selectedCategories),
            extensionDecisions = HistoryRepository.decodeDecisions(extensionDecisions),
            status = HistoryStatus.fromStored(status),
            errorCode = errorCode,
            summary = summary,
            safeLog = safeLog,
            legacyStamp = legacyStamp,
            rawLegacy = rawLegacy
        )

    private fun storedSummary(db: AppDatabase): TrestleImportSummary {
        val readable = db.readableDatabase
        return TrestleImportSummary(
            settings = metaInt(readable, META_SETTINGS_IMPORTED),
            history = metaInt(readable, META_HISTORY_IMPORTED),
            prefsHistory = metaInt(readable, META_PREFS_HISTORY_IMPORTED),
            backupsAdopted = metaInt(readable, META_BACKUPS_ADOPTED),
            backupsSkipped = metaInt(readable, META_BACKUPS_SKIPPED)
        )
    }

    private fun metaInt(db: SQLiteDatabase, key: String): Int =
        readMeta(db, key)?.toIntOrNull() ?: 0

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean =
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type='table' AND name=? LIMIT 1",
            arrayOf(table)
        ).use { it.moveToFirst() }

    private fun tableColumns(db: SQLiteDatabase, table: String): Set<String> {
        val cols = HashSet<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameIndex = cursor.getColumnIndex("name")
            if (nameIndex >= 0) {
                while (cursor.moveToNext()) {
                    cursor.getString(nameIndex)?.let { cols.add(it) }
                }
            }
        }
        return cols
    }

    private fun readMeta(db: SQLiteDatabase, key: String): String? =
        db.rawQuery(
            "SELECT ${AppDatabase.COL_META_VALUE} FROM ${AppDatabase.TABLE_META} " +
                "WHERE ${AppDatabase.COL_META_KEY} = ?",
            arrayOf(key)
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }

    private fun putMeta(db: SQLiteDatabase, key: String, value: String) {
        db.execSQL(
            "INSERT OR REPLACE INTO ${AppDatabase.TABLE_META} " +
                "(${AppDatabase.COL_META_KEY}, ${AppDatabase.COL_META_VALUE}) VALUES (?, ?)",
            arrayOf(key, value)
        )
    }
}
