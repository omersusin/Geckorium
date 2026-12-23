package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.source.GenericWebViewSourceAdapter
import com.omersusin.geckorium.core.source.MaglevSourceAdapter
import com.omersusin.geckorium.core.source.OneDmPlusSourceAdapter
import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.core.source.SourceTimestamps
import com.omersusin.geckorium.core.source.SourceUrls
import com.omersusin.geckorium.core.source.SqliteRowReader
import com.omersusin.geckorium.core.source.WebViewSourceAdapters
import com.omersusin.geckorium.core.source.WebViewSourceProfile
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebViewSourceAdaptersTest {

    private class FakeReader(
        private val tables: Map<String, List<Map<String, Any?>>> = emptyMap()
    ) : SqliteRowReader {
        val requestedTables = mutableListOf<String>()

        override fun forEachRow(
            dbPath: String,
            table: String,
            onRow: (Map<String, Any?>) -> Boolean
        ): Boolean {
            requestedTables.add(table)
            val rows = tables[table] ?: return false
            for (row in rows) {
                if (!onRow(row)) break
            }
            return true
        }
    }

    @Test
    fun timestampsNormalizeSecondsMillisecondsAndMicroseconds() {
        val now = 1_800_000_000_000L
        assertEquals(0L, SourceTimestamps.toUnixMillis(null, now))
        assertEquals(0L, SourceTimestamps.toUnixMillis(-5L, now))
        assertEquals(1_700_000_000_000L, SourceTimestamps.toUnixMillis(1_700_000_000_000L, now))
        assertEquals(1_700_000_000_000L, SourceTimestamps.toUnixMillis(1_700_000_000L, now))
        assertEquals(1_700_000_000_000L, SourceTimestamps.toUnixMillis(1_700_000_000_000_000L, now))
        assertEquals(0L, SourceTimestamps.toUnixMillis(100_000_000L, now))
        assertEquals(0L, SourceTimestamps.toUnixMillis(900_000_000_000L, now))
        assertEquals(0L, SourceTimestamps.toUnixMillis(now + 400L * 86_400_000L, now))
        assertEquals(now + 100L * 86_400_000L,
            SourceTimestamps.toUnixMillis(now + 100L * 86_400_000L, now))
    }

    @Test
    fun urlsAreStrictlyValidatedAndNormalizedForDeduplication() {
        assertTrue(SourceUrls.isImportable("https://example.com"))
        assertTrue(SourceUrls.isImportable(" http://example.com/a?b=c#d "))
        assertTrue(SourceUrls.isImportable("https://[::1]/"))
        assertFalse(SourceUrls.isImportable("javascript:alert(1)"))
        assertFalse(SourceUrls.isImportable("ftp://example.com"))
        assertFalse(SourceUrls.isImportable("https:///path"))
        assertFalse(SourceUrls.isImportable("https://exa mple.com"))
        assertFalse(SourceUrls.isImportable("https://"))
        assertFalse(SourceUrls.isImportable("https://example.com/\u0000"))
        assertFalse(SourceUrls.isImportable("https://example.com/" + "a".repeat(4096)))
        assertFalse(SourceUrls.isImportable("file:///sdcard/x"))

        assertEquals("example.com", SourceUrls.hostOf("https://Example.COM:8080/x"))
        assertEquals("host.test", SourceUrls.hostOf("https://user@host.test/x"))
        assertEquals("", SourceUrls.hostOf("not a url"))

        assertEquals("https://example.com", SourceUrls.normalizeKey("HTTPS://Example.COM/"))
        assertEquals("https://example.com/a/", SourceUrls.normalizeKey("https://example.com/a/#frag"))
        assertEquals("https://example.com/a?x=1", SourceUrls.normalizeKey("https://example.com/a?x=1#frag"))
    }

    @Test
    fun maglevReadsPagesTabsBookmarksAndCookies() {
        val now = 1_800_000_000_000L
        val reader = FakeReader(
            mapOf(
                "pages" to listOf(
                    mapOf(
                        "url" to "https://example.com/a",
                        "title" to "  Example   Title ",
                        "first_visited" to 1_700_000_000_000L,
                        "last_visited" to 1_700_000_100_000L,
                        "visits" to 5L
                    ),
                    mapOf(
                        "url" to "javascript:void(0)",
                        "title" to "bad",
                        "first_visited" to 1_700_000_000_000L,
                        "last_visited" to 1_700_000_000_000L,
                        "visits" to 1L
                    ),
                    mapOf(
                        "url" to "https://example.com/no-time",
                        "title" to "bad time",
                        "first_visited" to 0L,
                        "last_visited" to 0L,
                        "visits" to 1L
                    )
                ),
                "tabs" to listOf(
                    mapOf(
                        "url" to "https://two.test/",
                        "title" to "Two",
                        "position" to 2L,
                        "last_active" to 1_700_000_200_000L
                    ),
                    mapOf(
                        "url" to "https://one.test/",
                        "title" to "",
                        "position" to 1L,
                        "last_active" to 1_700_000_150_000L
                    ),
                    mapOf(
                        "url" to "about:blank",
                        "title" to "internal",
                        "position" to 0L,
                        "last_active" to 0L
                    )
                ),
                "storage" to listOf(
                    mapOf("key" to "unrelated", "value" to "{}"),
                    mapOf(
                        "key" to "maglev.browser.bookmarks.v1",
                        "value" to """[
                            {"id":"1","url":"https://Example.com/","title":"  First   page ","addedAt":1700000200000},
                            {"url":"https://example.com","title":"dup","addedAt":1},
                            {"url":"javascript:void(0)","title":"bad"},
                            {"url":"https://two.test/path?x=1#frag","title":"","addedAt":1700000300}
                        ]"""
                    )
                )
            )
        )
        val cookie = SourceCookie(
            host = "example.com",
            name = "sid",
            value = "value",
            path = "/",
            expiryEpochSeconds = 0,
            secure = true,
            httpOnly = true,
            sameSite = 2
        )
        val profile = WebViewSourceProfile(
            adapter = SourceAdapterId.MAGLEV,
            packageName = "com.maglev",
            dataDir = "/data/data/com.maglev",
            historyDb = "/cache/maglev-history.db",
            tabsDb = "/cache/maglev-history.db",
            bookmarksDb = "/cache/storage.db",
            cookiesDb = "/cache/cookies.db"
        )

        val data = MaglevSourceAdapter().read(
            profile = profile,
            rows = reader,
            readCookies = {
                CookieReadResult(
                    cookies = listOf(cookie),
                    encryptedSkipped = 2,
                    encryptedHosts = listOf("encrypted.test")
                )
            },
            nowMillis = now
        )

        assertEquals(1, data.places.size)
        val place = data.places.first()
        assertEquals("https://example.com/a", place.url)
        assertEquals("Example Title", place.title)
        assertEquals(5, place.visitCount)
        assertEquals(1_700_000_100_000_000L, place.lastVisitMicros)
        assertEquals(
            listOf(1_700_000_000_000_000L, 1_700_000_100_000_000L),
            place.visits
        )

        assertEquals(2, data.tabs.size)
        assertEquals("https://one.test/", data.tabs[0].url)
        assertEquals("one.test", data.tabs[0].title)
        assertEquals(1, data.tabs[0].order)
        assertEquals(1_700_000_150_000L, data.tabs[0].lastAccessMillis)
        assertEquals("https://two.test/", data.tabs[1].url)
        assertEquals(2, data.tabs[1].order)
        assertTrue(data.tabs[0].url != "about:blank")

        assertEquals(2, data.bookmarks.size)
        assertEquals("First page", data.bookmarks[0].title)
        assertEquals("https://Example.com/", data.bookmarks[0].url)
        assertEquals(listOf("Mobile Bookmarks"), data.bookmarks[0].path)
        assertEquals(1_700_000_200_000L, data.bookmarks[0].dateAddedMillis)
        assertEquals("two.test", data.bookmarks[1].title)
        assertEquals(1_700_000_300_000L, data.bookmarks[1].dateAddedMillis)

        assertEquals(listOf(cookie), data.cookies)
        assertEquals(2, data.encryptedCookiesSkipped)
        assertEquals(listOf("encrypted.test"), data.encryptedCookieHosts)
        assertTrue(data.warnings.any { it.contains("without a valid timestamp") })
        assertFalse(data.isEmpty)
        assertTrue(reader.requestedTables.containsAll(listOf("pages", "tabs", "storage")))
    }

    @Test
    fun oneDmPlusAggregatesHistoryReadsTabsAndNeverTouchesIncognito() {
        val now = 1_800_000_000_000L
        val reader = FakeReader(
            mapOf(
                "history" to listOf(
                    mapOf(
                        "url" to "https://a.test/1",
                        "title" to "First",
                        "time" to 1_700_000_000L
                    ),
                    mapOf(
                        "url" to "https://a.test/1",
                        "title" to "Second",
                        "time" to 1_700_000_100_000L
                    ),
                    mapOf(
                        "url" to "file:///sdcard/x",
                        "title" to "bad url",
                        "time" to 1_700_000_000_000L
                    ),
                    mapOf(
                        "url" to "https://bad-time.test/",
                        "title" to "bad time",
                        "time" to 0L
                    )
                ),
                "browser_tab_urls" to listOf(
                    mapOf(
                        "tab_id" to 1L,
                        "url" to "https://tab.test/2",
                        "title" to "Second tab",
                        "order_id" to 2L
                    ),
                    mapOf(
                        "tab_id" to 2L,
                        "url" to "https://tab.test/1",
                        "title" to "First tab",
                        "order_id" to 1L
                    ),
                    mapOf(
                        "tab_id" to 3L,
                        "url" to "",
                        "title" to "empty",
                        "order_id" to 0L
                    )
                ),
                "incognito_browser_tab_urls" to listOf(
                    mapOf(
                        "tab_id" to 9L,
                        "url" to "https://private.test/",
                        "title" to "must not be read",
                        "order_id" to 0L
                    )
                )
            )
        )
        val profile = WebViewSourceProfile(
            adapter = SourceAdapterId.ONE_DM_PLUS,
            packageName = "idm.internet.download.manager.plus",
            dataDir = "/data/data/idm.internet.download.manager.plus",
            historyDb = "/cache/historyManager",
            tabsDb = "/cache/download.db",
            cookiesDb = "/cache/cookies.db"
        )

        val data = OneDmPlusSourceAdapter().read(
            profile = profile,
            rows = reader,
            readCookies = { CookieReadResult(emptyList()) },
            nowMillis = now
        )

        assertEquals(1, data.places.size)
        val place = data.places.first()
        assertEquals("https://a.test/1", place.url)
        assertEquals("Second", place.title)
        assertEquals(2, place.visitCount)
        assertEquals(1_700_000_100_000_000L, place.lastVisitMicros)
        assertEquals(
            listOf(1_700_000_000_000_000L, 1_700_000_100_000_000L),
            place.visits
        )

        assertEquals(2, data.tabs.size)
        assertEquals("https://tab.test/1", data.tabs[0].url)
        assertEquals(0L, data.tabs[0].lastAccessMillis)
        assertEquals("https://tab.test/2", data.tabs[1].url)
        assertTrue(data.tabs.none { it.url.contains("private.test") })
        assertTrue(reader.requestedTables.none { it.contains("incognito") })
        assertTrue(data.bookmarks.isEmpty())
        assertTrue(data.warnings.any { it.contains("without a valid timestamp") })
    }

    @Test
    fun genericWebViewOnlyReadsCookiesAndHandlesCookieFailure() {
        val adapter = GenericWebViewSourceAdapter()
        val profile = WebViewSourceProfile(
            adapter = SourceAdapterId.GENERIC,
            packageName = "com.example.webview",
            dataDir = "/data/data/com.example.webview",
            cookiesDb = "/cache/cookies.db"
        )
        val cookie = SourceCookie(
            host = "example.com", name = "a", value = "b", path = "/",
            expiryEpochSeconds = 0, secure = false, httpOnly = false, sameSite = 0
        )
        val data = adapter.read(
            profile = profile,
            rows = FakeReader(),
            readCookies = { CookieReadResult(listOf(cookie)) }
        )
        assertEquals(listOf(cookie), data.cookies)
        assertTrue(data.places.isEmpty())
        assertTrue(data.bookmarks.isEmpty())
        assertTrue(data.tabs.isEmpty())
        assertFalse(data.isEmpty)

        val failed = adapter.read(
            profile = profile,
            rows = FakeReader(),
            readCookies = { throw IllegalStateException("corrupt") }
        )
        assertTrue(failed.isEmpty)
        assertTrue(failed.warnings.any { it.contains("could not be read") })
    }

    @Test
    fun locateUsesOnlyExplicitAdaptersOrOptInGenericPaths() {
        val maglev = MaglevSourceAdapter()
        assertTrue(maglev.matchesPackage("com.maglev"))
        assertFalse(maglev.matchesPackage("com.example"))

        val dataDir = "/data/data/com.maglev"
        val history = "$dataDir/files/SQLite/maglev-history.db"
        val storage = "$dataDir/files/SQLite/ExpoSQLiteStorage"
        val cookies = "$dataDir/app_webview/Default/Cookies"
        val profile = runBlocking {
            maglev.locate("com.maglev", dataDir) { paths ->
                paths.filter { it == history || it == storage || it == cookies }.toSet()
            }
        }
        assertNotNull(profile)
        val located = profile!!
        assertEquals(SourceAdapterId.MAGLEV, located.adapter)
        assertEquals(history, located.historyDb)
        assertEquals(history, located.tabsDb)
        assertEquals(storage, located.bookmarksDb)
        assertEquals(cookies, located.cookiesDb)
        assertNull(
            runBlocking {
                maglev.locate("com.maglev", dataDir) { emptySet() }
            }
        )

        val oneDm = OneDmPlusSourceAdapter()
        val oneDmDir = "/data/data/idm.internet.download.manager.plus"
        val oneDmCookies = "$oneDmDir/app_webview/Default/Network/Cookies"
        val oneDmProfile = runBlocking {
            oneDm.locate("idm.internet.download.manager.plus", oneDmDir) { setOf(oneDmCookies) }
        }
        assertNotNull(oneDmProfile)
        val locatedOneDm = oneDmProfile!!
        assertNull(locatedOneDm.historyDb)
        assertNull(locatedOneDm.tabsDb)
        assertNull(locatedOneDm.bookmarksDb)
        assertEquals(oneDmCookies, locatedOneDm.cookiesDb)

        val generic = WebViewSourceAdapters.GENERIC
        assertFalse(generic.matchesPackage("com.example.webview"))
        val genericDir = "/data/data/com.example.webview"
        val legacyCookies = "$genericDir/app_webview/Default/Cookies"
        val genericProfile = runBlocking {
            generic.locate("com.example.webview", genericDir) { setOf(legacyCookies) }
        }
        assertNotNull(genericProfile)
        val locatedGeneric = genericProfile!!
        assertEquals(legacyCookies, locatedGeneric.cookiesDb)
        assertNull(locatedGeneric.historyDb)
        assertNull(runBlocking { generic.locate("com.example.webview", genericDir) { emptySet() } })

        assertNull(WebViewSourceAdapters.forPackage("com.example.webview"))
        assertEquals(
            SourceAdapterId.ONE_DM_PLUS,
            WebViewSourceAdapters.forPackage("idm.internet.download.manager.plus")?.id
        )
        assertEquals(SourceAdapterId.GENERIC, SourceAdapterId.fromId("generic_webview"))
        assertNull(SourceAdapterId.fromId("unknown_adapter"))
        assertEquals(WebViewSourceAdapters.GENERIC, WebViewSourceAdapters.forId("generic_webview"))
        assertNull(WebViewSourceAdapters.forId("unknown_adapter"))
        assertEquals(3, WebViewSourceAdapters.all.size)
        assertEquals(2, WebViewSourceAdapters.explicit.size)
    }
}
