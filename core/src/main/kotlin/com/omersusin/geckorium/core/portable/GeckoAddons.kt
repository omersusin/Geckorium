package com.omersusin.geckorium.core.portable

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * The files in which a Gecko profile registers its add-ons. Everything here is
 * text in, text out. Checked with Firefox 162.
 *
 * One add-on is spread over five places:
 *  - extensions/<add-on id>.xpi         the program
 *  - extensions.json                    its registration
 *  - extension-preferences.json         the permissions that the user allowed
 *  - storage/default/moz-extension+++<uuid>   its data
 *  - prefs.js                           which uuid belongs to which add-on
 *
 * The uuid is written inside the data files too, so the target has to take over
 * the uuid of the source. Renaming the folder would lose the data.
 */
object GeckoAddons {

    const val FILE = "extensions.json"
    const val PERMISSIONS_FILE = "extension-preferences.json"

    /** Firefox rebuilds this file from [FILE]. While it exists, a new add-on is not seen. */
    const val STARTUP_CACHE = "addonStartup.json.lz4"

    private const val UUIDS = "extensions.webextensions.uuids"
    private const val DATA_IS_IN_IDB = "extensions.webextensions.ExtensionStorageIDB.migrated."

    /** Where add-ons of the user are. All other locations are parts of the browser. */
    private const val USER_LOCATION = "app-profile"

    /** Parts of the browser in old profiles that did not write a location yet. */
    private val PARTS_OF_BROWSER = Regex(".+@mozac\\.org|.+@mozilla\\.org|.+@mozilla\\.com")

    /** Parts of the browser that update themselves between versions and then look like an add-on of the user. */
    private val UPDATED_PARTS = setOf("newtab@mozilla.org")

    class Addon(val id: String, val name: String, val version: String, val active: Boolean, val path: String?)

    /** Add-ons that the user installed. */
    fun list(json: String?): List<Addon> = entries(json).map { (id, entry) ->
        Addon(
            id = id,
            name = entry.optJSONObject("defaultLocale")?.text("name") ?: entry.text("name") ?: id,
            version = entry.text("version").orEmpty(),
            active = entry.optBoolean("active", true),
            path = entry.text("path")
        )
    }

    private fun entries(json: String?): Map<String, JSONObject> {
        val addons = parse(json)?.optJSONArray("addons") ?: return emptyMap()
        return addons.objects().filter(::isUserAddon).associateByTo(LinkedHashMap()) { it.optString("id") }
    }

    private fun isUserAddon(entry: JSONObject): Boolean {
        val id = entry.optString("id")
        val location = entry.text("location")
        return entry.optString("type") == "extension" && id.isNotBlank() &&
            if (location == null) !PARTS_OF_BROWSER.matches(id) else location == USER_LOCATION && id !in UPDATED_PARTS
    }

    /**
     * The registration file of the target with these add-ons of the source. An
     * add-on that both have is replaced, all others stay. [profileDir] is the
     * profile of the target as the browser itself writes it.
     */
    fun merge(target: String?, source: String?, ids: Set<String>, profileDir: String): String {
        val result = parse(target) ?: JSONObject().put("schemaVersion", parse(source)?.opt("schemaVersion"))
        val moved = entries(source).filterKeys { it in ids }
        val kept = result.optJSONArray("addons").orEmpty().objects().filter { it.optString("id") !in moved }
        for ((id, entry) in moved) {
            val path = "$profileDir/extensions/$id.xpi"
            entry.put("path", path)
            entry.put("rootURI", "jar:file://${path.replace("%", "%25").replace(" ", "%20")}!/")
            entry.put("location", USER_LOCATION)
            // The user chose it in Geckorium. Firefox does not have to ask about a stranger.
            entry.put("seen", true)
            entry.put("foreignInstall", false)
        }
        return result.put("addons", JSONArray(kept + moved.values)).toString()
    }

    /** The permissions file of the target with the entries of these add-ons. Null when nothing changes. */
    fun mergePermissions(target: String?, source: String?, ids: Set<String>): String? {
        val from = parse(source) ?: return null
        val moved = ids.filter { from.optJSONObject(it) != null }
        if (moved.isEmpty()) return null
        val result = parse(target) ?: JSONObject()
        for (id in moved) result.put(id, from.getJSONObject(id))
        return result.toString()
    }

    /** Add-on id to the uuid that names its data folders. */
    fun uuids(prefs: Map<String, String>): Map<String, String> {
        val map = parse(PrefsJs.text(prefs[UUIDS])) ?: return emptyMap()
        return map.keys().asSequence().associateWith { map.optString(it) }.filterValues { it.isNotBlank() }
    }

    /** Changes for prefs.js of the target, so that it finds the moved data. */
    fun prefChanges(target: Map<String, String>, source: Map<String, String>, ids: Set<String>): Map<String, String> {
        val moved = uuids(source).filterKeys { it in ids }
        if (moved.isEmpty()) return emptyMap()
        val changes = LinkedHashMap<String, String>()
        changes[UUIDS] = PrefsJs.quote(JSONObject(uuids(target) + moved).toString())
        for (id in ids) source[DATA_IS_IN_IDB + id]?.let { changes[DATA_IS_IN_IDB + id] = it }
        return changes
    }

    private fun parse(json: String?): JSONObject? = try {
        json?.takeIf { it.isNotBlank() }?.let(::JSONObject)
    } catch (_: JSONException) {
        null
    }

    private fun JSONObject.text(name: String): String? =
        if (isNull(name)) null else optString(name).takeIf { it.isNotBlank() }
}

fun JSONArray?.orEmpty(): JSONArray = this ?: JSONArray()

fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }
