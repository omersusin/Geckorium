package com.omersusin.geckorium.core.storage

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.omersusin.geckorium.core.Privacy
import org.json.JSONArray
import org.json.JSONObject

/**
 * Durable transfer history in app-private SQLite. Free-form text is redacted
 * before it reaches the table so URLs, cookies and tokens never persist in a
 * history row. Diagnostics that need full detail stay in the private log file.
 */
class HistoryRepository(private val helper: AppDatabase) {

    fun insert(record: HistoryRecord): Long =
        insert(helper.writableDatabase, record)

    fun recent(limit: Int = 50): List<HistoryRecord> {
        val safeLimit = limit.coerceIn(1, MAX_QUERY_ROWS)
        val rows = ArrayList<HistoryRecord>()
        helper.readableDatabase.rawQuery(
            "SELECT ${COLUMNS.joinToString(", ")} FROM ${AppDatabase.TABLE_HISTORY} " +
                "ORDER BY ${AppDatabase.COL_HISTORY_CREATED_AT} DESC, " +
                "${AppDatabase.COL_HISTORY_ID} DESC LIMIT ?",
            arrayOf(safeLimit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(readRow(cursor))
            }
        }
        return rows
    }

    /**
     * Rows for the History list. The technical log can be 16 KB per row, so the
     * list never loads it; [byId] does.
     */
    fun list(limit: Int = MAX_QUERY_ROWS): List<HistoryRecord> {
        val columns = COLUMNS.map {
            if (it == AppDatabase.COL_HISTORY_SAFE_LOG) "'' AS $it" else it
        }
        return query(
            "SELECT ${columns.joinToString(", ")} FROM ${AppDatabase.TABLE_HISTORY} " +
                "ORDER BY ${AppDatabase.COL_HISTORY_CREATED_AT} DESC, " +
                "${AppDatabase.COL_HISTORY_ID} DESC LIMIT ?",
            limit.coerceIn(1, MAX_QUERY_ROWS).toString()
        )
    }

    fun byId(id: Long): HistoryRecord? = query(
        "SELECT ${COLUMNS.joinToString(", ")} FROM ${AppDatabase.TABLE_HISTORY} " +
            "WHERE ${AppDatabase.COL_HISTORY_ID} = ?",
        id.toString()
    ).firstOrNull()

    fun delete(id: Long): Boolean = helper.writableDatabase.delete(
        AppDatabase.TABLE_HISTORY, "${AppDatabase.COL_HISTORY_ID} = ?", arrayOf(id.toString())
    ) > 0

