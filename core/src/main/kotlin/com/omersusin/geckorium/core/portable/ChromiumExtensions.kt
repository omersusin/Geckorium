package com.omersusin.geckorium.core.portable

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Where Chromium registers extensions: "extensions.settings.<id>" in the file
 * Preferences. Checked with Cromite 153.
 *
 * On Windows and macOS these entries are signed. On Android they are not
 * (kPlatformSupportsPreferenceTracking is false there), so an entry can move
 * together with the files of the extension.
 */
object ChromiumExtensions {

    /** Folders inside a profile that belong to one extension. */
    fun folders(id: String): List<String> = listOf(
        "Extensions/$id",
        "Local Extension Settings/$id",
        "Sync Extension Settings/$id",
        "DNR Extension Rules/$id",
        "IndexedDB/chrome-extension_${id}_0.indexeddb.leveldb",
        "IndexedDB/chrome-extension_${id}_0.indexeddb.blob"
    )

    /** What the target must find out again. It has never seen the worker of this extension run. */
    private val OF_ONE_INSTALLATION = listOf(
        "service_worker_registration_info", "has_started_service_worker", "serviceworkerevents", "events",
        "install_time_for_action_metric", "needs_sync", "ack_external", "lastpingday"
    )

    /** Mojom ManifestLocation: from the store, or offered by another app and accepted. */
    private val INSTALLED_BY_USER = setOf(1, 2, 3, 6)

    private val ID = Regex("[a-p]{32}")

    class Extension(val id: String, val name: String, val version: String, val enabled: Boolean, val path: String)

    /** Extensions of the user whose files are inside the profile. */
    fun list(preferences: String?): List<Extension> = entries(preferences).map { (id, entry) ->
        val manifest = entry.optJSONObject("manifest")
        Extension(
            id = id,
            name = manifest?.optString("name").orEmpty().ifBlank { id },
            version = manifest?.optString("version").orEmpty(),
            enabled = isEnabled(entry),
            path = relativePath(entry.optString("path"), id)
        )
    }

    /** A list of reasons today, a number with one bit per reason until 2025, "state" before that. */
    private fun isEnabled(entry: JSONObject): Boolean = when (val reasons = entry.opt("disable_reasons")) {
        is JSONArray -> reasons.length() == 0
        is Number -> reasons.toInt() == 0
        else -> entry.optInt("state", 1) != 0
    }

    private fun entries(preferences: String?): Map<String, JSONObject> {
        val settings = parse(preferences)?.optJSONObject("extensions")?.optJSONObject("settings") ?: return emptyMap()
        return settings.keys().asSequence()
            .filter { ID.matches(it) }
            .mapNotNull { id -> settings.optJSONObject(id)?.let { id to it } }
            .filter { (id, entry) ->
                entry.optInt("location", 1) in INSTALLED_BY_USER && relativePath(entry.optString("path"), id).startsWith("$id/")
            }
            .toMap(LinkedHashMap())
    }

    /** Some versions write the whole path. The part inside "Extensions" is the same everywhere. */
    private fun relativePath(path: String, id: String): String =
        path.indexOf("$id/").let { if (it < 0) path else path.substring(it) }

    /** Preferences of the target with these extensions. An extension that both have is replaced. */
    fun merge(target: String, source: String?, ids: Set<String>): String {
        val result = JSONObject(target)
        val extensions = result.optJSONObject("extensions") ?: JSONObject().also { result.put("extensions", it) }
        val settings = extensions.optJSONObject("settings") ?: JSONObject().also { extensions.put("settings", it) }
        for ((id, entry) in entries(source)) {
            if (id !in ids) continue
            OF_ONE_INSTALLATION.forEach(entry::remove)
            settings.put(id, entry.put("path", relativePath(entry.optString("path"), id)))
        }
        return result.toString()
    }

    private fun parse(json: String?): JSONObject? = try {
        json?.takeIf { it.isNotBlank() }?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }
}
