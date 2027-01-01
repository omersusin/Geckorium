package com.omersusin.geckorium.core.diary

import com.omersusin.geckorium.core.portable.chromiumSchema
import com.omersusin.geckorium.core.portable.columns
import com.omersusin.geckorium.core.portable.open
import com.omersusin.geckorium.core.sql.SqlDb
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Every kind of line in a log. [meaning] and [look] also fill the table in
 * docs/log-codes.md; DiaryTest fails when the two differ.
 */
enum class DiaryCode(val meaning: String, val look: String) {
    SYSTEM("App version and device", "Nothing to fix. Compare it with the report of a device that works."),
    BROWSER("One browser of the transfer: role, engine, version and how the engine was found", "ProfileProbe and EngineDetector (Android), BrowserFinder (PC)"),
    STEP("A new part of the transfer starts", "TransferEngine (Android), PcTransfer (PC)"),
    PULL("A file was copied out of a browser", "RootFiles.pull (Android), PcFiles.pull (PC)"),
    PULL_FAILED("A file could not be copied. why: MISSING, EMPTY, DAMAGED or ACCESS", "MISSING is normal for a browser that never used this feature. ACCESS: root or file rights. DAMAGED: the browser was still running."),
    SCHEMA("Tables and columns of a copied database", "Compare the columns with the store class in core/portable. A renamed column is the usual reason for 0 rows."),
    READ("Items that were read from the source. unreadable: the value could not be decrypted", "The store class of the category. All unreadable: wrong key, see ChromiumCipher or FirefoxKeys."),
    MERGE("What was written into the copy of the target, and what was left out and why", "The merge function of the store class of the category"),
    PUSH("The changed copy was put into the target and checked", "RootFiles.push (Android), PcFiles.push (PC)"),
    PUSH_FAILED("The changed copy could not be put into the target. The old file is still there.", "SafeDbSwap (Android), PcFiles.push (PC). Check free space, rights and a running browser."),
    BACKUP("The backup of the target is ready", "work.sh backup (Android), PcBackup (PC)"),
    RESTORE("The backup was put back", "rollback.sh (Android), PcBackup.restore (PC)"),
    SHELL("A root command ended. Only slow or failed commands are listed", "RootHelper and the script named in the line"),
    NOTE("A sentence that the user saw. Only its id is logged", "CoreMessages"),
    ERROR("Something failed. at: the places in the code, newest first", "Open the first file named in at"),
    LINK("Connection to another device", "core/link"),
    END("The transfer is over", "A status other than COMPLETE: search upwards for ERROR, PUSH_FAILED and unreadable"),
}

/**
 * The name of a browser file for a log. Files of the browser itself have fixed
 * names. A name that is made from a site or an extension becomes "private".
 */
fun safeFileName(path: String): String {
    val name = path.trimEnd('/').substringAfterLast('/')
    return if (PRIVATE_NAME.containsMatchIn(name)) "private" else name
}

private val PRIVATE_NAME = Regex("[@{+]|[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-|[a-p]{32}|[0-9a-f]{32}|https?_")

/**
 * The detailed log of one transfer.
 *
 * It is made to be sent to a stranger. So it takes only numbers, yes/no, enums
 * and short technical words. Everything else becomes "?". Never add a way
 * around [clean]: no address, path, site, title, name or value of a user may
 * get in here, and an exception's message is left out because it can hold one.
 */
