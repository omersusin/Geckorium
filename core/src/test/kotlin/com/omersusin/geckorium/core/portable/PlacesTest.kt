package com.omersusin.geckorium.core.portable

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlacesTest {

    private val now = 1_798_151_400_000L

    /** Rows that Firefox 162 wrote itself. */
    @Test
    fun urlHashMatchesFirefox() {
        assertEquals(125508086501344L, PlacesFormat.urlHash("http://localhost:8770/p/11"))
        assertEquals(125509075872694L, PlacesFormat.urlHash("http://localhost:8770/login"))
        assertEquals(125508255226131L, PlacesFormat.urlHash("http://localhost:8770/welcome"))
    }

    @Test
    fun originIsSplitLikeFirefox() {
        fun parts(url: String) = PlacesFormat.originOf(url).let { listOf(it.prefix, it.host, it.reversedHost) }
        assertEquals(listOf("http://", "localhost:8770", "0778:tsohlacol."), parts("http://localhost:8770/p/11"))
        assertEquals(listOf("https://", "example.com", "moc.elpmaxe."), parts("https://me:pw@example.com?x=/a@b"))
        assertEquals(listOf("https://", "example.com", "moc.elpmaxe."), parts("https://example.com"))
    }

    @Test
    fun frecencyPrefersRecentAndTypedPages() {
        fun visit(daysAgo: Long, kind: VisitKind = VisitKind.LINK) = SavedVisit(now - daysAgo * 86_400_000L, kind, 0)
        assertEquals(100L, PlacesFormat.frecency(listOf(visit(1)), 1, false, now))
        assertEquals(10L, PlacesFormat.frecency(listOf(visit(400)), 1, false, now))
        assertEquals(2000L, PlacesFormat.frecency(listOf(visit(1, VisitKind.TYPED)), 1, false, now))
        assertEquals(140L, PlacesFormat.frecency(emptyList(), 0, true, now))
        assertEquals(300L, PlacesFormat.frecency(listOf(visit(1), visit(2), visit(3)), 3, false, now))
    }

    @Test
    fun internalPagesStayBehindButBookmarkletsMove() {
        assertTrue(isPortablePage("https://example.com/a?b=c"))
        assertFalse(isPortablePage("chrome://settings"))
        assertFalse(isPortablePage("about:config"))
        assertFalse(isPortablePage("https://exa mple.com"))
        assertTrue(isPortableBookmark("javascript:(() => alert(1))()"))
        assertFalse(isPortableBookmark("place:sort=8"))
    }

    // ---- Chromium bookmarks ------------------------------------------------

    private val target = """
        {"checksum":"x","roots":{
          "bookmark_bar":{"children":[
             {"date_added":"13442624915027108","guid":"a","id":"9","name":"News","type":"folder","children":[
                {"date_added":"13442624915027108","guid":"b","id":"12","name":"One","type":"url","url":"https://one.example/"}]}],
             "guid":"0bc5d13f-2cba-5d74-951f-3f233fe6c908","id":"1","name":"Bookmarks bar","type":"folder"},
          "other":{"children":[],"id":"2","name":"Other","type":"folder"},
          "synced":{"children":[],"id":"3","name":"Mobile","type":"folder"}},"version":1}
    """.trimIndent()

    private fun tree(vararg roots: Pair<BookmarkRoot, List<BookmarkNode>>) = BookmarkTree(mapOf(*roots))
    private fun mark(title: String, url: String) = SavedBookmark(title, url, now)

    @Test
    fun foldersMergeAndKnownPagesAreNotRepeated() {
        val source = tree(
            BookmarkRoot.BAR to listOf(
                BookmarkFolder("News", listOf(mark("One", "https://one.example/"), mark("Two", "https://two.example/")), now)
            ),
            BookmarkRoot.MENU to listOf(mark("Menu", "https://menu.example/"))
        )
        val merged = ChromiumBookmarks.merge(target, source, now)!!
        assertEquals(BookmarkWriteResult(added = 2, alreadyThere = 1), merged.result)
        val root = JSONObject(merged.json)
        assertFalse(root.has("checksum"))
        val bar = root.getJSONObject("roots").getJSONObject("bookmark_bar").getJSONArray("children")
        assertEquals("one folder, not two", 1, bar.length())
        assertEquals(2, bar.getJSONObject(0).getJSONArray("children").length())
        assertEquals(1, root.getJSONObject("roots").getJSONObject("other").getJSONArray("children").length())

        val again = ChromiumBookmarks.merge(merged.json, source, now)!!
        assertEquals("a second run adds nothing", BookmarkWriteResult(0, 3), again.result)
    }

    @Test
    fun newIdsNeverCollide() {
        val merged = ChromiumBookmarks.merge(target, tree(BookmarkRoot.MOBILE to listOf(mark("A", "https://a.example/"))), now)!!
        val added = JSONObject(merged.json).getJSONObject("roots").getJSONObject("synced").getJSONArray("children").getJSONObject(0)
        assertEquals("13", added.getString("id"))
        assertEquals(now, ChromiumTime.toMillis(added.getString("date_added").toLong()))
    }

    @Test
    fun aDamagedFileIsNeverReplaced() {
        assertNull(ChromiumBookmarks.merge("{\"roots\":{\"bookmark_bar\":", tree(BookmarkRoot.BAR to listOf(mark("A", "https://a.example/"))), now))
        assertNotNull(ChromiumBookmarks.merge(null, tree(BookmarkRoot.BAR to listOf(mark("A", "https://a.example/"))), now))
        assertNull(ChromiumBookmarks.read("not json"))
    }

    @Test
    fun readingKeepsFoldersAndOrder() {
        val read = ChromiumBookmarks.read(target)!!
        assertEquals(1, read.bookmarkCount)
        val folder = read.roots.getValue(BookmarkRoot.BAR).single() as BookmarkFolder
        assertEquals("News", folder.title)
        assertEquals("https://one.example/", (folder.children.single() as SavedBookmark).url)
    }
}
