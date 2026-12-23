package com.omersusin.geckorium.core

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * SQLite snapshot policy and validation using Android's own SQLite library.
 *
 * Never relies on an external sqlite3 binary. A snapshot copies the database
 * plus `-wal` and `-journal` when present, never `-shm`, then opens the
 * app-private temp copy, checkpoints WAL content into one main file, switches
 * to rollback-journal mode and runs `quick_check` (or `integrity_check` when
 * [fullCheck] is requested). Only the single verified file is installed.
 */
object SqliteSnapshot {

    val REQUIRED_SUFFIXES = listOf("", "-wal", "-journal")
    val FORBIDDEN_SUFFIXES = listOf("-shm")

    /** Suffixes to copy for a source database, excluding `-shm` always. */
    fun suffixesFor(
        sourceBasePath: String,
        exists: (String) -> Boolean
    ): List<String> {
        val result = ArrayList<String>()
        if (exists(sourceBasePath)) result.add("")
        for (suffix in listOf("-wal", "-journal")) {
            if (exists(sourceBasePath + suffix)) result.add(suffix)
        }
        return result
    }

    /** Copy mapping (source -> destination) that never transfers `-shm`. */
    fun snapshotPlan(
        sourceBasePath: String,
        destinationBasePath: String,
        exists: (String) -> Boolean
    ): List<Pair<String, String>> = suffixesFor(sourceBasePath, exists)
        .filter { it.isEmpty() || it !in FORBIDDEN_SUFFIXES }
        .map { suffix ->
            (sourceBasePath + suffix) to (destinationBasePath + suffix)
        }

    data class CheckResult(
        val ok: Boolean,
        val quickCheck: String = "",
        val integrityCheck: String = "",
        val errors: List<String> = emptyList()
    )

    /** Validate PRAGMA output. Only an exact `ok` row is healthy. */
    fun evaluateCheckResults(
        quickCheck: String?,
        integrityCheck: String? = null
    ): CheckResult {
        val errors = ArrayList<String>()
        val quick = quickCheck?.trim().orEmpty()
        if (!quick.equals("ok", ignoreCase = true)) {
            errors.add("quick_check: ${quick.ifBlank { "no result" }}")
        }
        val integrity = integrityCheck?.trim().orEmpty()
        if (integrity.isNotEmpty() && !integrity.equals("ok", ignoreCase = true)) {
            errors.add("integrity_check: $integrity")
        }
        return CheckResult(
            ok = errors.isEmpty(),
            quickCheck = quick,
            integrityCheck = integrity,
            errors = errors
        )
    }

    /**
     * Open an app-private copied database, checkpoint WAL content, switch to
     * a single-file journal mode and verify integrity.
     */
    fun checkpointAndCheck(
        localPath: String,
        fullIntegrity: Boolean = false
    ): CheckResult {
        var db: SQLiteDatabase? = null
        try {
            db = SQLiteDatabase.openDatabase(
                localPath,
                null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            )
            val busy = db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
            if (busy != 0) {
                return CheckResult(false, errors = listOf("wal_checkpoint busy"))
            }
            val mode = db.rawQuery("PRAGMA journal_mode=DELETE", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            if (!"delete".equals(mode, ignoreCase = true)) {
                return CheckResult(
                    false,
                    errors = listOf("journal_mode is ${mode ?: "unknown"}")
                )
            }
            val quick = db.rawQuery("PRAGMA quick_check", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            val integrity = if (fullIntegrity) {
                db.rawQuery("PRAGMA integrity_check", null).use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            } else {
                null
            }
            val evaluated = evaluateCheckResults(quick, integrity)
            db.close()
            db = null
            removeSidecars(localPath)
            return evaluated
        } catch (e: Exception) {
            return CheckResult(false, errors = listOf(e.message ?: e.javaClass.simpleName))
        } finally {
            try { db?.close() } catch (_: Exception) { }
        }
    }

    /** Remove WAL/SHM/journal sidecars beside a local snapshot. */
    fun removeSidecars(localPath: String) {
        for (suffix in listOf("-wal", "-shm", "-journal")) {
            try { File(localPath + suffix).delete() } catch (_: Exception) { }
        }
    }
}
