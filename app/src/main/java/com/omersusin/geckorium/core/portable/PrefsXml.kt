package com.omersusin.geckorium.core.portable

/** Reads and writes one string in the XML file of Android SharedPreferences. */
object PrefsXml {

    private const val EMPTY =
        "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>\n"

    fun get(xml: String?, name: String): String? {
        val hit = entry(name).find(xml ?: return null) ?: return null
        return unescape(hit.groupValues[1])
    }

    /** Returns the document with [name] set. Everything else stays as it is. */
    fun put(xml: String?, name: String, value: String): String {
        val line = "<string name=\"${escape(name)}\">${escape(value)}</string>"
        val base = xml?.takeIf { it.contains("<map") }
            ?.replace(Regex("<map\\s*/>"), "<map>\n</map>")
            ?: EMPTY
        val old = entry(name)
        if (old.containsMatchIn(base)) return old.replace(base) { line }
        val end = base.lastIndexOf("</map>")
        return base.substring(0, end) + "    $line\n" + base.substring(end)
    }

    private fun entry(name: String) = Regex(
        "<string\\s+name=\"${Regex.escape(escape(name))}\"\\s*(?:/>|>(.*?)</string>)",
        RegexOption.DOT_MATCHES_ALL
    )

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
