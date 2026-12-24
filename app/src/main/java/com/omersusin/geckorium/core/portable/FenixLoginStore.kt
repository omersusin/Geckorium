package com.omersusin.geckorium.core.portable

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.util.Base64

/**
 * databases/logins2.sqlite of Firefox for Android and its forks.
 *
 * loginsL holds local rows, loginsM mirrors the sync server. A row of loginsM
 * is replaced by a row with the same guid in loginsL (is_overridden = 1).
 * The user name and the password are encrypted with [FenixCrypto]. Checked
 * with Firefox 162 (schema 5).
 */
object FenixLoginStore {

    private const val LOCAL = "loginsL"
    private const val MIRROR = "loginsM"
    private const val STATUS_CHANGED = 1
    private const val STATUS_NEW = 2

    /** Old on purpose. Each browser version upgrades an older file by itself. */
    private const val NEW_FILE_SCHEMA = 2

    private const val SHARED_COLUMNS =
        "id INTEGER PRIMARY KEY AUTOINCREMENT, origin TEXT NOT NULL, httpRealm TEXT, " +
            "formActionOrigin TEXT, usernameField TEXT, passwordField TEXT, " +
            "timesUsed INTEGER NOT NULL DEFAULT 0, timeCreated INTEGER NOT NULL, " +
            "timeLastUsed INTEGER, timePasswordChanged INTEGER NOT NULL, secFields TEXT, " +
            "guid TEXT NOT NULL UNIQUE, "

    private val NEW_FILE_SQL = listOf(
        "CREATE TABLE $LOCAL ($SHARED_COLUMNS local_modified INTEGER, " +
            "is_deleted TINYINT NOT NULL DEFAULT 0, sync_status TINYINT NOT NULL DEFAULT 0)",
        "CREATE TABLE $MIRROR ($SHARED_COLUMNS server_modified INTEGER NOT NULL, " +
            "is_overridden TINYINT NOT NULL DEFAULT 0, enc_unknown_fields TEXT)",
        "CREATE INDEX idx_loginsM_is_overridden_origin ON $MIRROR (is_overridden, origin)",
        "CREATE INDEX idx_loginsL_is_deleted_origin ON $LOCAL (is_deleted, origin)",
        "CREATE TABLE loginsSyncMeta (key TEXT PRIMARY KEY, value NOT NULL)"
    )

    private class Row(val table: String, val id: Long, val guid: String)

    /** Makes an empty store for a browser that has never saved a login. */
    fun create(file: File) {
        SQLiteDatabase.openDatabase(
            file.absolutePath, null,
            SQLiteDatabase.CREATE_IF_NECESSARY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
        ).use { db ->
            NEW_FILE_SQL.forEach(db::execSQL)
            db.version = NEW_FILE_SCHEMA
        }
    }

