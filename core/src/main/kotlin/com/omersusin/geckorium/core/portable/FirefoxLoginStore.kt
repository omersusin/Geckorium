package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.sql.SqlDb
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * The keys in key4.db of desktop Firefox. They encrypt the names and passwords
 * in logins.json. The keys themselves are encrypted with the primary password,
 * which is empty unless the user has set one.
 *
 * Format: security/nss/lib/softoken/{sdb,sftkpwd,lowpbe}.c
 */
class FirefoxKeys private constructor(
    private val keys: Map<String, ByteArray>,
    /** For logins.db, the store of newer versions. Null while the profile has not moved to it. */
    val loginsDbKey: ByteArray?
) {
    /** False when only logins.db can be used. */
    val canUseJson: Boolean get() = keys.isNotEmpty()

    sealed interface Opened {
        class Ready(val keys: FirefoxKeys) : Opened
        object WrongPassword : Opened

        /** The profile never saved a login, so there is no key yet. */
        object NoKey : Opened
        object Unreadable : Opened
    }

    fun decrypt(base64: String): String? = try {
        val value = Der.read(Base64.getDecoder().decode(base64))
        val key = keys[hex(value[0].bytes)]
        if (key == null) null
        else String(crypt(Cipher.DECRYPT_MODE, value[1][0].oid, key, value[1][1].bytes, value[2].bytes), Charsets.UTF_8)
    } catch (_: GeneralSecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    /** Uses the way of [like], an encrypted value of the same file. Without one it uses AES when there is a key for it. */
    fun encrypt(text: String, like: String? = null): String {
        val (id, key) = like?.let(::keyOf) ?: keys.entries.sortedByDescending { it.value.size }.first().toPair()
        val aes = key.size == AES_KEY
        val iv = ByteArray(if (aes) 16 else 8).also(random::nextBytes)
        val oid = if (aes) AES_256_CBC else TRIPLE_DES
        val sealed = crypt(Cipher.ENCRYPT_MODE, oid, key, iv, text.toByteArray(Charsets.UTF_8))
        val idBytes = id.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        return Base64.getEncoder().encodeToString(
            Der.sequence(Der.octets(idBytes), Der.sequence(Der.oid(oid), Der.octets(iv)), Der.octets(sealed))
        )
    }

    private fun keyOf(base64: String): Pair<String, ByteArray>? = try {
        val id = hex(Der.read(Base64.getDecoder().decode(base64))[0].bytes)
        keys[id]?.let { id to it }
    } catch (_: IllegalArgumentException) {
        null
    }

    companion object {
        const val FILE = "key4.db"

        private const val AES_KEY = 32
        private const val AES_256_CBC = "60864801650304012a"
        private const val TRIPLE_DES = "2a864886f70d0307"
        private const val PBES2 = "2a864886f70d01050d"
        private const val PBE_SHA1_3DES = "2a864886f70d010c050103"
        private const val CKK_DES3 = 0x15
        private const val CKK_AES = 0x1F

        /** Name of the key that Firefox makes for logins.db (application-services, NSSKeyManager). */
        private const val LOGINS_DB_KEY = "as-logins-key"
        private val random = SecureRandom()

        fun open(file: File, primaryPassword: String = ""): Opened = try {
            open(file, SqlDb.OPEN_READONLY).use { db ->
                val (salt, check) = db.rawQuery("SELECT item1, item2 FROM metaData WHERE id = 'password'", null).use { c ->
                    if (!c.moveToFirst()) return Opened.NoKey
                    c.getBlob(0)!! to c.getBlob(1)!!
                }
                val password = primaryPassword.toByteArray(Charsets.UTF_8)
                val known = try {
                    String(unwrap(check, salt, password), Charsets.US_ASCII).startsWith("password-check")
                } catch (_: GeneralSecurityException) {
                    false
                }
                if (!known) return Opened.WrongPassword
                val keys = LinkedHashMap<String, ByteArray>()
                var loginsDbKey: ByteArray? = null
                // a11 is CKA_VALUE, a102 is CKA_ID, a100 is CKA_KEY_TYPE, a3 is CKA_LABEL
                db.rawQuery("SELECT a11, a102, a100, a3 FROM nssPrivate WHERE a11 IS NOT NULL", null).use { c ->
                    while (c.moveToNext()) {
                        val type = c.getBlob(2)?.fold(0) { value, b -> (value shl 8) or (b.toInt() and 0xFF) }
                        val size = when (type) {
                            CKK_DES3 -> 24
                            CKK_AES -> AES_KEY
                            else -> continue
                        }
                        val value = unwrap(c.getBlob(0)!!, salt, password)
                        if (value.size < size) continue
                        val label = c.getBlob(3)?.let { String(it, Charsets.UTF_8) }
                        if (label == LOGINS_DB_KEY) loginsDbKey = value.copyOf(size)
                        else c.getBlob(1)?.let { keys[hex(it)] = value.copyOf(size) }
                    }
                }
                if (keys.isEmpty() && loginsDbKey == null) Opened.NoKey else Opened.Ready(FirefoxKeys(keys, loginsDbKey))
            }
        } catch (_: Exception) {
            Opened.Unreadable
        }

        /** Opens one value of key4.db. */
        private fun unwrap(der: ByteArray, globalSalt: ByteArray, password: ByteArray): ByteArray {
            val root = Der.read(der)
            val method = root[0]
            val sealed = root[1].bytes
            val hashed = MessageDigest.getInstance("SHA-1").run {
                update(globalSalt)
                digest(password)
            }
            return when (method[0].oid) {
                PBES2 -> {
                    val derive = method[1][0][1]
                    val key = pbkdf2(hashed, derive[0].bytes, derive[1].number, AES_KEY)
                    // NSS uses the encoded form of the 14 byte value as the 16 byte IV.
                    val iv = method[1][1][1].bytes.let { if (it.size == 14) byteArrayOf(0x04, 0x0E) + it else it }
                    crypt(Cipher.DECRYPT_MODE, AES_256_CBC, key, iv, sealed)
                }
                PBE_SHA1_3DES -> oldPbe(hashed, method[1][0].bytes, sealed)
                else -> throw GeneralSecurityException("Unknown method")
            }
        }

        /** Profiles that were made before Firefox 72. */
        private fun oldPbe(hashed: ByteArray, salt: ByteArray, sealed: ByteArray): ByteArray {
            val padded = salt.copyOf(20)
            val inner = MessageDigest.getInstance("SHA-1").digest(hashed + salt)
            fun mac(vararg parts: ByteArray) = Mac.getInstance("HmacSHA1").run {
                init(SecretKeySpec(inner, "HmacSHA1"))
                parts.forEach(::update)
                doFinal()
            }
            val key = mac(padded, salt) + mac(mac(padded), salt)
            return crypt(Cipher.DECRYPT_MODE, TRIPLE_DES, key.copyOf(24), key.copyOfRange(32, 40), sealed)
        }

        /** Java's own PBKDF2 takes only text, and here the password is a hash. */
        private fun pbkdf2(password: ByteArray, salt: ByteArray, rounds: Int, size: Int): ByteArray {
            require(rounds in 1..10_000_000 && size == 32)
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(password, "HmacSHA256")) }
            var block = mac.doFinal(salt + byteArrayOf(0, 0, 0, 1))
            val out = block.copyOf()
            repeat(rounds - 1) {
                block = mac.doFinal(block)
                for (i in out.indices) out[i] = (out[i].toInt() xor block[i].toInt()).toByte()
            }
            return out
        }

        private fun crypt(mode: Int, oid: String, key: ByteArray, iv: ByteArray, data: ByteArray): ByteArray {
            val name = when (oid) {
                AES_256_CBC -> "AES"
                TRIPLE_DES -> "DESede"
                else -> throw GeneralSecurityException("Unknown cipher")
            }
            return Cipher.getInstance("$name/CBC/PKCS5Padding").run {
                init(mode, SecretKeySpec(key, name), IvParameterSpec(iv))
                doFinal(data)
            }
        }

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    }
}

