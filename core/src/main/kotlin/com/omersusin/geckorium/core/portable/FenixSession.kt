package com.omersusin.geckorium.core.portable

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/**
 * files/mozilla_components_session_storage_gecko.json: the tab list of Firefox
 * for Android and its forks (android-components, browser-session-storage).
 *
 * A new tab without engine state shows up asleep, keeps its title and its date
 * and loads when the user opens it. Checked with Firefox 162.
 */
object FenixSession {

    const val FILE = "mozilla_components_session_storage_gecko.json"
    private const val VERSION = 2
    private val KNOWN_VERSIONS = 1..VERSION

    /** Null when the text is not a tab list this code knows. */
    fun read(text: String?): List<PortableTab>? {
        val tuples = tuples(parse(text ?: return null) ?: return null)
        return tuples.mapNotNull { tuple ->
            val session = tuple.optJSONObject("session") ?: return@mapNotNull null
            PortableTab(
                url = session.optString("url"),
                title = session.optString("title"),
                lastAccessMillis = session.optLong("lastAccess"),
                geckoState = tuple.optJSONObject("engineSession")
                    ?.optString("GECKO_STATE")?.takeIf { it.isNotEmpty() }
            )
        }
    }

    /**
     * Adds [tabs] to the list. The tab that was selected stays selected. Pass
     * null when the browser has no list yet. Returns null when the existing
     * list has an unknown form; then nobody may overwrite it.
     */
    fun append(text: String?, tabs: List<PortableTab>, nowMillis: Long): String? {
        val root = if (text.isNullOrBlank()) {
            JSONObject().put("version", VERSION).put("sessionStateTuples", JSONArray())
        } else {
            parse(text) ?: return null
        }
        val list = root.getJSONArray("sessionStateTuples")
        for (tab in tabs) list.put(tuple(tab, nowMillis))
        return root.toString()
    }

    private fun tuple(tab: PortableTab, nowMillis: Long): JSONObject {
        val seen = tab.lastAccessMillis.takeIf { it > 0 } ?: nowMillis
        val session = JSONObject()
            .put("url", tab.url)
            .put("uuid", UUID.randomUUID().toString())
            .put("parentUuid", "")
            .put("title", tab.title)
            .put("searchTerm", "")
            .put("readerMode", false)
            .put("lastAccess", seen)
            .put("createdAt", seen)
            .put("lastMediaUrl", "")
            .put("mediaSessionActive", false)
            .put("lastMediaAccess", 0)
            .put("desktopMode", false)
        val engine = JSONObject()
        tab.geckoState?.let { engine.put("GECKO_STATE", it) }
        return JSONObject().put("session", session).put("engineSession", engine)
    }

    private fun parse(text: String): JSONObject? = try {
        JSONObject(text).takeIf {
            it.optInt("version", 1) in KNOWN_VERSIONS && it.optJSONArray("sessionStateTuples") != null
        }
    } catch (_: JSONException) {
        null
    }

    private fun tuples(root: JSONObject): List<JSONObject> {
        val list = root.getJSONArray("sessionStateTuples")
        return (0 until list.length()).mapNotNull(list::optJSONObject)
    }
}
