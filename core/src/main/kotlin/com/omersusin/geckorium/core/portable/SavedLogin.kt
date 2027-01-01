package com.omersusin.geckorium.core.portable

import java.net.IDN
import java.util.Locale

/**
 * One saved password in a form that no browser owns. Every reader produces it
 * and every writer accepts it, so any browser can be the source or the target.
 */
data class SavedLogin(
    /** "https://example.com" or "https://example.com:8443", never with a path. */
    val origin: String,
    val username: String,
    val password: String,
    /** Origin of the form's action. "" means any. Null for HTTP authentication. */
    val formAction: String? = "",
    /** Name of the protected area. Only for HTTP authentication. */
    val httpRealm: String? = null,
    /** Address of the page with the form, when the source knows it. */
    val pageUrl: String = "",
    val usernameField: String = "",
    val passwordField: String = "",
    val timesUsed: Long = 0,
    val createdMillis: Long = 0,
    val lastUsedMillis: Long = 0,
    val changedMillis: Long = 0
) {
    /** Two logins with the same key are the same account. */
    val key: LoginKey get() = LoginKey(origin, httpRealm, username)

    /** Never print a password, a user name or a site, not even in a crash report. */
    override fun toString() = "SavedLogin(***)"
}

data class LoginKey(val origin: String, val httpRealm: String?, val username: String) {
    override fun toString() = "LoginKey(***)"
}

/** A login that is already in the target, with the row id that the store uses. */
class StoredLogin<T>(val row: T, val key: LoginKey, val password: String?, val changedMillis: Long)

/** What a store has to do to take the source's logins over. */
class LoginPlan<T>(
    val add: List<SavedLogin>,
    val change: List<Pair<StoredLogin<T>, SavedLogin>>,
    /** Same account and same password. */
    val same: Int,
    /** The target has a newer password. It stays. */
    val keptNewer: Int
)

object LoginMerge {

    /**
     * The target never loses anything. An account that exists on both sides
     * gets the password that was changed last.
     */
    fun <T> plan(source: List<SavedLogin>, target: List<StoredLogin<T>>): LoginPlan<T> {
        val known = target.groupBy { it.key }
        val add = LinkedHashMap<LoginKey, SavedLogin>()
        val change = ArrayList<Pair<StoredLogin<T>, SavedLogin>>()
        var same = 0
        var keptNewer = 0
        for (login in newestOnly(source)) {
            val rows = known[login.key]
            when {
                rows == null -> add[login.key] = login
                rows.any { it.password == login.password } -> same++
                rows.all { login.changedMillis > it.changedMillis } ->
                    rows.forEach { change.add(it to login) }
                else -> keptNewer++
            }
        }
        return LoginPlan(add.values.toList(), change, same, keptNewer)
    }

    private fun newestOnly(logins: List<SavedLogin>): Collection<SavedLogin> {
        val best = LinkedHashMap<LoginKey, SavedLogin>()
        for (login in logins) {
            val other = best[login.key]
            if (other == null || login.changedMillis > other.changedMillis) best[login.key] = login
        }
        return best.values
    }
}

private val WEB_ORIGIN = Regex("^(https?)://(?:[^/?#@]*@)?([^/?#\\s:]+|\\[[0-9a-fA-F:.]+])(?::(\\d{1,5}))?(?:[/?#].*)?$", RegexOption.IGNORE_CASE)

/**
 * "https://Example.com:443/login?a=b" becomes "https://example.com". Null when
 * the text is not the address of a web page.
 */
fun webOrigin(url: String?): String? {
    val hit = WEB_ORIGIN.find(url?.trim() ?: return null) ?: return null
    val scheme = hit.groupValues[1].lowercase(Locale.ROOT)
    val host = try {
        IDN.toASCII(hit.groupValues[2], IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val port = hit.groupValues[3].toIntOrNull()
    val standard = if (scheme == "https") 443 else 80
    return if (port == null || port == standard) "$scheme://$host" else "$scheme://$host:$port"
}