/**
 * logins.json of desktop Firefox and its forks. Firefox 162 moves it into
 * logins.db at its second start and sets the preference [MOVED]. That file has
 * the format of Firefox for Android, see [FenixLoginStore].
 */
object FirefoxLoginStore {

    const val FILE = "logins.json"
    const val DB_FILE = "logins.db"
    const val MOVED = "signon.storage.rust.active"

    fun read(json: String?, keys: FirefoxKeys): LoginReadResult {
        val logins = ArrayList<SavedLogin>()
        var unreadable = 0
        for (row in rows(parse(json))) toLogin(row, keys)?.let(logins::add) ?: unreadable++
        return LoginReadResult(logins, unreadable)
    }

    class Merged(val json: String, val result: LoginWriteResult)

    /** Null when the file exists but cannot be read. Never write then. */
    fun merge(json: String?, keys: FirefoxKeys, logins: List<SavedLogin>, nowMillis: Long): Merged? {
        val root = if (json.isNullOrBlank()) emptyStore() else parse(json) ?: return null
        val list = root.optJSONArray("logins") ?: JSONArray().also { root.put("logins", it) }
        val rows = rows(root)
        val stored = rows.map { row ->
            val login = toLogin(row, keys)
            StoredLogin(
                row,
                login?.key ?: LoginKey(row.optString("hostname"), row.text("httpRealm"), ""),
                login?.password,
                row.optLong("timePasswordChanged")
            )
        }
        val like = rows.lastOrNull()?.optString("encryptedPassword")
        val usable = logins.filter { it.password.isNotEmpty() && it.origin.isNotEmpty() }
        val plan = LoginMerge.plan(usable, stored)
        var next = maxOf(root.optLong("nextId", 1), rows.maxOfOrNull { it.optLong("id") + 1 } ?: 1)
        for (login in plan.add) list.put(newRow(next++, login, keys, like, nowMillis))
        for ((old, login) in plan.change) old.row
            .put("encryptedPassword", keys.encrypt(login.password, like))
            .put("timePasswordChanged", login.changedMillis)
            .put("syncCounter", old.row.optInt("syncCounter") + 1)
        root.put("nextId", next)
        return Merged(
            root.toString(),
            LoginWriteResult(plan.add.size, plan.change.size, plan.same, plan.keptNewer, logins.size - usable.size)
        )
    }

