package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.sql.ContentValues
import com.omersusin.geckorium.core.sql.SqlDb
import java.io.File

/**
 * The "Cookies" database of Chromium browsers. Works on a copy. Checked with
 * schema 18 (Chrome 113, plain values) and 24 (Cromite 153, sealed values).
 */
object ChromiumCookieStore {

    private const val TABLE = "cookies"
    private const val PRIORITY_MEDIUM = 1
    private const val PORT_UNKNOWN = -1

    fun read(file: File, cipher: ChromiumCipher = ChromiumCrypto): CookieReadResult = open(file, SqlDb.OPEN_READONLY).use { db ->
        if (!columns(db, TABLE).containsAll(listOf("host_key", "name"))) return CookieReadResult(emptyList())
        val schema = chromiumSchema(db)
        val cookies = ArrayList<SavedCookie>()
        var unreadable = 0
        db.rawQuery("SELECT * FROM $TABLE", null).use { c ->
            while (c.moveToNext()) {
                val host = c.text("host_key").orEmpty()
                val sealed = c.blob("encrypted_value")
                val value = c.text("value").orEmpty().ifEmpty {
                    if (sealed == null || sealed.isEmpty()) "" else cipher.decryptCookie(sealed, host, schema)
                }
                if (value == null) {
                    unreadable++
                    continue
                }
                val expires = ChromiumTime.toMillis(c.long("expires_utc")) / 1000
                cookies.add(
                    SavedCookie(
                        host = host,
                        name = c.text("name").orEmpty(),
                        value = value,
                        path = c.text("path").orEmpty(),
                        expiresSeconds = if (c.getColumnIndex("has_expires") >= 0 && c.long("has_expires") == 0L) 0 else expires,
                        secure = c.long("is_secure") != 0L,
                        httpOnly = c.long("is_httponly") != 0L,
                        sameSite = when (if (c.getColumnIndex("samesite") < 0) -1 else c.long("samesite").toInt()) {
                            0 -> SameSite.NONE
                            1 -> SameSite.LAX
                            2 -> SameSite.STRICT
                            else -> SameSite.UNSET
                        },
                        createdMillis = ChromiumTime.toMillis(c.long("creation_utc")),
                        lastUsedMillis = ChromiumTime.toMillis(c.long("last_access_utc")),
                        scheme = c.long("source_scheme").toInt(),
                        partition = partitionOf(host, c.text("top_frame_site_key").orEmpty(), c.long("has_cross_site_ancestor"))
                    )
                )
            }
        }
        CookieReadResult(cookies, unreadable)
    }

