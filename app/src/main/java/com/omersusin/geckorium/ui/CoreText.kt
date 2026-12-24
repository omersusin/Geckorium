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

    /** Notes for the user, split from notes that only help a developer. */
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
        for (item in raw) {
            val text = SafeLog.redactLine(localize(context, item.trim()), 500).trim()
            if (text.isNotEmpty()) counted[text] = (counted[text] ?: 0) + 1
        }
        val lines = counted.map { (text, times) ->
            if (times > 1) context.getString(R.string.result_warning_repeated, text, times) else text
        }
        val (technical, main) = lines.partition(::isTechnical)
        return Notes(main, technical)
    }

    private fun isTechnical(text: String) =
        text.contains("/data/") || text.contains("/storage/") || text.contains("/sdcard/")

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
}
