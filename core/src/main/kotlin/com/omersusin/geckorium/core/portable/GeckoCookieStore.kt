package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.sql.ContentValues
import com.omersusin.geckorium.core.sql.Cursor
import com.omersusin.geckorium.core.sql.SqlDb
import java.io.File

/** cookies.sqlite of Gecko browsers. Works on a copy. Checked with schema 17 (Firefox 162). */
object GeckoCookieStore {

    private const val TABLE = "moz_cookies"
    private const val UNSET = 256

    /** From this schema on, "expiry" counts milliseconds. Before, it counted seconds. */
    private const val MILLIS_SCHEMA = 16

    fun read(file: File): CookieReadResult = open(file, SqlDb.OPEN_READONLY).use { db ->
        val columns = columns(db, TABLE)
        if (!columns.containsAll(listOf("host", "name"))) return CookieReadResult(emptyList())
        // Older versions kept the attribute as the site sent it in a second column.
        val sameSiteColumn = if ("rawSameSite" in columns) "rawSameSite" else "sameSite"
        val millis = userVersion(db) >= MILLIS_SCHEMA
        val cookies = ArrayList<SavedCookie>()
        db.rawQuery("SELECT * FROM $TABLE", null).use { c ->
            while (c.moveToNext()) {
                val secure = c.long("isSecure") != 0L
                cookies.add(
                    SavedCookie(
                        host = c.text("host").orEmpty(),
                        name = c.text("name").orEmpty(),
                        value = c.text("value").orEmpty(),
                        path = c.text("path").orEmpty(),
                        expiresSeconds = c.long("expiry").let { if (millis) it / 1000 else it },
                        secure = secure,
                        httpOnly = c.long("isHttpOnly") != 0L,
                        sameSite = when (c.long(sameSiteColumn).toInt()) {
                            0 -> if (secure) SameSite.NONE else SameSite.UNSET
                            1 -> SameSite.LAX
                            2 -> SameSite.STRICT
                            else -> SameSite.UNSET
                        },
                        createdMillis = c.long("creationTime") / 1000,
                        lastUsedMillis = c.long("lastAccessed") / 1000,
                        // Bits: 1 http, 2 https. A cookie seen on both counts as https.
                        scheme = c.long("schemeMap").toInt().let { if (it and 2 != 0) 2 else it and 1 },
                        partition = partitionOf(c)
                    )
                )
            }
        }
        CookieReadResult(cookies)
    }

    fun merge(file: File, cookies: List<SavedCookie>, sameEngine: Boolean, nowMillis: Long): CookieWriteResult =
        open(file, SqlDb.OPEN_READWRITE).use { db ->
            val table = Table(db, TABLE)
            check(table.columns.containsAll(listOf("host", "name", "value", "expiry"))) { "Not a cookie database" }
            val millis = userVersion(db) >= MILLIS_SCHEMA
            val stored = ArrayList<StoredCookie>()
            db.rawQuery("SELECT * FROM $TABLE", null).use { c ->
                while (c.moveToNext()) {
                    stored.add(
                        StoredCookie(
                            c.long("id"),
                            CookieKey(c.text("host").orEmpty(), c.text("name").orEmpty(), c.text("path").orEmpty(), partitionOf(c)),
                            c.long("lastAccessed") / 1000
                        )
                    )
                }
            }
            val plan = CookieMerge.plan(cookies, stored, sameEngine, nowMillis)

            fun row(cookie: SavedCookie) = ContentValues().apply {
                val sameSite = when (cookie.sameSite) {
                    SameSite.NONE -> 0
                    SameSite.LAX -> 1
                    SameSite.STRICT -> 2
                    SameSite.UNSET -> if ("rawSameSite" in table.columns) 0 else UNSET
                }
                put("originAttributes", cookie.partition.substringBeforeLast('|'))
                put("isPartitionedAttributeSet", if (cookie.partition.endsWith("|1")) 1 else 0)
                put("host", cookie.host)
                put("name", cookie.name)
                put("value", cookie.value)
                put("path", cookie.path)
                put("expiry", if (millis) cookie.expiresSeconds * 1000 else cookie.expiresSeconds)
                put("isSecure", if (cookie.secure) 1 else 0)
                put("isHttpOnly", if (cookie.httpOnly) 1 else 0)
                put("sameSite", sameSite)
                put("rawSameSite", sameSite)
                put("schemeMap", cookie.scheme)
                put("creationTime", (cookie.createdMillis.takeIf { it > 0 } ?: nowMillis) * 1000)
                put("lastAccessed", (cookie.lastUsedMillis.takeIf { it > 0 } ?: nowMillis) * 1000)
                put("updateTime", nowMillis * 1000)
            }

            db.write {
                for (cookie in plan.add) table.insert(row(cookie))
                for ((old, cookie) in plan.update) table.update(old.id, row(cookie))
            }
            plan.result()
        }

    /** "^partitionKey=…" for an embedded site, "^userContextId=…" for a container. */
    private fun partitionOf(c: Cursor): String {
        val attributes = c.text("originAttributes").orEmpty()
        return if (attributes.isEmpty()) "" else "$attributes|${c.long("isPartitionedAttributeSet")}"
    }
}
