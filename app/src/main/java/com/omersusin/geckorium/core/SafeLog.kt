package com.omersusin.geckorium.core

import com.omersusin.geckorium.root.RootHelper

/**
 * Safe text handling for root-workspace logs and UI log lines.
 *
 * The root scripts run with full privileges, so log content must never be
 * interpolated into shell syntax without quoting. This helper strips control
 * characters, applies the same redaction rules as history rows, and builds a
 * printf-based append command instead of a heredoc.
 */
internal object SafeLog {
    private val CONTROL_CHARS = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F\\u007F]")

    fun redact(raw: String?): String =
        Privacy.redact(
            raw.orEmpty()
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .replace(CONTROL_CHARS, "")
        )

    fun lines(message: String, maxLineLength: Int = 1000, maxLines: Int = 40): List<String> {
        val cleaned = redact(message)
        if (cleaned.isEmpty()) return emptyList()
        return cleaned.split('\n')
            .take(maxLines)
            .map { it.take(maxLineLength) }
    }

    fun redactLine(raw: String?, maxChars: Int = 600): String =
        redact(raw).replace('\n', ' ').take(maxChars)

    fun appendCommand(logFile: String, message: String): String? {
        val safeLines = lines(message)
        if (safeLines.isEmpty()) return null
        val parent = logFile.substringBeforeLast('/', "/data/local/tmp/geckorium")
        val args = safeLines.joinToString(" ") { RootHelper.shellQuote(it) }
        return "umask 077; mkdir -p ${RootHelper.shellQuote(parent)}; " +
            "printf '%s\\n' $args >> ${RootHelper.shellQuote(logFile)} 2>/dev/null || true; " +
            "chmod 600 ${RootHelper.shellQuote(logFile)} 2>/dev/null || true"
    }
}
