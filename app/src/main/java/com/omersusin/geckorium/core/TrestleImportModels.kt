package com.omersusin.geckorium.core

import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

data class TrestleImportSummary(
    val settings: Int = 0,
    val history: Int = 0,
    val prefsHistory: Int = 0,
    val backupsAdopted: Int = 0,
    val backupsSkipped: Int = 0
)

enum class TrestleImportError {
    OLD_DATABASE_SNAPSHOT_FAILED,
    OLD_DATABASE_CORRUPT,
    OLD_DATABASE_UNREADABLE,
    BACKUP_ADOPTION_FAILED,
    IMPORT_WRITE_FAILED,
    UNKNOWN
}

sealed class TrestleImportState {
    data object Checking : TrestleImportState()
    data object OldAppMissing : TrestleImportState()
    data object RootRequired : TrestleImportState()
    data object Ready : TrestleImportState()
    data object Importing : TrestleImportState()
    data class Success(
        val summary: TrestleImportSummary,
        val alreadyImported: Boolean
    ) : TrestleImportState()
    data class Failed(val error: TrestleImportError) : TrestleImportState()
    data object Skipped : TrestleImportState()
}

/**
 * Pure parsing and naming rules for the legacy Trestle import. Kept free of
 * Android APIs so the XML parser and safety rules can be unit tested on the JVM.
 */
object TrestleImportPrefs {

    const val LEGACY_PREFS_FILE = "browser_relay_ui.xml"
    private const val MAX_XML_CHARS = 1_000_000
    private val LOCALE_KEY = Regex("(?i)(locale|language)")
    private val BACKUP_NAME = Regex("^backup_\\d{8}_\\d{6}(_safety)?$")

    fun isBackupDirName(name: String): Boolean = BACKUP_NAME.matches(name)

    fun normalizeLocaleTag(raw: String?): String? {
        val tag = raw?.trim()?.lowercase().orEmpty()
            .substringBefore('-')
            .substringBefore('_')
        return tag.takeIf { it == "en" || it == "tr" }
    }

    /**
     * Strictly parses the small SharedPreferences XML subset used by Trestle.
     * Unknown tags are ignored and malformed or oversized input yields an empty
     * map so importer never crashes or follows external entities.
     */
    fun parseSharedPrefs(xml: String): Map<String, Any?> {
        if (xml.isBlank() || xml.length > MAX_XML_CHARS) return emptyMap()
        return try {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = false
            factory.isValidating = false
            factory.isExpandEntityReferences = false
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
            runCatching { factory.setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
            val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
            val root = doc.documentElement ?: return emptyMap()
            if (root.tagName != "map") return emptyMap()
            val out = LinkedHashMap<String, Any?>()
            val nodes = root.childNodes
            for (i in 0 until nodes.length) {
                val element = nodes.item(i) as? Element ?: continue
                val name = element.getAttribute("name").trim()
                if (name.isEmpty() || name.length > 128) continue
                when (element.tagName) {
                    "string" -> {
                        val value = element.getAttribute("value").ifEmpty { element.textContent.orEmpty() }
                        out[name] = value
                    }
                    "int" -> element.getAttribute("value").trim().toIntOrNull()?.let { out[name] = it }
                    "long" -> element.getAttribute("value").trim().toLongOrNull()?.let { out[name] = it }
                    "boolean" -> when (element.getAttribute("value").trim().lowercase()) {
                        "true" -> out[name] = true
                        "false" -> out[name] = false
                    }
                }
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /**
     * Finds an AppCompat locale tag (en/tr only) stored in any copied old
     * preference XML. Values are never logged.
     */
    fun findLocaleTag(files: List<Pair<String, String>>): String? {
        for ((_, xml) in files) {
            val parsed = parseSharedPrefs(xml)
            for ((key, value) in parsed) {
                if (!LOCALE_KEY.containsMatchIn(key)) continue
                val raw = value as? String ?: continue
                normalizeLocaleTag(raw)?.let { return it }
            }
        }
        return null
    }
}
