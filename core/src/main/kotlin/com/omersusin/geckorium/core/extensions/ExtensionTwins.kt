package com.omersusin.geckorium.core.extensions

import com.omersusin.geckorium.core.capability.EngineKind
import java.net.URLEncoder

/**
 * Which add-on for Firefox is which extension for Chromium. Every store uses
 * ids of its own, and names differ too, so this comes from a list:
 * `resources/geckorium/extension_ids.tsv`. Its base is the official list of Mozilla.
 *
 * Nothing is looked up online. Which extensions a person uses is private.
 */
class ExtensionTwins(text: String) {

    private class Pair(val kind: String, val chromium: String, val gecko: String)

    private val pairs = text.lineSequence()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { it.split('\t') }
        .filter { it.size >= 3 }
        .map { Pair(it[0], it[1], it[2]) }
        .toList()

    /** The same extension for the other engine. Its settings can move. */
    fun twin(id: String): String? = pairs.firstOrNull { it.kind != INSTEAD && (it.gecko == id || it.chromium == id) }
        ?.let { if (it.gecko == id) it.chromium else it.gecko }

    /** The page in the store of [target], or a search when no pair is known. */
    fun storeUrl(id: String, name: String, target: EngineKind, phone: Boolean = true): String {
        val firefoxStore = if (phone) "$FIREFOX_STORE/android" else "$FIREFOX_STORE/firefox"
        if (target == EngineKind.GECKO) {
            val gecko = pairs.firstOrNull { it.chromium == id }?.gecko ?: id.takeIf { !CHROMIUM_ID.matches(it) }
            return if (gecko != null) "$firefoxStore/addon/${encode(gecko)}/" else "$firefoxStore/search/?q=${encode(name)}"
        }
        val chromium = pairs.firstOrNull { it.gecko == id && it.kind != GONE }?.chromium ?: id.takeIf { CHROMIUM_ID.matches(it) }
        return if (chromium != null) "$CHROME_STORE/detail/$chromium" else "$CHROME_STORE/search/${encode(name)}"
    }

    private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

    companion object {
        /** The extension still works where it is installed, but its page in the Chrome Web Store is gone. */
        private const val GONE = "gone"

        /** Another extension of the same author that does the same job. Only good for a link. */
        private const val INSTEAD = "instead"

        private const val FIREFOX_STORE = "https://addons.mozilla.org"
        private const val CHROME_STORE = "https://chromewebstore.google.com"
        private val CHROMIUM_ID = Regex("[a-p]{32}")

        /** The list that is built into this module. */
        fun load(): ExtensionTwins = ExtensionTwins(
            checkNotNull(ExtensionTwins::class.java.getResourceAsStream("/geckorium/extension_ids.tsv")) { "List is missing" }
                .bufferedReader().use { it.readText() }
        )
    }
}
