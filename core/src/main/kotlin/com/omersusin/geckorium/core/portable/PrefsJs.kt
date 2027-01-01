package com.omersusin.geckorium.core.portable

/**
 * prefs.js, the settings file of a Gecko profile. One setting per line:
 *
 *     user_pref("privacy.trackingprotection.enabled", true);
 *
 * Values are kept in the form in which Firefox wrote them, so numbers, booleans
 * and escaped text pass through without being understood.
 */
object PrefsJs {

    private val LINE = Regex("""^user_pref\("((?:[^"\\]|\\.)*)",\s*(.*)\);$""")
    private const val HEADER = "// Mozilla User Preferences"

    /** Name to value as it is written, for example `true` or `"tr, en"` with its quotes. */
    fun read(text: String?): Map<String, String> = text.orEmpty().lineSequence()
        .mapNotNull { LINE.matchEntire(it.trim()) }
        .associateTo(LinkedHashMap()) { unescape(it.groupValues[1]) to it.groupValues[2] }

    /** The file with these settings in it. Each name appears once, all other lines stay. */
    fun merge(text: String?, changes: Map<String, String>): String {
        val left = LinkedHashMap(changes)
        val old = text?.takeIf { it.isNotBlank() } ?: HEADER
        val kept = old.trimEnd().lines().mapNotNull { line ->
            val name = LINE.matchEntire(line.trim())?.let { unescape(it.groupValues[1]) }
            if (name == null || name !in changes) line else left.remove(name)?.let { line(name, it) }
        }
        return (kept + left.map { (name, value) -> line(name, value) }).joinToString("\n", postfix = "\n")
    }

    /** The text of a string value, or null for a number, a boolean or nothing. */
    fun text(value: String?): String? =
        value?.takeIf { it.length >= 2 && it.startsWith('"') && it.endsWith('"') }?.let { unescape(it.substring(1, it.length - 1)) }

    fun quote(text: String): String = buildString {
        append('"')
        for (c in text) {
            when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                else -> append(c)
            }
        }
        append('"')
    }

    /**
     * The settings that belong to a person. Everything else in prefs.js belongs
     * to one installation: ids, counters, experiments and dates.
     */
    fun settings(text: String?): Map<String, String> = read(text).filterKeys { name ->
        name !in NOT_A_CHOICE && (name in CHOICES || CHOICE_GROUPS.any { name.startsWith(it) })
    }

    private val CHOICES = setOf(
        "intl.accept_languages", "intl.locale.requested", "network.dns.disablePrefetch", "network.trr.mode",
        "network.trr.uri", "network.trr.custom_uri", "network.http.speculative-parallel-limit", "network.prefetch-next",
        "reader.parse-on-load.enabled", "media.eme.enabled", "pdfjs.enabledCache.state", "dom.security.https_only_mode",
        "dom.security.https_only_mode_pbm", "network.cookie.cookieBehavior", "javascript.enabled"
    )
    private val CHOICE_GROUPS = listOf(
        "privacy.trackingprotection.", "privacy.globalprivacycontrol.", "privacy.bounceTrackingProtection.",
        "privacy.fingerprintingProtection", "privacy.resistFingerprinting", "browser.translations.", "browser.search.",
        "browser.ai.control.", "font.size.", "font.minimum-size.", "media.autoplay.", "accessibility."
    )
    private val NOT_A_CHOICE = setOf(
        "browser.search.region", "browser.search.serpEventTelemetryCategorization.regionEnabled",
        "browser.translations.mostRecentTargetLanguages", "accessibility.lastLoadDate"
    )

    private fun line(name: String, value: String) = "user_pref(${quote(name)}, $value);"

    private fun unescape(text: String): String {
        if ('\\' !in text) return text
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            if (c != '\\' || i == text.length) {
                out.append(c)
                continue
            }
            when (val e = text[i++]) {
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                'x', 'u' -> {
                    val end = minOf(i + if (e == 'x') 2 else 4, text.length)
                    text.substring(i, end).toIntOrNull(16)?.let { out.append(it.toChar()) }
                    i = end
                }
                else -> out.append(e)
            }
        }
        return out.toString()
    }
}
