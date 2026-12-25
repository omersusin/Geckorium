package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles
import org.json.JSONException
import org.json.JSONObject

/**
 * Where Gecko browsers for Android keep the signed-in Mozilla account
 * (AccountStorage.kt in Android Components). Release and Beta write it as plain
 * text. Nightly and debug builds lock it with Android Keystore.
 */
object FirefoxAccountFiles {
    const val KEY = "fxaState"

    /** The plain file. Every browser reads it at the next start, a locked one moves it into its own store. */
    const val STATE = "fxaAppState.xml"
    val PLAIN = listOf(STATE, "fxaStateAC_kp_pre_m.xml")
    val SEALED = listOf("fxaStateAC_kp_post_m.xml", "fxaStateAC.xml")

    /** Things that only make sense together with the account. */
    val COMPANIONS = listOf(
        "FxaDeviceSettingsCache.xml", "SyncAuthInfoCache.xml", "syncPrefs.xml", "syncEngines.xml",
        "sync.logins.prefs.xml", "mozac_feature_accounts_push.xml"
    )

    /** An older account of the target. It would win over [STATE] and has to go. */
    val REPLACED = SEALED + "fxaStateAC_kp_pre_m.xml" + "fxaStatePrefAC.xml"
}

/** [email] is null while the account is locked. It is shown, never logged. */
data class FirefoxAccountState(val found: Boolean = false, val email: String? = null)

/** Finds out whether a browser is signed in. The account itself stays in its file. */
object FirefoxAccountInspector {

    suspend fun inspect(packageName: String, files: RootFiles): FirefoxAccountState {
        val folder = "${BrowserPaths.dataDir(packageName) ?: return FirefoxAccountState()}/shared_prefs"
        val names = FirefoxAccountFiles.PLAIN + FirefoxAccountFiles.SEALED
        val copies = files.pullAll(folder, names, "account_$packageName")
        try {
            return read(names.associateWith { copies[it]?.readText() })
        } finally {
            copies.values.forEach { it.delete() }
        }
    }

    /** An empty value is what Firefox leaves behind when somebody signs out. */
    internal fun read(files: Map<String, String?>): FirefoxAccountState {
        fun state(name: String) = PrefsXml.get(files[name], FirefoxAccountFiles.KEY)?.takeIf { it.isNotBlank() }
        val plain = FirefoxAccountFiles.PLAIN.firstNotNullOfOrNull(::state)
        val sealed = FirefoxAccountFiles.SEALED.any { state(it) != null }
        return FirefoxAccountState(found = plain != null || sealed, email = plain?.let(::email))
    }

    private fun email(state: String): String? = try {
        find(JSONObject(state))
    } catch (_: JSONException) {
        null
    }

    /** The place of the profile inside the state changes between versions. */
    private fun find(node: JSONObject): String? =
        node.optString("email").takeIf { '@' in it }
            ?: node.keys().asSequence().firstNotNullOfOrNull { name -> node.optJSONObject(name)?.let(::find) }
}
