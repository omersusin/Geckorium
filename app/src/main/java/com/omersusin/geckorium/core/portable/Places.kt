package com.omersusin.geckorium.core.portable

/** How a page was opened. */
enum class VisitKind {
    LINK, TYPED, BOOKMARK,

    /** Frames, redirects and downloads. Browsers record them but never list them. */
    HIDDEN
}

/** [raw] is the browser's own visit type. It means something only inside one engine. */
class SavedVisit(val timeMillis: Long, val kind: VisitKind, val raw: Int)

/** A web address with its visits. */
class SavedPage(
    val url: String,
    val title: String,
    val visits: List<SavedVisit>,
    /** Can be higher than visits.size: browsers forget old visits but keep the count. */
    val visitCount: Int = visits.size
) {
    override fun toString() = "SavedPage(***)"
}

/** The top folders that every browser has under some name. */
enum class BookmarkRoot { BAR, MENU, OTHER, MOBILE }

sealed interface BookmarkNode {
    val title: String
    val addedMillis: Long
}

class SavedBookmark(
    override val title: String,
    val url: String,
    override val addedMillis: Long
) : BookmarkNode {
    override fun toString() = "SavedBookmark(***)"
}

class BookmarkFolder(
    override val title: String,
    val children: List<BookmarkNode>,
    override val addedMillis: Long
) : BookmarkNode {
    override fun toString() = "BookmarkFolder(${children.size})"
}

class BookmarkTree(val roots: Map<BookmarkRoot, List<BookmarkNode>>) {
    val bookmarkCount: Int get() = roots.values.sumOf { count(it) }
    val isEmpty: Boolean get() = bookmarkCount == 0

    private fun count(nodes: List<BookmarkNode>): Int = nodes.sumOf {
        when (it) {
            is SavedBookmark -> 1
            is BookmarkFolder -> count(it.children)
        }
    }

    companion object {
        val EMPTY = BookmarkTree(emptyMap())
    }
}

/** What one database merge did. */
data class HistoryWriteResult(val pages: Int, val visits: Int)
data class BookmarkWriteResult(val added: Int, val alreadyThere: Int)

/**
 * Web pages can go anywhere. "about:", "chrome://" and extension pages belong
 * to one browser.
 */
internal fun isPortablePage(url: String): Boolean =
    url.length <= MAX_URL && WEB.any { url.startsWith(it, ignoreCase = true) } &&
        url.none { it.isWhitespace() || it.isISOControl() }

/** A bookmark may also be a small script (a bookmarklet). */
internal fun isPortableBookmark(url: String): Boolean =
    isPortablePage(url) || (url.startsWith("javascript:", ignoreCase = true) && url.length <= MAX_SCRIPT)

private val WEB = listOf("https://", "http://", "ftp://")
private const val MAX_URL = 8_192
private const val MAX_SCRIPT = 65_536
