package com.omersusin.geckorium.core.portable

/**
 * Reads and changes the XML files of Android SharedPreferences.
 *
 * Changes are made in the text. Whatever this code does not know stays in the
 * file exactly as the browser wrote it.
 */
object PrefsXml {

    private const val EMPTY =
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>\n"
    private val EMPTY_MAP = Regex("<map\\s*/>")

    /** One entry of any type: string, set, boolean, int, long, float or null. */
    private val ENTRY = Regex(
        "<(string|set)\\s+name=\"([^\"]*)\"\\s*(?:/>|>(.*?)</\\1>)" +
            "|<(?:boolean|int|long|float|null)\\s+name=\"([^\"]*)\"[^>]*/>",
        RegexOption.DOT_MATCHES_ALL
    )

    private fun nameOf(hit: MatchResult) = unescape(hit.groupValues[2].ifEmpty { hit.groupValues[4] })

    /** The text stored under [name], or null when there is no such string. */
    fun get(xml: String?, name: String): String? = ENTRY.findAll(xml.orEmpty())
        .firstOrNull { it.groupValues[1] == "string" && nameOf(it) == name }
        ?.let { unescape(it.groupValues[3]) }

    /** Every entry with its whole element, so that a copied value keeps its type. */
    fun entries(xml: String?): Map<String, String> =
        ENTRY.findAll(xml.orEmpty()).associateTo(LinkedHashMap()) { nameOf(it) to it.value }

    fun string(name: String, value: String) = "<string name=\"${escape(name)}\">${escape(value)}</string>"

    fun boolean(name: String, value: Boolean) = "<boolean name=\"${escape(name)}\" value=\"$value\" />"

    /** Returns the document with one string set. */
    fun put(xml: String?, name: String, value: String): String = merge(xml, mapOf(name to string(name, value)))

    /** Returns the document with these entries. The values are elements, see [entries] and [boolean]. */
    fun merge(xml: String?, changes: Map<String, String>): String {
        val left = LinkedHashMap(changes)
        val base = (xml?.takeIf { it.contains("<map") } ?: EMPTY).replace(EMPTY_MAP, "<map>\n</map>")
        val replaced = ENTRY.replace(base) { hit -> left.remove(nameOf(hit)) ?: hit.value }
        val end = replaced.lastIndexOf("</map>")
        return replaced.substring(0, end) + left.values.joinToString("") { "    $it\n" } + replaced.substring(end)
    }

    /** Returns the document without the entries that [drop] names. */
    fun remove(xml: String, drop: (String) -> Boolean): String =
        ENTRY.replace(xml) { hit -> if (drop(nameOf(hit))) "" else hit.value }

    private fun escape(text: String): String = buildString(text.length + 16) {
        for (c in text) {
            when (c) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\n' -> append("&#10;")
                '\r' -> append("&#13;")
                '\t' -> append("&#9;")
                else -> append(c)
            }
        }
    }

    private val ENTITY = Regex("&(#x[0-9a-fA-F]+|#[0-9]+|quot|apos|lt|gt|amp);")

    private fun unescape(text: String): String = ENTITY.replace(text) { hit ->
        when (val name = hit.groupValues[1]) {
            "quot" -> "\""
            "apos" -> "'"
            "lt" -> "<"
            "gt" -> ">"
            "amp" -> "&"
            else -> {
                val code = if (name[1] == 'x') name.drop(2).toInt(16) else name.drop(1).toInt()
                String(Character.toChars(code))
            }
        }
    }
}