    private fun query(sql: String, vararg args: String): List<HistoryRecord> {
        val rows = ArrayList<HistoryRecord>()
        helper.readableDatabase.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) rows.add(readRow(cursor))
        }
        return rows
    }

    fun count(): Int =
        helper.readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM ${AppDatabase.TABLE_HISTORY}", null
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    fun prune(keep: Int): Int {
        val safeKeep = keep.coerceAtLeast(0)
        val db = helper.writableDatabase
        val excess = (count() - safeKeep).coerceAtLeast(0)
        if (excess == 0) return 0
        return db.delete(
            AppDatabase.TABLE_HISTORY,
            "${AppDatabase.COL_HISTORY_ID} IN (" +
                "SELECT ${AppDatabase.COL_HISTORY_ID} FROM ${AppDatabase.TABLE_HISTORY} " +
                "ORDER BY ${AppDatabase.COL_HISTORY_CREATED_AT} DESC, " +
                "${AppDatabase.COL_HISTORY_ID} DESC LIMIT -1 OFFSET ?)",
            arrayOf(safeKeep.toString())
        )
    }

    internal fun insert(db: SQLiteDatabase, record: HistoryRecord): Long {
        val values = ContentValues().apply {
            put(AppDatabase.COL_HISTORY_CREATED_AT, record.createdAt)
            put(AppDatabase.COL_HISTORY_SOURCE_PACKAGE, safeText(record.sourcePackage, 256))
            put(AppDatabase.COL_HISTORY_SOURCE_LABEL, safeText(record.sourceLabel, 120))
            put(AppDatabase.COL_HISTORY_SOURCE_ENGINE, safeToken(record.sourceEngine))
            put(AppDatabase.COL_HISTORY_TARGET_PACKAGE, safeText(record.targetPackage, 256))
            put(AppDatabase.COL_HISTORY_TARGET_LABEL, safeText(record.targetLabel, 120))
            put(AppDatabase.COL_HISTORY_TARGET_ENGINE, safeToken(record.targetEngine))
            put(AppDatabase.COL_HISTORY_ROUTE, safeToken(record.route))
            put(AppDatabase.COL_HISTORY_MODE, safeToken(record.mode))
            put(AppDatabase.COL_HISTORY_CATEGORIES, encodeCategories(record.selectedCategories))
            put(AppDatabase.COL_HISTORY_EXTENSIONS, encodeDecisions(record.extensionDecisions))
            put(AppDatabase.COL_HISTORY_STATUS, record.status.name)
            put(AppDatabase.COL_HISTORY_ERROR_CODE, safeToken(record.errorCode))
            put(AppDatabase.COL_HISTORY_SUMMARY, safeText(record.summary, MAX_SUMMARY_CHARS))
            put(AppDatabase.COL_HISTORY_SAFE_LOG, safeText(record.safeLog, MAX_LOG_CHARS))
            put(AppDatabase.COL_HISTORY_LEGACY_STAMP, safeText(record.legacyStamp, 120))
            put(AppDatabase.COL_HISTORY_DURATION, record.durationMs.coerceAtLeast(0))
            put(AppDatabase.COL_HISTORY_BACKUP, safeText(record.backupPath, 200))
            put(AppDatabase.COL_HISTORY_TALLIES, encodeTallies(record.tallies))
            put(AppDatabase.COL_HISTORY_WARNINGS, encodeWarnings(record.warnings))
            val raw = record.rawLegacy
            if (raw == null) {
                putNull(AppDatabase.COL_HISTORY_RAW_LEGACY)
            } else {
                put(AppDatabase.COL_HISTORY_RAW_LEGACY, safeText(raw, MAX_RAW_CHARS))
            }
        }
        return db.insertOrThrow(AppDatabase.TABLE_HISTORY, null, values)
    }

    private fun readRow(cursor: android.database.Cursor): HistoryRecord = HistoryRecord(
        id = cursor.getLong(cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_ID)),
        createdAt = cursor.getLong(cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_CREATED_AT)),
        sourcePackage = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_SOURCE_PACKAGE)
        ) ?: "",
        sourceLabel = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_SOURCE_LABEL)
        ) ?: "",
        sourceEngine = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_SOURCE_ENGINE)
        ) ?: "UNKNOWN",
        targetPackage = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_TARGET_PACKAGE)
        ) ?: "",
        targetLabel = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_TARGET_LABEL)
        ) ?: "",
        targetEngine = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_TARGET_ENGINE)
        ) ?: "UNKNOWN",
        route = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_ROUTE)
        ) ?: "UNKNOWN",
        mode = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_MODE)
        ) ?: "UNKNOWN",
        selectedCategories = decodeCategories(
            cursor.getString(
                cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_CATEGORIES)
            )
        ),
        extensionDecisions = decodeDecisions(
            cursor.getString(
                cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_EXTENSIONS)
            )
        ),
        status = HistoryStatus.fromStored(
            cursor.getString(cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_STATUS))
        ),
        errorCode = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_ERROR_CODE)
        ) ?: "",
        summary = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_SUMMARY)
        ) ?: "",
        safeLog = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_SAFE_LOG)
        ) ?: "",
        legacyStamp = cursor.getString(
            cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_LEGACY_STAMP)
        ) ?: "",
        rawLegacy = readOptionalString(cursor, AppDatabase.COL_HISTORY_RAW_LEGACY),
        durationMs = cursor.getLong(cursor.getColumnIndexOrThrow(AppDatabase.COL_HISTORY_DURATION)),
        backupPath = readOptionalString(cursor, AppDatabase.COL_HISTORY_BACKUP).orEmpty(),
        tallies = decodeTallies(readOptionalString(cursor, AppDatabase.COL_HISTORY_TALLIES)),
        warnings = decodeCategories(readOptionalString(cursor, AppDatabase.COL_HISTORY_WARNINGS))
    )

    private fun readOptionalString(cursor: android.database.Cursor, column: String): String? {
        val index = cursor.getColumnIndexOrThrow(column)
        return if (cursor.isNull(index)) null else cursor.getString(index)
    }

    companion object {
        private const val MAX_QUERY_ROWS = 500
        private const val MAX_SUMMARY_CHARS = 500
        private const val MAX_LOG_CHARS = 16_000
        private const val MAX_RAW_CHARS = 500
        private const val MAX_DECISIONS = 200
        private const val MAX_WARNINGS = 40

        private val COLUMNS = listOf(
            AppDatabase.COL_HISTORY_ID,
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
            AppDatabase.COL_HISTORY_RAW_LEGACY,
            AppDatabase.COL_HISTORY_DURATION,
            AppDatabase.COL_HISTORY_BACKUP,
            AppDatabase.COL_HISTORY_TALLIES,
            AppDatabase.COL_HISTORY_WARNINGS
        )

        internal fun encodeTallies(tallies: List<HistoryTally>): String {
            val array = JSONArray()
            for (tally in tallies.take(MAX_DECISIONS)) {
                array.put(
                    JSONObject()
                        .put("category", safeToken(tally.category))
                        .put("state", safeToken(tally.state))
                        .put("moved", tally.moved)
                        .put("skipped", tally.skipped)
                        .put("there", tally.there)
                )
            }
            return array.toString()
        }

        internal fun decodeTallies(raw: String?): List<HistoryTally> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(raw)
                (0 until array.length()).mapNotNull { index ->
                    val obj = array.optJSONObject(index) ?: return@mapNotNull null
                    HistoryTally(
                        category = obj.optString("category", "UNKNOWN"),
                        state = obj.optString("state", "UNKNOWN"),
                        moved = obj.optLong("moved", -1),
                        skipped = obj.optLong("skipped", -1),
                        there = obj.optLong("there", -1)
                    )
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        internal fun encodeWarnings(warnings: List<String>): String {
            val array = JSONArray()
            for (warning in warnings.take(MAX_WARNINGS)) array.put(safeText(warning, 300))
            return array.toString()
        }

        internal fun encodeCategories(categories: List<String>): String {
            val array = JSONArray()
            for (category in categories.distinct().take(MAX_DECISIONS)) {
                array.put(safeToken(category))
            }
            return array.toString()
        }

        internal fun decodeCategories(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(raw)
                buildList {
                    for (index in 0 until array.length()) {
                        val item = array.optString(index, "").trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        internal fun encodeDecisions(decisions: List<HistoryExtensionDecision>): String {
            val array = JSONArray()
            for (decision in decisions.take(MAX_DECISIONS)) {
                val obj = JSONObject()
                obj.put("id", safeText(decision.extensionId, 200))
                obj.put("name", safeText(decision.name, 200))
                obj.put("decision", safeToken(decision.decision))
                obj.put("reason", safeText(decision.reason, 300))
                array.put(obj)
            }
            return array.toString()
        }

        internal fun decodeDecisions(raw: String?): List<HistoryExtensionDecision> {
            if (raw.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(raw)
                buildList {
                    for (index in 0 until array.length()) {
                        val obj = array.optJSONObject(index) ?: continue
                        add(
                            HistoryExtensionDecision(
                                extensionId = obj.optString("id", ""),
                                name = obj.optString("name", ""),
                                decision = obj.optString("decision", "UNKNOWN"),
                                reason = obj.optString("reason", "")
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        internal fun safeText(raw: String?, maxChars: Int): String {
            if (raw.isNullOrEmpty()) return ""
            val redacted = Privacy.redact(raw)
            return if (redacted.length <= maxChars) redacted else redacted.take(maxChars)
        }

        internal fun safeToken(raw: String?): String {
            val token = raw.orEmpty().trim().uppercase()
            val cleaned = token.filter { it.isLetterOrDigit() || it == '_' || it == '.' }
            return cleaned.take(64).ifEmpty { "UNKNOWN" }
        }
    }
}
