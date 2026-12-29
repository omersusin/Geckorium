package com.omersusin.geckorium.core.portable

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Open tabs in the session files of desktop Chromium browsers ("SNSS").
 *
 * The file is a list of commands. Replaying them gives the tabs that were open
 * when the browser wrote the last command. It is read and never written.
 * Source: components/sessions/core/{command_storage_backend,session_service_commands}.cc
 */
object ChromiumSession {

    private const val SET_TAB_WINDOW = 0
    private const val SET_TAB_INDEX = 2
    private const val UPDATE_NAVIGATION = 6
    private const val SELECT_NAVIGATION = 7
    private const val TAB_CLOSED = 16
    private const val WINDOW_CLOSED = 17
    private const val LAST_ACTIVE = 21

    /** The newest file of a "Sessions" folder. Names are Session_<time>, and a bigger number is newer. */
    fun newestFirst(names: List<String>): List<String> = names
        .filter { it.startsWith("Session_") }
        .sortedByDescending { it.substringAfter('_').toLongOrNull() ?: 0 }

    private class Tab(var window: Int = 0, var position: Int = 0, var selected: Int = -1, var lastActive: Long = 0) {
        val pages = java.util.TreeMap<Int, Pair<String, String>>()
    }

    /** Null when the file has another format or is encrypted (version 5, Chrome 148 and later). */
    fun read(bytes: ByteArray): List<PortableTab>? {
        val file = Reader(bytes)
        if (bytes.size < 8 || String(bytes, 0, 4, Charsets.US_ASCII) != "SNSS") return null
        file.at = 4
        if (file.int() !in setOf(1, 3)) return null
        val tabs = LinkedHashMap<Int, Tab>()
        val closedWindows = HashSet<Int>()
        fun tab(id: Int) = tabs.getOrPut(id) { Tab() }

        while (file.left >= 3) {
            val size = file.short()
            // A browser that was killed can leave half a command at the end.
            if (size == 0 || size > file.left) break
            val end = file.at + size
            val command = file.byte()
            val data = Reader(bytes, file.at, end)
            file.at = end
            try {
                when (command) {
                    SET_TAB_WINDOW -> data.int().let { window -> tab(data.int()).window = window }
                    SET_TAB_INDEX -> tab(data.int()).position = data.int()
                    SELECT_NAVIGATION -> tab(data.int()).selected = data.int()
                    TAB_CLOSED -> tabs.remove(data.int())
                    WINDOW_CLOSED -> closedWindows.add(data.int())
                    LAST_ACTIVE -> {
                        val id = data.int()
                        data.int() // padding of the C++ struct
                        tab(id).lastActive = ChromiumTime.toMillis(data.long())
                    }
                    UPDATE_NAVIGATION -> {
                        data.int() // size of the pickle
                        val id = data.int()
                        val index = data.int()
                        tab(id).pages[index] = data.text8() to data.text16()
                    }
                }
            } catch (_: IndexOutOfBoundsException) {
                continue
            }
        }
        return tabs.values
            .filter { it.window !in closedWindows }
            .sortedWith(compareBy({ it.window }, { it.position }))
            .mapNotNull { tab ->
                val (url, title) = tab.pages[tab.selected] ?: tab.pages.lastEntry()?.value ?: return@mapNotNull null
                PortableTab(url, title, tab.lastActive).takeIf { isMovableUrl(url) }
            }
    }

    private class Reader(private val data: ByteArray, var at: Int = 0, private val end: Int = data.size) {
        val left: Int get() = end - at
        fun byte(): Int = if (at < end) data[at++].toInt() and 0xFF else throw IndexOutOfBoundsException()
        fun short(): Int = byte() or (byte() shl 8)
        fun int(): Int = short() or (short() shl 16)
        fun long(): Long = (int().toLong() and 0xFFFFFFFFL) or (int().toLong() shl 32)
        fun text8() = String(block(int()), Charsets.UTF_8)
        fun text16() = String(block(int() * 2), Charsets.UTF_16LE)

        /** Every value in a pickle starts at a multiple of four bytes. */
        private fun block(size: Int): ByteArray {
            if (size < 0 || size > left) throw IndexOutOfBoundsException()
            return data.copyOfRange(at, at + size).also { at = minOf(end, at + (size + 3 and 3.inv())) }
        }
    }
}

/**
 * sessionstore.jsonlz4 of desktop Firefox and its forks. Firefox writes the
 * file when it closes. While it runs, the newest state is in
 * sessionstore-backups/recovery.jsonlz4.
 */
object FirefoxSession {

    const val FILE = "sessionstore.jsonlz4"
    val READ_ORDER = listOf(FILE, "sessionstore-backups/recovery.jsonlz4", "sessionstore-backups/previous.jsonlz4")

    fun read(bytes: ByteArray?): List<PortableTab>? {
        val root = parse(bytes) ?: return null
        return root.optJSONArray("windows").orEmpty().objects().flatMap { window ->
            window.optJSONArray("tabs").orEmpty().objects().mapNotNull { tab ->
                val pages = tab.optJSONArray("entries").orEmpty().objects()
                if (pages.isEmpty()) return@mapNotNull null
                // "index" counts from one.
                val page = pages[(tab.optInt("index", pages.size) - 1).coerceIn(0, pages.size - 1)]
                val url = page.optString("url")
                PortableTab(url, page.optString("title"), tab.optLong("lastAccessed")).takeIf { isMovableUrl(url) }
            }
        }
    }

    class Appended(val bytes: ByteArray, val added: Int, val alreadyOpen: Int)

    /** Adds the tabs to the first window. Null when [old] exists but cannot be read. */
    fun append(old: ByteArray?, tabs: List<PortableTab>, nowMillis: Long): Appended? {
        val root = if (old == null) JSONObject().put("version", JSONArray(listOf("sessionrestore", 1)))
        else parse(old) ?: return null
        val windows = root.optJSONArray("windows") ?: JSONArray().also { root.put("windows", it) }
        val window = windows.optJSONObject(0) ?: JSONObject().also { windows.put(it) }
        val list = window.optJSONArray("tabs") ?: JSONArray().also { window.put("tabs", it) }
        val open = read(old).orEmpty().mapTo(HashSet()) { it.url }
        var added = 0
        for (tab in tabs) {
            if (!isMovableUrl(tab.url) || !open.add(tab.url)) continue
            list.put(
                JSONObject()
                    .put("entries", JSONArray().put(JSONObject().put("url", tab.url).put("title", tab.title.ifBlank { tab.url })))
                    .put("index", 1)
                    .put("hidden", false)
                    .put("lastAccessed", tab.lastAccessMillis.takeIf { it > 0 } ?: nowMillis)
            )
            added++
        }
        if (window.optInt("selected") !in 1..list.length()) window.put("selected", 1)
        if (!root.has("selectedWindow")) root.put("selectedWindow", 1)
        return Appended(MozLz4.encode(root.toString().toByteArray()), added, tabs.size - added)
    }

    private fun parse(bytes: ByteArray?): JSONObject? = try {
        bytes?.let(MozLz4::decode)?.let { JSONObject(String(it, Charsets.UTF_8)) }
    } catch (_: JSONException) {
        null
    }
}
