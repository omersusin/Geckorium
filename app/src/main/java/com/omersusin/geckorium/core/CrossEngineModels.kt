package com.omersusin.geckorium.core

/** A bookmark read from either engine, with the folder path it lived in. */
data class SourceBookmark(
    val title: String,
    val url: String,
    val path: List<String>,
    val dateAddedMillis: Long
)

/** A URL plus all of its visit timestamps (microseconds since Unix epoch). */
data class SourcePlace(
    val url: String,
    val title: String,
    val visitCount: Int,
    val lastVisitMicros: Long,
    var typed: Boolean,
    val visits: MutableList<Long> = mutableListOf()
)

internal data class ConversionResult(
    val success: Boolean,
    val message: String,
    val warnings: List<String> = emptyList(),
    /** Real counters for the UI. [visits] are history rows, not addresses. */
    val visits: Int = 0,
    val bookmarks: Int = 0,
    val bookmarksSkipped: Int = 0
)

internal data class GeckoData(
    val places: List<SourcePlace>,
    val bookmarks: List<SourceBookmark>
)

internal data class ChromiumData(
    val places: List<SourcePlace>,
    val bookmarks: List<SourceBookmark>
)

/**
 * A restored tab and the timestamp it should keep in the target history.
 * [lastAccessMillis] is Unix milliseconds; 0 means the source did not record
 * a usable time.
 */
internal data class TabVisit(
    val url: String,
    val lastAccessMillis: Long
)

/**
 * A cookie read from either engine. Expiry is Unix seconds (0 = session
 * cookie). SameSite uses the Gecko encoding internally: 0 = none/unset,
 * 1 = lax, 2 = strict.
 */
data class SourceCookie(
    val host: String,
    val name: String,
    val value: String,
    val path: String,
    val expiryEpochSeconds: Long,
    val secure: Boolean,
    val httpOnly: Boolean,
    val sameSite: Int
)

data class CookieReadResult(
    val cookies: List<SourceCookie>,
    val encryptedSkipped: Int = 0,
    /** Hosts whose only cookie value was encrypted and therefore skipped. */
    val encryptedHosts: List<String> = emptyList()
)

internal enum class CookieSkipReason {
    BLANK_FIELDS,
    INVALID_HOST_OR_PATH,
    EXPIRED,
    DUPLICATE,
    WRITE_ERROR
}

internal data class CookieImportCounts(
    val blankFields: Int = 0,
    val invalidHostOrPath: Int = 0,
    val expired: Int = 0,
    val duplicates: Int = 0,
    val writeErrors: Int = 0
) {
    val skippedTotal: Int
        get() = blankFields + invalidHostOrPath + expired + writeErrors

    fun messageFor(imported: Int, targetLabel: String, integrityOk: Boolean): String {
        val counts = if (skippedTotal > 0 || duplicates > 0) {
            " ($skippedTotal skipped: $blankFields blank fields, " +
                "$invalidHostOrPath invalid host or path, $expired expired, " +
                "$writeErrors write errors; $duplicates existing updated)"
        } else {
            ""
        }
        val integrity = if (integrityOk) "" else
            " Warning: cookie database integrity check failed."
        return "Imported $imported cookie(s) into $targetLabel$counts.$integrity"
    }
}

internal data class CookieImportResult(
    val imported: Int,
    val skipped: Int,
    val message: String,
    val counts: CookieImportCounts = CookieImportCounts(),
    val integrityOk: Boolean = true
)
