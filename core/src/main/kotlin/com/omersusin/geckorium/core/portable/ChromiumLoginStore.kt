package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.sql.ContentValues
import com.omersusin.geckorium.core.sql.Cursor
import com.omersusin.geckorium.core.sql.SqlDb
import java.io.File

/** What a store did with the logins of the source. */
data class LoginWriteResult(
    val added: Int,
    val changed: Int,
    val same: Int,
    val keptNewer: Int,
    /** The target cannot hold them: no web address, no password, … */
    val unsupported: Int
)

data class LoginReadResult(val logins: List<SavedLogin>, val unreadable: Int = 0)

/**
 * The "Login Data" database of Chromium browsers.
 *
 * Works on a copy of the file. Columns are read from the file itself, because
 * each Chromium version adds some. Schema versions 33 (Chrome 113) and 43
 * (Cromite 153) were checked on a device.
 */
object ChromiumLoginStore {

    private const val TABLE = "logins"
    private const val SCHEME_FORM = 0
    private const val SCHEME_BASIC = 1
    private const val SCHEME_DIGEST = 2

    fun read(file: File, cipher: ChromiumCipher = ChromiumCrypto): LoginReadResult = open(file, SqlDb.OPEN_READONLY).use { db ->
        if ("signon_realm" !in columns(db, TABLE)) return LoginReadResult(emptyList())
        val logins = ArrayList<SavedLogin>()
        var unreadable = 0
        db.rawQuery("SELECT * FROM $TABLE WHERE blacklisted_by_user = 0", null).use { c ->
            while (c.moveToNext()) {
                // "Sign in with …" entries hold no password.
                if (!c.text("federation_url").isNullOrEmpty()) continue
                val plain = cipher.decrypt(c.blob("password_value"))
                if (plain == null) {
                    unreadable++
                    continue
                }
                if (plain.isEmpty()) continue
                toLogin(c, String(plain, Charsets.UTF_8))?.let(logins::add) ?: unreadable++
            }
        }
        LoginReadResult(logins, unreadable)
    }

    private fun toLogin(c: Cursor, password: String): SavedLogin? {
        val signonRealm = c.text("signon_realm").orEmpty()
        val scheme = c.long("scheme").toInt()
        // Credentials of Android apps use android://<certificate>@<package>/.
        val origin = webOrigin(signonRealm)
            ?: signonRealm.trimEnd('/').takeIf { it.startsWith("android://") }
            ?: return null
        val isForm = scheme == SCHEME_FORM
        if (!isForm && scheme != SCHEME_BASIC && scheme != SCHEME_DIGEST) return null
        return SavedLogin(
            origin = origin,
            username = c.text("username_value").orEmpty(),
            password = password,
            formAction = if (isForm) webOrigin(c.text("action_url")).orEmpty() else null,
            httpRealm = if (isForm) null else signonRealm.removePrefix(origin).removePrefix("/"),
            pageUrl = c.text("origin_url").orEmpty(),
            usernameField = c.text("username_element").orEmpty(),
            passwordField = c.text("password_element").orEmpty(),
            timesUsed = c.long("times_used"),
            createdMillis = ChromiumTime.toMillis(c.long("date_created")),
            lastUsedMillis = ChromiumTime.toMillis(c.long("date_last_used")),
            changedMillis = ChromiumTime.toMillis(
                c.long("date_password_modified").takeIf { it > 0 } ?: c.long("date_created")
            )
        )
    }

    /** True when this copy can take new rows. */
    fun canWrite(file: File): Boolean = open(file, SqlDb.OPEN_READONLY).use { db ->
        columns(db, TABLE).containsAll(
            listOf("origin_url", "username_value", "password_value", "signon_realm", "date_created", "scheme")
        )
    }

    fun merge(
        file: File,
        logins: List<SavedLogin>,
        nowMillis: Long,
        cipher: ChromiumCipher = ChromiumCrypto
    ): LoginWriteResult =
        open(file, SqlDb.OPEN_READWRITE).use { db ->
            val table = Table(db, TABLE)
            val stored = ArrayList<StoredLogin<Long>>()
            db.rawQuery("SELECT * FROM $TABLE WHERE blacklisted_by_user = 0", null).use { c ->
                while (c.moveToNext()) {
                    val plain = cipher.decrypt(c.blob("password_value"))
                    val login = toLogin(c, plain?.let { String(it, Charsets.UTF_8) }.orEmpty()) ?: continue
                    stored.add(StoredLogin(c.long("id"), login.key, plain?.let { login.password }, login.changedMillis))
                }
            }
            val usable = logins.filter { it.password.isNotEmpty() && it.origin.isNotEmpty() }
            val plan = LoginMerge.plan(usable, stored)
            db.write {
                for (login in plan.add) table.insert(toRow(login, nowMillis, cipher))
                for ((old, login) in plan.change) {
                    table.update(old.row, ContentValues().apply {
                        put("password_value", cipher.encrypt(login.password.toByteArray(Charsets.UTF_8)))
                        put("date_password_modified", ChromiumTime.fromMillis(login.changedMillis))
                    })
                }
            }
            LoginWriteResult(
                added = plan.add.size,
                changed = plan.change.size,
                same = plan.same,
                keptNewer = plan.keptNewer,
                unsupported = logins.size - usable.size
            )
        }

    private fun toRow(login: SavedLogin, nowMillis: Long, cipher: ChromiumCipher) = ContentValues().apply {
        val isForm = login.httpRealm == null
        put("origin_url", login.pageUrl.ifEmpty { login.origin + "/" })
        put("action_url", login.formAction?.takeIf { it.isNotEmpty() }?.let { "$it/" }.orEmpty())
        put("username_element", login.usernameField)
        put("username_value", login.username)
        put("password_element", login.passwordField)
        put("password_value", cipher.encrypt(login.password.toByteArray(Charsets.UTF_8)))
        put("submit_element", "")
        put("signon_realm", login.origin + "/" + login.httpRealm.orEmpty())
        put("date_created", ChromiumTime.fromMillis(login.createdMillis.takeIf { it > 0 } ?: nowMillis))
        put("blacklisted_by_user", 0)
        put("scheme", if (isForm) SCHEME_FORM else SCHEME_BASIC)
        put("password_type", 0)
        put("times_used", login.timesUsed)
        put("form_data", ByteArray(0))
        put("display_name", "")
        put("icon_url", "")
        put("federation_url", "")
        put("skip_zero_click", 0)
        put("generation_upload_status", 0)
        put("possible_username_pairs", ByteArray(0))
        put("date_last_used", ChromiumTime.fromMillis(login.lastUsedMillis))
        put("moving_blocked_for", ByteArray(0))
        put("date_password_modified", ChromiumTime.fromMillis(login.changedMillis.takeIf { it > 0 } ?: nowMillis))
    }
}

/** Chromium counts microseconds since 1601-01-01. 0 means "never". */
object ChromiumTime {
    const val EPOCH_OFFSET_MICROS = 11_644_473_600_000_000L

    fun toMillis(micros: Long): Long =
        if (micros <= EPOCH_OFFSET_MICROS) 0 else (micros - EPOCH_OFFSET_MICROS) / 1000

    fun fromMillis(millis: Long): Long = if (millis <= 0) 0 else millis * 1000 + EPOCH_OFFSET_MICROS
}
