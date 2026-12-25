package com.omersusin.geckorium.ui

import android.content.Context
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.CoreMessages
import com.omersusin.geckorium.core.CoreSegment
import com.omersusin.geckorium.core.SafeLog
import com.omersusin.geckorium.coreMessageRes

/**
 * Turns engine text into text for people. The engine writes stable English
 * sentences; [CoreMessages] recognises them and this object looks up the
 * translation. Unknown text is shown as it is.
 */
object CoreText {

    /**
     * [main] is what the user should know or do. [technical] is the rest: file
     * paths, and facts that the table of results already shows as numbers.
     */
    data class Notes(val main: List<String>, val technical: List<String>) {
        val isEmpty: Boolean get() = main.isEmpty() && technical.isEmpty()
    }

    fun localize(context: Context, raw: String): String {
        if (raw.isBlank()) return raw
        val segments = CoreMessages.parse(raw)
        if (segments.none { it is CoreSegment.Message }) return raw
        return segments.joinToString("") {
            when (it) {
                is CoreSegment.Text -> it.text
                is CoreSegment.Message -> render(context, it)
            }
        }
    }

    fun error(context: Context, raw: String): String {
        val text = raw.trim()
        return when {
            text.contains("Root access is required", true) -> context.getString(R.string.error_root)
            text.contains("Could not determine the browser engine", true) ->
                context.getString(R.string.error_engine_unknown)
            text.startsWith("Failed (exit=") -> context.getString(R.string.error_script_failed)
            else -> localize(context, text).take(300)
        }
    }

    /** Localised, redacted, without duplicates. Repeats become "text (x3)". */
    fun notes(context: Context, raw: List<String>): Notes {
        val counted = LinkedHashMap<String, Int>()
        val quiet = HashSet<String>()
        for (item in raw) {
            val text = SafeLog.redactLine(localize(context, item.trim()), 500).trim()
            if (text.isEmpty()) continue
            counted[text] = (counted[text] ?: 0) + 1
            if (isTechnical(item)) quiet += text
        }
        val (technical, main) = counted.entries.partition { it.key in quiet }
        val line = { note: Map.Entry<String, Int> ->
            if (note.value == 1) note.key
            else context.getString(R.string.result_warning_repeated, note.key, note.value)
        }
        return Notes(main.map(line), technical.map(line))
    }

    /** True when a note asks nothing of the user. Unknown text is never hidden. */
    internal fun isTechnical(raw: String): Boolean {
        if (PATHS.any { it in raw }) return true
        val messages = CoreMessages.parse(raw).filterIsInstance<CoreSegment.Message>()
        return messages.isNotEmpty() && messages.all { it.id in FACTS && !hasLoss(it) }
    }

    /** Expired cookies are no loss. Cookies that could not be written are. */
    private fun hasLoss(message: CoreSegment.Message): Boolean {
        if (message.id != CoreMessageId.COOKIES_IMPORTED) return false
        val writeErrors = message.args.getOrNull(6)?.toIntOrNull() ?: 0
        return writeErrors > 0
    }

    private fun render(context: Context, message: CoreSegment.Message): String {
        val args = message.args
        if (message.id == CoreMessageId.BACKUP_NOTE) return context.getString(R.string.result_backup_saved)
        if (message.id == CoreMessageId.COOKIES_IMPORTED && args.size >= 8 && args[2].isBlank()) {
            return context.getString(R.string.core_cookies_imported_plain, args[0], args[1])
        }
        return runCatching {
            context.getString(coreMessageRes(message.id), *args.toTypedArray())
        }.getOrDefault(message.fallback)
    }

    private val PATHS = listOf("/data/", "/storage/", "/sdcard/")

    /** Good news and bookkeeping. Everything that is not listed here is shown. */
    private val FACTS = setOf(
        CoreMessageId.BACKUP_NOTE,
        CoreMessageId.CROSS_COMPLETED,
        CoreMessageId.WEBVIEW_COMPLETED,
        CoreMessageId.PROFILE_COPIED,
        CoreMessageId.IMPORTED_GECKO,
        CoreMessageId.IMPORTED_CHROMIUM,
        CoreMessageId.BOOKMARKS_MERGED,
        CoreMessageId.COOKIES_IMPORTED,
        CoreMessageId.COOKIES_GOOGLE_ACCOUNT,
        CoreMessageId.EXTENSIONS_INVENTORIED,
        CoreMessageId.EXTENSIONS_ALREADY_INSTALLED,
        CoreMessageId.EXTENSIONS_SELECTED,
        CoreMessageId.EXTENSIONS_NONE_FOUND,
        CoreMessageId.EXTENSIONS_NONE_INVENTORY,
        CoreMessageId.EXTENSION_BRIDGE_SUMMARY,
        CoreMessageId.EXT_SETTINGS_IMPORTED,
        CoreMessageId.EXT_INSTALLED_NO_DATA,
        CoreMessageId.EXT_INSTALLED_MERGED,
        CoreMessageId.EXT_INSTALLED_PRESERVED,
        CoreMessageId.EXT_MERGE_IMPORTED_PRESERVED,
        CoreMessageId.EXT_PRESERVED_NO_NEW,
        CoreMessageId.EXT_CRX_CACHED,
        CoreMessageId.EXT_NO_STORAGE_DATA,
        CoreMessageId.EXT_REPORT_PATH,
        CoreMessageId.EXT_BRIDGE_LOG_PATH,
        CoreMessageId.EXT_RAW_BACKUP_PATH,
        CoreMessageId.OPEN_TAB_LIST_PATH,
        CoreMessageId.TABS_REDATED,
        CoreMessageId.TAB_DATES_WAIT,

        CoreMessageId.HISTORY_NONE,
        CoreMessageId.BOOKMARKS_NONE,
        CoreMessageId.BOOKMARKS_KNOWN,
        CoreMessageId.COOKIES_NONE,
        CoreMessageId.COOKIES_LEFT_OUT,
        CoreMessageId.COOKIES_GOOGLE,
        CoreMessageId.SITE_DATA_COPIED,
        CoreMessageId.PASSWORDS_NONE,
        CoreMessageId.PASSWORDS_KEPT,
        CoreMessageId.TABS_NONE,
        CoreMessageId.TABS_ALREADY_OPEN,
        CoreMessageId.TABS_NEW_DATES,
        CoreMessageId.EXT_SETTINGS_ADDED,
        CoreMessageId.ACCOUNT_NONE
    )
}