    fun merge(
        file: File,
        cookies: List<SavedCookie>,
        sameEngine: Boolean,
        nowMillis: Long,
        bindEveryCookieToOwnSite: Boolean = false,
        cipher: ChromiumCipher = ChromiumCrypto
    ): CookieWriteResult =
        open(file, SqlDb.OPEN_READWRITE).use { db ->
            val table = Table(db, TABLE)
            check(table.columns.containsAll(listOf("host_key", "name", "value"))) { "Not a cookie database" }
            val schema = chromiumSchema(db)
            val stored = ArrayList<StoredCookie>()
            var sealed = 0
            var plain = 0
            var ownKeys = 0
            var noKeys = 0
            db.rawQuery("SELECT rowid AS id, * FROM $TABLE", null).use { c ->
                while (c.moveToNext()) {
                    if (c.blob("encrypted_value")?.isNotEmpty() == true) sealed++
                    else if (!c.text("value").isNullOrEmpty()) plain++
                    val host = c.text("host_key").orEmpty()
                    val topSite = c.text("top_frame_site_key").orEmpty()
                    val partition = partitionOf(host, topSite, c.long("has_cross_site_ancestor"))
                    if (topSite.isEmpty()) noKeys++ else if (partition.isEmpty()) ownKeys++
                    stored.add(
                        StoredCookie(
                            c.long("id"),
                            CookieKey(host, c.text("name").orEmpty(), c.text("path").orEmpty(), partition),
                            ChromiumTime.toMillis(c.long("last_access_utc"))
                        )
                    )
                }
            }
            // Do what this browser does. An empty database gives no hint, but its version does.
            val seal = if (sealed + plain == 0) schema >= ChromiumCipher.HOST_HASH_SCHEMA else sealed > 0
            val bindOwnSite = bindEveryCookieToOwnSite ||
                bindsEveryCookieToOwnSite(ownKeys, noKeys)
            val plan = CookieMerge.plan(cookies, stored, sameEngine, nowMillis)

            fun row(cookie: SavedCookie) = ContentValues().apply {
                val value = cookie.value
                put("host_key", cookie.host)
                put("name", cookie.name)
                put("value", if (seal) "" else value)
                put("encrypted_value", if (seal) cipher.encryptCookie(value, cookie.host, schema) else ByteArray(0))
                put("path", cookie.path)
                put("expires_utc", ChromiumTime.fromMillis(cookie.expiresSeconds * 1000))
                put("has_expires", 1)
                put("is_persistent", 1)
                put("is_secure", if (cookie.secure) 1 else 0)
                put("is_httponly", if (cookie.httpOnly) 1 else 0)
                put("creation_utc", ChromiumTime.fromMillis(cookie.createdMillis.takeIf { it > 0 } ?: nowMillis))
                put("last_access_utc", ChromiumTime.fromMillis(cookie.lastUsedMillis.takeIf { it > 0 } ?: nowMillis))
                put("last_update_utc", ChromiumTime.fromMillis(nowMillis))
                put("priority", PRIORITY_MEDIUM)
                put(
                    "samesite",
                    when (cookie.sameSite) {
                        // Chromium ignores "None" without "Secure".
                        SameSite.NONE -> if (cookie.secure) 0 else -1
                        SameSite.LAX -> 1
                        SameSite.STRICT -> 2
                        SameSite.UNSET -> -1
                    }
                )
                put("source_scheme", schemeOf(cookie))
                put("source_port", PORT_UNKNOWN)
                val (topSite, ancestor) = when {
                    cookie.partition.isNotEmpty() -> cookie.partition.split('|').let { it[0] to it[1].toInt() }
                    // Cromite deletes rows without a partition key on startup. Bind
                    // each imported first-party cookie to its own site even when the
                    // target profile is new or was cleared and has no rows to inspect.
                    bindOwnSite -> ownKey(cookie) to 0
                    else -> "" to 0
                }
                put("top_frame_site_key", topSite)
                put("has_cross_site_ancestor", ancestor)
            }

            db.write {
                for (cookie in plan.add) table.insert(row(cookie))
                for ((old, cookie) in plan.update) table.update(old.id, row(cookie))
            }
            plan.result()
        }

    /**
     * Existing rows tell whether this profile already partitions all cookies
     * by the top-level site. An empty database cannot tell, so a known
     * partitioning browser is named explicitly.
     */
    fun bindsEveryCookieToOwnSite(ownSiteKeys: Int, emptyKeys: Int): Boolean =
        ownSiteKeys > emptyKeys

    fun partitionsAllCookiesByDefault(packageName: String?): Boolean =
        packageName.orEmpty().startsWith(CROMITE_PACKAGE_PREFIX)

    /** Empty for a cookie that a site uses for itself. */
    private fun partitionOf(host: String, topSite: String, ancestor: Long): String = when {
        topSite.isEmpty() -> ""
        CookieMerge.siteOf(topSite.substringAfter("://")) == CookieMerge.siteOf(host) -> ""
        else -> "$topSite|$ancestor"
    }

    /** The site of the cookie in the form that Chromium compares, scheme included. A wrong scheme hides the cookie. */
    fun ownKey(cookie: SavedCookie): String {
        val http = when (schemeOf(cookie)) {
            1 -> true
            2 -> false
            else -> CookieMerge.isLocal(cookie.host)
        }
        return (if (http) "http://" else "https://") + CookieMerge.siteOf(cookie.host)
    }

    /** 0 means unknown, and Chromium then accepts the cookie on both schemes. */
    fun schemeOf(cookie: SavedCookie): Int = if (cookie.secure) 2 else cookie.scheme.takeIf { it in 1..2 } ?: 0

    private const val CROMITE_PACKAGE_PREFIX = "org.cromite."
}