    private fun newRow(id: Long, login: SavedLogin, keys: FirefoxKeys, like: String?, nowMillis: Long) = JSONObject()
        .put("id", id)
        .put("hostname", login.origin)
        .put("httpRealm", login.httpRealm ?: JSONObject.NULL)
        .put("formSubmitURL", if (login.httpRealm != null) JSONObject.NULL else login.formAction.orEmpty())
        .put("usernameField", login.usernameField)
        .put("passwordField", login.passwordField)
        .put("encryptedUsername", keys.encrypt(login.username, like))
        .put("encryptedPassword", keys.encrypt(login.password, like))
        .put("guid", "{${UUID.randomUUID()}}")
        .put("encType", 1)
        .put("timeCreated", login.createdMillis.takeIf { it > 0 } ?: nowMillis)
        .put("timeLastUsed", login.lastUsedMillis.takeIf { it > 0 } ?: nowMillis)
        .put("timePasswordChanged", login.changedMillis.takeIf { it > 0 } ?: nowMillis)
        .put("timesUsed", login.timesUsed.coerceAtLeast(1))
        .put("syncCounter", 1)
        .put("everSynced", false)
        .put("encryptedUnknownFields", JSONObject.NULL)

    private fun toLogin(row: JSONObject, keys: FirefoxKeys): SavedLogin? {
        val origin = row.optString("hostname").takeIf { it.isNotEmpty() } ?: return null
        val realm = row.text("httpRealm")
        return SavedLogin(
            origin = webOrigin(origin) ?: origin,
            username = keys.decrypt(row.optString("encryptedUsername")) ?: return null,
            password = keys.decrypt(row.optString("encryptedPassword")) ?: return null,
            formAction = if (realm != null) null else row.text("formSubmitURL").orEmpty(),
            httpRealm = realm,
            usernameField = row.optString("usernameField"),
            passwordField = row.optString("passwordField"),
            timesUsed = row.optLong("timesUsed"),
            createdMillis = row.optLong("timeCreated"),
            lastUsedMillis = row.optLong("timeLastUsed"),
            changedMillis = row.optLong("timePasswordChanged")
        )
    }

    private fun emptyStore() = JSONObject()
        .put("nextId", 1).put("logins", JSONArray())
        .put("potentiallyVulnerablePasswords", JSONArray())
        .put("dismissedBreachAlertsByLoginGUID", JSONObject())
        .put("version", 3)

    /** Sync leaves rows that only say "deleted". */
    private fun rows(root: JSONObject?) = root?.optJSONArray("logins").orEmpty().objects().filter { !it.optBoolean("deleted") }

    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else optString(name)

    private fun parse(json: String?): JSONObject? = try {
        json?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }
}
