package com.omersusin.geckorium.core.portable

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.UUID

/** The JSON file "Bookmarks" of Chromium browsers. */
object ChromiumBookmarks {

    class Merged(val json: String, val result: BookmarkWriteResult)

    /** Null when the text is not a bookmark file. */
    fun read(text: String?): BookmarkTree? {
        val roots = parse(text)?.optJSONObject("roots") ?: return null
        val tree = LinkedHashMap<BookmarkRoot, MutableList<BookmarkNode>>()
        for (key in roots.keys()) {
            val children = roots.optJSONObject(key)?.optJSONArray("children") ?: continue
            tree.getOrPut(rootOf(key)) { ArrayList() }.addAll(nodes(children, 0))
        }
        return BookmarkTree(tree)
    }

    /**
     * Adds [source] to the bookmarks in [target]. Folders with the same name in
     * the same place become one. A page that the folder already has is left out.
     * [target] null or empty means that the browser has no bookmarks yet.
     *
     * Returns null when [target] cannot be read. Never write a new file then:
     * it would delete every bookmark that the user has.
     */
    fun merge(target: String?, source: BookmarkTree, nowMillis: Long): Merged? {
        val file = if (target.isNullOrBlank()) JSONObject() else parse(target) ?: return null
        val roots = file.optJSONObject("roots") ?: JSONObject().also { file.put("roots", it) }
        ROOTS.forEach { root ->
            if (roots.optJSONObject(root.key) == null) {
                roots.put(root.key, folder(root.title, root.id, nowMillis).put("guid", root.guid))
            }
        }
        val writer = Writer(maxId(roots) + 1, nowMillis)
        for ((root, nodes) in source.roots) writer.add(nodes, roots.getJSONObject(keyOf(root)), 0)
        file.put("version", 1)
        // The browser recalculates a missing checksum. A wrong one makes it renumber everything.
        file.remove("checksum")
        file.remove("checksum_sha256")
        return Merged(file.toString(3), BookmarkWriteResult(writer.added, writer.alreadyThere))
    }

    private class Writer(private var nextId: Long, private val nowMillis: Long) {
        var added = 0
        var alreadyThere = 0

        fun add(nodes: List<BookmarkNode>, parent: JSONObject, depth: Int) {
            if (depth > MAX_DEPTH) return
            val children = parent.optJSONArray("children") ?: JSONArray().also { parent.put("children", it) }
            val urls = HashSet<String>()
            val folders = HashMap<String, JSONObject>()
            for (child in children.objects()) {
                if (child.optString("type") == "url") urls.add(child.optString("url"))
                else folders.getOrPut(child.optString("name")) { child }
            }
            var changed = false
            for (node in nodes) {
                when (node) {
                    is SavedBookmark ->
                        if (urls.add(node.url)) {
                            children.put(bookmark(node))
                            added++
                            changed = true
                        } else {
                            alreadyThere++
                        }
                    is BookmarkFolder -> {
                        val folder = folders.getOrPut(node.title) {
                            folder(node.title, nextId++, node.addedMillis.orNow(nowMillis))
                                .also { children.put(it); changed = true }
                        }
                        add(node.children, folder, depth + 1)
                    }
                }
            }
            if (changed) parent.put("date_modified", ChromiumTime.fromMillis(nowMillis).toString())
        }

        private fun bookmark(node: SavedBookmark) = JSONObject()
            .put("date_added", ChromiumTime.fromMillis(node.addedMillis.orNow(nowMillis)).toString())
            .put("date_last_used", "0")
            .put("guid", UUID.randomUUID().toString())
            .put("id", (nextId++).toString())
            .put("name", node.title.ifBlank { node.url })
            .put("type", "url")
            .put("url", node.url)
    }

    private fun nodes(children: JSONArray, depth: Int): List<BookmarkNode> {
        if (depth > MAX_DEPTH) return emptyList()
        return children.objects().mapNotNull { node ->
            val added = ChromiumTime.toMillis(node.optString("date_added").toLongOrNull() ?: 0)
            when (node.optString("type")) {
                "url" -> node.optString("url").takeIf(::isPortableBookmark)
                    ?.let { SavedBookmark(node.optString("name"), it, added) }
                "folder" -> BookmarkFolder(
                    node.optString("name"),
                    node.optJSONArray("children")?.let { nodes(it, depth + 1) }.orEmpty(),
                    added
                )
                else -> null
            }
        }
    }

    private fun folder(title: String, id: Long, addedMillis: Long) = JSONObject()
        .put("children", JSONArray())
        .put("date_added", ChromiumTime.fromMillis(addedMillis).toString())
        .put("date_last_used", "0")
        .put("date_modified", "0")
        .put("guid", UUID.randomUUID().toString())
        .put("id", id.toString())
        .put("name", title)
        .put("type", "folder")

    private fun maxId(roots: JSONObject): Long {
        fun of(node: JSONObject): Long = maxOf(
            node.optString("id").toLongOrNull() ?: 0,
            node.optJSONArray("children")?.objects()?.maxOfOrNull(::of) ?: 0
        )
        return roots.keys().asSequence().mapNotNull { roots.optJSONObject(it) }.maxOfOrNull(::of) ?: 0
    }

    private fun parse(text: String?): JSONObject? = try {
        if (text.isNullOrBlank()) null else JSONObject(text)
    } catch (_: JSONException) {
        null
    }

    private fun JSONArray.objects(): List<JSONObject> = (0 until length()).mapNotNull { optJSONObject(it) }

    private fun Long.orNow(nowMillis: Long) = if (this > 0) this else nowMillis

    private fun rootOf(key: String) = when (key) {
        "bookmark_bar" -> BookmarkRoot.BAR
        "synced" -> BookmarkRoot.MOBILE
        else -> BookmarkRoot.OTHER
    }

    /** Chromium has no bookmarks menu. Its content goes to "Other bookmarks". */
    private fun keyOf(root: BookmarkRoot) = when (root) {
        BookmarkRoot.BAR -> "bookmark_bar"
        BookmarkRoot.MOBILE -> "synced"
        BookmarkRoot.MENU, BookmarkRoot.OTHER -> "other"
    }

    private class Root(val key: String, val title: String, val id: Long, val guid: String)

    /** Fixed ids from components/bookmarks/browser/bookmark_uuids.h. */
    private val ROOTS = listOf(
        Root("bookmark_bar", "Bookmarks bar", 1, "0bc5d13f-2cba-5d74-951f-3f233fe6c908"),
        Root("other", "Other bookmarks", 2, "82b081ec-3dd3-529c-8475-ab6c344590dd"),
        Root("synced", "Mobile bookmarks", 3, "4cf2e351-0e85-532b-bb37-df045d8f8d0f")
    )

    private const val MAX_DEPTH = 64
}