    fun read(file: File, key: ByteArray): LoginReadResult =
        open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
            val logins = ArrayList<SavedLogin>()
            var unreadable = 0
            forEachRow(db, key) { _, login, readable ->
                if (!readable) unreadable++ else if (login.password.isNotEmpty()) logins.add(login)
            }
            LoginReadResult(logins, unreadable)
        }

    /** Rows that exist and rows that [key] can open. */
    fun countReadable(file: File, key: ByteArray?): Pair<Int, Int> =
        open(file, SQLiteDatabase.OPEN_READONLY).use { db ->
            var rows = 0
            var readable = 0
            forEachRow(db, key) { _, _, ok ->
                rows++
                if (ok) readable++
            }
            rows to readable
        }

    fun merge(file: File, key: ByteArray, logins: List<SavedLogin>, nowMillis: Long): LoginWriteResult =
        open(file, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val stored = ArrayList<StoredLogin<Row>>()
            forEachRow(db, key) { row, login, readable ->
                stored.add(StoredLogin(row, login.key, login.password.takeIf { readable }, login.changedMillis))
            }
            val usable = logins.mapNotNull(::fit)
            val plan = LoginMerge.plan(usable, stored)
            db.beginTransaction()
            try {
                for (login in plan.add) db.insertOrThrow(LOCAL, null, newRow(login, key, nowMillis))
                for ((old, login) in plan.change) change(db, old.row, login, key, nowMillis)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            LoginWriteResult(
                added = plan.add.size,
                changed = plan.change.size,
                same = plan.same,
                keptNewer = plan.keptNewer,
                unsupported = logins.size - usable.size
            )
        }

    /**
     * The rules of LoginEntry::check_valid in application-services. Null when
     * Firefox itself would refuse the login.
     */
    internal fun fit(login: SavedLogin): SavedLogin? {
        val origin = webOrigin(login.origin) ?: return null
        if (login.password.isEmpty()) return null
        val realm = login.httpRealm?.takeIf { it.isNotEmpty() }
        val fields = listOf(login.usernameField, login.passwordField, realm.orEmpty())
        if ((fields + login.username + login.password).any { NUL in it }) return null
        if (realm != null && LINE_BREAK.containsMatchIn(realm)) return null
        return login.copy(
            origin = origin,
            httpRealm = realm,
            formAction = if (realm == null) webOrigin(login.formAction).orEmpty() else null,
            usernameField = login.usernameField.takeIf { realm == null && it != "." }.orEmpty()
                .replace(LINE_BREAK, ""),
            passwordField = login.passwordField.takeIf { realm == null }.orEmpty().replace(LINE_BREAK, "")
        )
    }

    private const val NUL = '\u0000'
    private val LINE_BREAK = Regex("[\\r\\n]")

    private inline fun forEachRow(
        db: SQLiteDatabase,
        key: ByteArray?,
        block: (Row, SavedLogin, Boolean) -> Unit
    ) {
        for ((table, alive) in listOf(LOCAL to "is_deleted = 0", MIRROR to "is_overridden = 0")) {
            if (!columns(db, table).containsAll(listOf("secFields", "guid", "origin"))) continue
            db.rawQuery("SELECT * FROM $table WHERE $alive", null).use { c ->
                while (c.moveToNext()) {
                    val secret = key?.let { unseal(it, c.text("secFields")) }
                    val login = SavedLogin(
                        origin = c.text("origin").orEmpty(),
                        username = secret?.first.orEmpty(),
                        password = secret?.second.orEmpty(),
                        formAction = if (c.text("httpRealm") == null) c.text("formActionOrigin").orEmpty() else null,
                        httpRealm = c.text("httpRealm"),
                        usernameField = c.text("usernameField").orEmpty(),
                        passwordField = c.text("passwordField").orEmpty(),
                        timesUsed = c.long("timesUsed"),
                        createdMillis = c.long("timeCreated"),
                        lastUsedMillis = c.long("timeLastUsed"),
                        changedMillis = c.long("timePasswordChanged")
                    )
                    block(Row(table, c.long("id"), c.text("guid").orEmpty()), login, secret != null)
                }
            }
        }
    }

    private fun unseal(key: ByteArray, sealed: String?): Pair<String, String>? = try {
        FenixCrypto.decrypt(key, sealed)?.let(::JSONObject)?.let { it.optString("u") to it.optString("p") }
    } catch (_: JSONException) {
        null
    }

    private fun seal(key: ByteArray, login: SavedLogin): String = FenixCrypto.encrypt(
        key, JSONObject().put("u", login.username).put("p", login.password).toString()
    )

    private fun newRow(login: SavedLogin, key: ByteArray, nowMillis: Long) = ContentValues().apply {
        val created = login.createdMillis.takeIf { it > 0 } ?: nowMillis
        put("guid", newGuid())
        put("origin", login.origin)
        put("httpRealm", login.httpRealm)
        put("formActionOrigin", login.formAction)
        put("usernameField", login.usernameField)
        put("passwordField", login.passwordField)
        put("timesUsed", login.timesUsed.coerceAtLeast(1))
        put("timeCreated", created)
        put("timeLastUsed", login.lastUsedMillis.takeIf { it > 0 } ?: created)
        put("timePasswordChanged", login.changedMillis.takeIf { it > 0 } ?: created)
        put("secFields", seal(key, login))
        put("local_modified", nowMillis)
        put("is_deleted", 0)
        put("sync_status", STATUS_NEW)
    }

    private fun change(db: SQLiteDatabase, row: Row, login: SavedLogin, key: ByteArray, nowMillis: Long) {
        if (row.table == MIRROR) {
            val shared = (columns(db, LOCAL) intersect columns(db, MIRROR)).minus("id").joinToString()
            db.execSQL(
                "INSERT OR IGNORE INTO $LOCAL ($shared, local_modified, is_deleted, sync_status) " +
                    "SELECT $shared, NULL, 0, 0 FROM $MIRROR WHERE guid = ?",
                arrayOf(row.guid)
            )
            db.execSQL("UPDATE $MIRROR SET is_overridden = 1 WHERE guid = ?", arrayOf(row.guid))
        }
        db.execSQL(
            "UPDATE $LOCAL SET secFields = ?, timePasswordChanged = ?, local_modified = ?, " +
                "sync_status = max(sync_status, $STATUS_CHANGED) WHERE guid = ?",
            arrayOf(seal(key, login), login.changedMillis, nowMillis, row.guid)
        )
    }

    /** 12 characters, like every guid that Firefox makes. */
    private fun newGuid(): String = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(9).also { SecureRandom().nextBytes(it) })
}
