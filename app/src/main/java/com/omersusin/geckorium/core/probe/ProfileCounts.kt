package com.omersusin.geckorium.core.probe

import com.omersusin.geckorium.core.capability.TransferCategory
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.DataInputStream

/**
 * Pure helpers of the profile probe: SQL per category, small parsers and the
 * line format between the root process and the app. Only numbers cross the
 * border, never a title, address or user name.
 */
internal object ProfileCounts {

    /** File kinds the probe understands. The names are part of its command line. */
    enum class Kind(
        /** Set when a browser creates the file only together with the first item. Then no file means none. */
        val emptyWithoutFile: TransferCategory? = null
    ) {
        GECKO_PLACES, GECKO_COOKIES, GECKO_TABS,
        GECKO_LOGINS(TransferCategory.PASSWORDS),
        GECKO_ADDRESSES(TransferCategory.ADDRESSES),
        CHROMIUM_HISTORY, CHROMIUM_BOOKMARKS, CHROMIUM_COOKIES, CHROMIUM_LOGINS, CHROMIUM_ADDRESSES, CHROMIUM_TABS
    }

    /** Counting queries. The first one that works on this schema wins. */
    fun queries(kind: Kind): Map<TransferCategory, List<String>> = when (kind) {
        Kind.GECKO_PLACES -> mapOf(
            TransferCategory.HISTORY to listOf(
                "SELECT COUNT(DISTINCT place_id) FROM moz_historyvisits"
            ),
            TransferCategory.BOOKMARKS to listOf("SELECT COUNT(*) FROM moz_bookmarks WHERE type = 1")
        )
        Kind.GECKO_COOKIES -> mapOf(
            TransferCategory.COOKIES to listOf("SELECT COUNT(*) FROM moz_cookies")
        )
        Kind.GECKO_LOGINS -> mapOf(
            TransferCategory.PASSWORDS to listOf(
                "SELECT (SELECT COUNT(*) FROM loginsL WHERE is_deleted = 0) + " +
                    "(SELECT COUNT(*) FROM loginsM WHERE is_overridden = 0)"
            )
        )
        Kind.CHROMIUM_HISTORY -> mapOf(
            TransferCategory.HISTORY to listOf(
                "SELECT COUNT(*) FROM urls WHERE hidden = 0 AND visit_count > 0",
                "SELECT COUNT(*) FROM urls"
            )
        )
        Kind.CHROMIUM_COOKIES -> mapOf(
            TransferCategory.COOKIES to listOf("SELECT COUNT(*) FROM cookies")
        )
        Kind.CHROMIUM_LOGINS -> mapOf(
            TransferCategory.PASSWORDS to listOf("SELECT COUNT(*) FROM logins WHERE blacklisted_by_user = 0")
        )
        Kind.GECKO_ADDRESSES -> mapOf(
            TransferCategory.ADDRESSES to listOf("SELECT COUNT(*) FROM addresses_data")
        )
        // Three layouts, newest first. See ChromiumAddressStore.
        Kind.CHROMIUM_ADDRESSES -> mapOf(
            TransferCategory.ADDRESSES to listOf(
                "SELECT COUNT(*) FROM addresses",
                "SELECT COUNT(*) FROM local_addresses",
                "SELECT COUNT(*) FROM autofill_profiles"
            )
        )
        Kind.GECKO_TABS, Kind.CHROMIUM_TABS, Kind.CHROMIUM_BOOKMARKS -> emptyMap()
    }

    /** Bookmarks JSON of Chromium: counts nodes of type "url" in every root. */
    fun chromiumBookmarks(json: String): Long {
        val roots = JSONObject(json).optJSONObject("roots") ?: return 0
        var count = 0L
        val open = ArrayDeque<JSONObject>()
        for (key in roots.keys()) roots.optJSONObject(key)?.let(open::add)
        while (open.isNotEmpty()) {
            val node = open.removeLast()
            if (node.optString("type") == "url") count++
            val children: JSONArray = node.optJSONArray("children") ?: continue
            for (i in 0 until children.length()) children.optJSONObject(i)?.let(open::add)
        }
        return count
    }

    /** Android Components session file: one tuple per normal tab. */
    fun geckoTabs(json: String): Long =
        JSONObject(json).optJSONArray("sessionStateTuples")?.length()?.toLong() ?: 0

    /** Header of Chromium's `tab_state` file. Private tabs are not counted. */
    fun chromiumTabs(bytes: ByteArray): Long {
        val input = DataInputStream(ByteArrayInputStream(bytes))
        val version = input.readInt()
        if (version < 3) return 0
        val total = input.readInt()
        val private = if (version >= 5) input.readInt() else 0
        return (total - private).coerceAtLeast(0).toLong()
    }

    fun line(category: TransferCategory, count: Long) = "COUNT\t${category.name}\t$count"

    fun parse(output: String): Map<TransferCategory, Long> {
        val result = LinkedHashMap<TransferCategory, Long>()
        for (raw in output.lineSequence()) {
            val parts = raw.trim().split('\t')
            if (parts.size != 3 || parts[0] != "COUNT") continue
            val category = TransferCategory.entries.firstOrNull { it.name == parts[1] } ?: continue
            val count = parts[2].toLongOrNull()?.takeIf { it >= 0 } ?: continue
            result[category] = (result[category] ?: 0) + count
        }
        return result
    }
}