class Diary(
    private val clock: () -> Long = System::currentTimeMillis,
    onLine: (String) -> Unit = {}
) {
    class Event(val atMillis: Long, val code: DiaryCode, val fields: Map<String, Any?>) {
        override fun toString(): String = buildString {
            append(String.format(Locale.ROOT, "%8.3f %-11s", atMillis / 1000.0, code.name))
            for ((name, value) in fields) append(' ').append(name).append('=').append(value ?: "none")
        }.trimEnd()
    }

    private val start = clock()
    private val events = ArrayList<Event>()
    private var left = 0
    private val listeners = CopyOnWriteArrayList(listOf(onLine))

    /** [onLine] gets every line from now on. */
    fun listen(onLine: (String) -> Unit) {
        listeners.add(onLine)
    }

    fun add(code: DiaryCode, vararg fields: Pair<String, Any?>) {
        val event = Event(clock() - start, code, fields.associate { (name, value) -> name to clean(value) })
        synchronized(events) {
            if (events.size >= MAX_EVENTS && code != DiaryCode.END && code != DiaryCode.ERROR) {
                left++
                return
            }
            events.add(event)
        }
        val line = event.toString()
        listeners.forEach { it(line) }
    }

    fun error(where: String, error: Throwable) = add(
        DiaryCode.ERROR, "where" to where, "type" to error.javaClass.simpleName, "at" to places(error),
        "cause" to error.cause?.javaClass?.simpleName, "cause_at" to error.cause?.let(::places)
    )

    /** Notes size, version and columns of a database that was just copied. */
    fun schema(name: String, file: File) {
        try {
            open(file, SqlDb.OPEN_READONLY).use { db ->
                val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table' ORDER BY name", null).use { c ->
                    ArrayList<String>().apply { while (c.moveToNext()) c.getString(0)?.let(::add) }
                }
                add(
                    DiaryCode.SCHEMA, "file" to name, "user_version" to db.version,
                    "meta_version" to chromiumSchema(db), "tables" to tables.size
                )
                for (table in tables.filter { it in INTERESTING }) {
                    val names = columns(db, table)
                    val rows = db.rawQuery("SELECT COUNT(*) FROM $table", null).use { if (it.moveToFirst()) it.getLong(0) else -1 }
                    add(DiaryCode.SCHEMA, "file" to name, "table" to table, "rows" to rows, "columns" to names.joinToString(","))
                }
            }
        } catch (e: Exception) {
            error("schema", e)
        }
    }

    val lines: List<String> get() = synchronized(events) { events.map { it.toString() } }

    /** report.json. Raise "format" when a field changes its meaning. */
    fun json(): String = JSONObject()
        .put("format", 1)
        .put("dropped", left)
        .put("events", JSONArray().also { all ->
            for (event in synchronized(events) { events.toList() }) {
                val fields = JSONObject()
                event.fields.forEach { (name, value) -> fields.put(name, value ?: JSONObject.NULL) }
                all.put(JSONObject().put("ms", event.atMillis).put("code", event.code.name).put("fields", fields))
            }
        }).toString(1)

    companion object {
        private const val MAX_EVENTS = 5_000
        private const val MAX_TEXT = 1_500

        /** Words that programs use. No "/", "@" or ":" with something behind it, so no path, address or mail fits. */
        private val WORD = Regex("[\\p{L}0-9_.,+()<>#\$ -]*")
        private val SITE = Regex("(?i)\\b(www\\.|[a-z0-9-]+\\.(com|org|net|io|dev|tr|ua|de|ru|co|app|me|info|gov|edu|xyz)\\b)")

        /** Tables that Geckorium reads or writes. */
        private val INTERESTING = setOf(
            "moz_places", "moz_historyvisits", "moz_bookmarks", "moz_origins", "moz_cookies", "moz_formhistory",
            "loginsL", "loginsM", "addresses_data", "metaData", "nssPrivate",
            "urls", "visits", "visit_source", "keyword_search_terms", "cookies", "logins", "autofill", "addresses", "address_type_tokens"
        )

        internal fun clean(value: Any?): Any? = when (value) {
            null, is Boolean, is Int, is Long -> value
            is Number -> value.toLong()
            is Enum<*> -> value.name
            is Places -> value.text
            else -> value.toString().let { if (WORD.matches(it) && !SITE.containsMatchIn(it)) it.take(MAX_TEXT) else "?" }
        }

        private class Places(val text: String)

        private fun places(error: Throwable): Any {
            val own = error.stackTrace.filter { it.className.startsWith("com.omersusin.") }.take(8)
            return Places((error.stackTrace.take(2) + own).distinct().joinToString("<") {
                "${it.className.substringAfterLast('.')}.${it.methodName}(${it.fileName ?: "-"}.${it.lineNumber})"
            })
        }
    }
}
