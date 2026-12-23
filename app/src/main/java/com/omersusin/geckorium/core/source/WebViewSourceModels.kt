package com.omersusin.geckorium.core.source

import com.omersusin.geckorium.core.CookieReadResult
import com.omersusin.geckorium.core.SourceBookmark
import com.omersusin.geckorium.core.SourceCookie
import com.omersusin.geckorium.core.SourcePlace

/** Read-only browser engines that can act as a source. */
enum class SourceAdapterId(val id: String) {
    MAGLEV("maglev"),
    ONE_DM_PLUS("1dm_plus"),
    GENERIC("generic_webview");

    companion object {
        fun fromId(id: String?): SourceAdapterId? =
            entries.firstOrNull { it.id == id }
    }
}

/**
 * Located files for one WebView source app. Paths may point at app-private
 * files before staging or at private cache copies during reading.
 */
internal data class WebViewSourceProfile(
    val adapter: SourceAdapterId,
    val packageName: String,
    val dataDir: String,
    val historyDb: String? = null,
    val tabsDb: String? = null,
    val bookmarksDb: String? = null,
    val cookiesDb: String? = null
)

/** An open tab read from a WebView source. */
internal data class SourceTab(
    val url: String,
    val title: String,
    val order: Int = 0,
    /** Unix milliseconds, or 0 when the source did not record access time. */
    val lastAccessMillis: Long = 0
)

internal data class WebViewSourceData(
    val places: List<SourcePlace> = emptyList(),
    val bookmarks: List<SourceBookmark> = emptyList(),
    val tabs: List<SourceTab> = emptyList(),
    val cookies: List<SourceCookie> = emptyList(),
    val encryptedCookiesSkipped: Int = 0,
    val encryptedCookieHosts: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    val isEmpty: Boolean
        get() = places.isEmpty() && bookmarks.isEmpty() && tabs.isEmpty() && cookies.isEmpty()
}

internal fun Map<String, Any?>.rowString(name: String): String? = when (val value = this[name]) {
    null -> null
    is String -> value
    is ByteArray -> null
    else -> value.toString()
}

internal fun Map<String, Any?>.rowLong(name: String): Long? = when (val value = this[name]) {
    is Long -> value
    is Int -> value.toLong()
    is Short -> value.toLong()
    is Byte -> value.toLong()
    is Double -> value.toLong()
    is Float -> value.toLong()
    is String -> value.trim().toLongOrNull()
    else -> null
}

/**
 * Source apps store timestamps as seconds, milliseconds or microseconds
 * depending on the app and version. Anything outside the plausible range is
 * rejected instead of being written into a target history database as a
 * year-1601 or year-57000 visit.
 */
internal object SourceTimestamps {

    private const val MIN_UNIX_MILLIS = 946_684_800_000L // 2000-01-01
    private const val MIN_SECONDS = 100_000_000L // 1973-03, guarded by millis bounds
    private const val MIN_MICROS = 100_000_000_000_000L
    private const val MAX_FUTURE_SKEW_MILLIS = 366L * 86_400_000L

    fun toUnixMillis(raw: Long?, nowMillis: Long = System.currentTimeMillis()): Long {
        val value = raw ?: return 0L
        if (value <= 0L) return 0L
        val maxMillis = nowMillis + MAX_FUTURE_SKEW_MILLIS
        val millis = when {
            value in MIN_UNIX_MILLIS..maxMillis -> value
            value in MIN_SECONDS..(maxMillis / 1000L) -> value * 1000L
            value in MIN_MICROS..(maxMillis * 1000L) -> value / 1000L
            else -> return 0L
        }
        return if (millis in MIN_UNIX_MILLIS..maxMillis) millis else 0L
    }
}

internal object SourceUrls {

    private const val MAX_URL_LENGTH = 4096
    private val HTTP_URL = Regex(
        "^https?://[^/\\s?#@\\x00-\\x1F\\x7F]+(?:[/?#][^\\s\\x00-\\x1F\\x7F]*)?$",
        RegexOption.IGNORE_CASE
    )
    private val HOST_RE = Regex(
        "^https?://(?:[^/?#@]*@)?(\\[[^\\]]+\\]|[^/?#:]+)",
        RegexOption.IGNORE_CASE
    )
    private val NORMALIZE_RE = Regex(
        "^(https?)://([^/?#]+)([^?#]*)(\\?[^#]*)?",
        RegexOption.IGNORE_CASE
    )

    fun isImportable(url: String): Boolean {
        val trimmed = url.trim()
        return trimmed.length in 8..MAX_URL_LENGTH && HTTP_URL.matches(trimmed)
    }

    fun cleanTitle(raw: String?, fallback: String, maxLength: Int = 200): String {
        val cleaned = raw.orEmpty().replace(Regex("\\s+"), " ").trim()
        return (cleaned.ifEmpty { fallback }).take(maxLength)
    }

    fun hostOf(url: String): String {
        val match = HOST_RE.find(url.trim()) ?: return ""
        return match.groupValues[1].lowercase()
    }

    /** Scheme/host lower case, fragment dropped, trailing slash of an empty path dropped. */
    fun normalizeKey(url: String): String {
        val match = NORMALIZE_RE.find(url.trim()) ?: return ""
        val scheme = match.groupValues[1].lowercase()
        val authority = match.groupValues[2].lowercase()
        val path = if (match.groupValues[3] == "/") "" else match.groupValues[3]
        val query = match.groupValues[4]
        return "$scheme://$authority$path$query"
    }
}

internal fun webViewCookieCandidates(dataDir: String): List<String> = listOf(
    "$dataDir/app_webview/Default/Network/Cookies",
    "$dataDir/app_webview/Default/Cookies",
    "$dataDir/app_webview/Cookies"
)

internal fun readCookiesFrom(
    cookiesDb: String?,
    readCookies: (String) -> CookieReadResult,
    warnings: MutableList<String>
): CookieReadResult {
    if (cookiesDb.isNullOrBlank()) return CookieReadResult(emptyList())
    return try {
        readCookies(cookiesDb)
    } catch (_: Exception) {
        warnings.add("WebView cookies could not be read.")
        CookieReadResult(emptyList())
    }
}
