package com.omersusin.geckorium.core.portable

import java.util.Locale

enum class SameSite { UNSET, NONE, LAX, STRICT }

/** One cookie in a form that no browser owns. */
data class SavedCookie(
    val host: String,
    val name: String,
    val value: String,
    val path: String,
    /** Unix seconds, 0 for a cookie that ends with the session. */
    val expiresSeconds: Long,
    val secure: Boolean,
    val httpOnly: Boolean,
    val sameSite: SameSite,
    val createdMillis: Long = 0,
    val lastUsedMillis: Long = 0,
    /** Where the cookie was set: 0 unknown, 1 http, 2 https. */
    val scheme: Int = 0,
    /**
     * Not empty for a cookie that works only while its site is embedded in one
     * other site, or that belongs to a container. Written in the words of the
     * browser it came from, so only the same engine understands it.
     */
    val partition: String = ""
) {
    override fun toString() = "SavedCookie(***)"
}

/** What identifies a cookie inside one browser. */
data class CookieKey(val host: String, val name: String, val path: String, val partition: String)

val SavedCookie.key: CookieKey get() = CookieKey(host, name, path, partition)

/** [unreadable] cookies had a value that could not be decrypted. */
data class CookieReadResult(val cookies: List<SavedCookie>, val unreadable: Int = 0)

data class CookieWriteResult(
    val added: Int,
    val updated: Int,
    /** The target used these sites later than the source, so its cookies stay. */
    val keptNewer: Int,
    /** Ended already. Not a loss. */
    val expired: Int,
    /** The target browser would reject them. */
    val invalid: Int,
    /** Bound to an embedding site of the other engine. */
    val partitioned: Int
)

class StoredCookie(val id: Long, val key: CookieKey, val lastUsedMillis: Long)

class CookiePlan(
    val add: List<SavedCookie>,
    val update: List<Pair<StoredCookie, SavedCookie>>,
    val keptNewer: Int,
    val expired: Int,
    val invalid: Int,
    val partitioned: Int
) {
    fun result() = CookieWriteResult(add.size, update.size, keptNewer, expired, invalid, partitioned)
}

object CookieMerge {

    /** Browsers cut longer lifetimes to 400 days, and Chrome drops rows that claim more. */
    private const val LONGEST_SECONDS = 400L * 24 * 60 * 60

    /** A moved login should survive the first restart of the target. */
    private const val SESSION_SECONDS = 30L * 24 * 60 * 60

    /**
     * Decides for each cookie. A sign-in is a set of cookies that belong
     * together. So when both browsers know a site, the one that used it last
     * wins for the whole site. Cookies that only the source has are always added.
     */
    fun plan(
        incoming: List<SavedCookie>,
        stored: List<StoredCookie>,
        sameEngine: Boolean,
        nowMillis: Long
    ): CookiePlan {
        val now = nowMillis / 1000
        var expired = 0
        var invalid = 0
        var partitioned = 0
        val usable = LinkedHashMap<CookieKey, SavedCookie>()
        for (cookie in incoming) {
            when {
                cookie.partition.isNotEmpty() && !sameEngine -> partitioned++
                cookie.expiresSeconds in 1..now -> expired++
                !isValid(cookie) -> invalid++
                else -> usable[cookie.key] = cookie.copy(
                    expiresSeconds = if (cookie.expiresSeconds == 0L) now + SESSION_SECONDS
                    else minOf(cookie.expiresSeconds, now + LONGEST_SECONDS)
                )
            }
        }
        val present = stored.associateBy { it.key }
        val sourceUse = usable.values.groupBy { siteOf(it.host) }.mapValues { (_, c) -> c.maxOf { it.lastUsedMillis } }
        val targetUse = stored.groupBy { siteOf(it.key.host) }.mapValues { (_, c) -> c.maxOf { it.lastUsedMillis } }
        val add = ArrayList<SavedCookie>()
        val update = ArrayList<Pair<StoredCookie, SavedCookie>>()
        var kept = 0
        for (cookie in usable.values) {
            val old = present[cookie.key]
            val site = siteOf(cookie.host)
            when {
                old == null -> add.add(cookie)
                (targetUse[site] ?: 0) > (sourceUse[site] ?: 0) -> kept++
                else -> update.add(old to cookie)
            }
        }
        return CookiePlan(add, update, kept, expired, invalid, partitioned)
    }

    /** The checks that browsers repeat when they load their database. */
    internal fun isValid(cookie: SavedCookie): Boolean {
        val host = cookie.host.removePrefix(".")
        if (host.isEmpty() || cookie.host.any { it.isWhitespace() || it == '/' || it == ':' && '[' !in cookie.host }) return false
        if (!cookie.path.startsWith("/")) return false
        if (cookie.name.isEmpty() && cookie.value.isEmpty()) return false
        if ((cookie.name + cookie.value).any { it == ';' || (it.isISOControl() && it != '\t') }) return false
        if (cookie.name.length + cookie.value.length > 4096) return false
        if (cookie.name.startsWith("__Secure-", true) && !cookie.secure) return false
        if (cookie.name.startsWith("__Host-", true) &&
            (!cookie.secure || cookie.path != "/" || cookie.host.startsWith("."))
        ) {
            return false
        }
        return true
    }

    /**
     * The site that a host belongs to, close enough to group cookies: the last
     * two labels, or three for registries like co.uk and com.tr.
     */
    internal fun siteOf(host: String): String {
        val name = host.trim('.').lowercase(Locale.ROOT)
        if (name.endsWith("]") || name.all { it.isDigit() || it == '.' }) return name
        val labels = name.split('.')
        if (labels.size <= 2) return name
        val keep = if (labels.last().length == 2 && labels[labels.size - 2] in REGISTRIES) 3 else 2
        return labels.takeLast(keep).joinToString(".")
    }

    private val REGISTRIES = setOf(
        "co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "gouv", "gen", "web", "bel", "pol",
        "mil", "k12", "info", "name", "asso", "firm", "nom", "ltd", "plc", "sch", "ind", "biz", "tv", "av", "dr"
    )
}

/**
 * Google keeps its web sign-in in these cookies. The Android account is a
 * different thing and cannot be moved, so the result tells the user to check.
 */
object GoogleSignIn {
    private val NAMES = setOf(
        "SID", "HSID", "SSID", "APISID", "SAPISID", "LSID",
        "__Secure-1PSID", "__Secure-3PSID", "__Secure-1PAPISID", "__Secure-3PAPISID"
    )

    fun count(cookies: List<SavedCookie>): Int = cookies.count {
        it.name in NAMES && CookieMerge.siteOf(it.host).let { site -> site == "youtube.com" || site.startsWith("google.") }
    }
}
