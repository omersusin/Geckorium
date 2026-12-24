package com.omersusin.geckorium.core.portable

import java.security.SecureRandom
import java.util.Base64
import java.util.Locale
import kotlin.math.ceil

/** Small calculations that Firefox does for each row of places.sqlite. */
internal object PlacesFormat {

    /** mozilla::places::HashURL. Firefox finds a page only through this number. */
    fun urlHash(url: String): Long {
        val colon = url.take(50).indexOf(':')
        val hash = hashString(url)
        return if (colon > 0) ((hashString(url.substring(0, colon)) and 0xFFFF) shl 32) + hash else hash
    }

    private fun hashString(value: String): Long {
        val bytes = value.toByteArray(Charsets.UTF_8)
        var hash = 0L
        for (i in 0 until minOf(bytes.size, MAX_HASHED)) {
            val rotated = ((hash shl 5) or (hash ushr 27)) and UINT
            hash = (GOLDEN_RATIO * (rotated xor (bytes[i].toLong() and 0xFF))) and UINT
        }
        return hash
    }

    class Origin(val prefix: String, val host: String) {
        val reversedHost: String get() = host.lowercase(Locale.ROOT).reversed() + "."
    }

    /** Splits an address like split_after_prefix and split_after_host_and_port in application-services. */
    fun originOf(url: String): Origin {
        val colon = url.indexOf(':')
        val end = when {
            colon < 0 -> 0
            url.startsWith("//", colon + 1) -> colon + 3
            else -> colon + 1
        }
        val rest = url.substring(end)
        val authority = rest.substring(0, rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it })
        return Origin(url.substring(0, end), authority.substringAfterLast('@'))
    }

    /**
     * How often and how recently a page was used. Firefox calculates this only
     * for pages that it opens itself. Without a value, moved pages never show up
     * as top sites and come last in the address bar.
     */
    fun frecency(visits: List<SavedVisit>, visitCount: Int, bookmarked: Boolean, nowMillis: Long): Long {
        val recent = visits.sortedByDescending { it.timeMillis }.take(10)
        if (recent.isEmpty()) return if (bookmarked) 140 else 0
        val points = recent.sumOf { visit ->
            val bonus = when (visit.kind) {
                VisitKind.LINK -> 100
                VisitKind.TYPED -> 2000
                VisitKind.BOOKMARK -> 75
                VisitKind.HIDDEN -> 0
            } + if (bookmarked) 75 else 0
            weight((nowMillis - visit.timeMillis) / DAY) * (bonus / 100.0)
        }
        return ceil(visitCount * points / recent.size).toLong()
    }

    private fun weight(days: Long): Int = when {
        days <= 4 -> 100
        days <= 14 -> 70
        days <= 31 -> 50
        days <= 90 -> 30
        else -> 10
    }

    /** 12 characters, like every guid that Firefox makes. */
    fun newGuid(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(9).also(random::nextBytes))

    private val random = SecureRandom()
    private const val GOLDEN_RATIO = 0x9E3779B9L
    private const val UINT = 0xFFFFFFFFL
    private const val MAX_HASHED = 1500
    private const val DAY = 86_400_000L
}
