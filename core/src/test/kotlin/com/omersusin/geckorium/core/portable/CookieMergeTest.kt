package com.omersusin.geckorium.core.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieMergeTest {

    private val now = 1_798_151_400_000L
    private val later = now / 1000 + 86_400

    private fun cookie(
        name: String,
        host: String = ".example.com",
        expires: Long = later,
        used: Long = 100,
        partition: String = ""
    ) = SavedCookie(host, name, "v", "/", expires, secure = true, httpOnly = false, sameSite = SameSite.LAX, lastUsedMillis = used, partition = partition)

    private fun stored(name: String, host: String = ".example.com", used: Long = 100) =
        StoredCookie(1, CookieKey(host, name, "/", ""), used)

    @Test
    fun cookiesThatEndedAreNoLoss() {
        val plan = CookieMerge.plan(listOf(cookie("a"), cookie("b", expires = now / 1000 - 1)), emptyList(), true, now)
        assertEquals(CookieWriteResult(1, 0, 0, expired = 1, invalid = 0, partitioned = 0), plan.result())
    }

    @Test
    fun sessionCookiesGetAMonthAndLongOnesAreCut() {
        val plan = CookieMerge.plan(listOf(cookie("s", expires = 0), cookie("l", expires = later * 3)), emptyList(), true, now)
        assertEquals(listOf(now / 1000 + 30L * 86_400, now / 1000 + 400L * 86_400), plan.add.map { it.expiresSeconds })
    }

    /** Half of one sign-in and half of another one work for neither. */
    @Test
    fun theBrowserThatUsedTheSiteLastWinsForTheWholeSite() {
        val source = listOf(cookie("SID", used = 50), cookie("token", host = "accounts.example.com", used = 60))
        val targetNewer = CookieMerge.plan(source, listOf(stored("SID", used = 90)), true, now)
        assertEquals(CookieWriteResult(1, 0, 1, 0, 0, 0), targetNewer.result())
        val sourceNewer = CookieMerge.plan(source, listOf(stored("SID", used = 55)), true, now)
        assertEquals(CookieWriteResult(1, 1, 0, 0, 0, 0), sourceNewer.result())
    }

    @Test
    fun partitionedCookiesOnlyMoveInsideOneEngine() {
        val bound = cookie("chat", partition = "https://shop.example|1")
        assertEquals(1, CookieMerge.plan(listOf(bound), emptyList(), true, now).result().added)
        assertEquals(1, CookieMerge.plan(listOf(bound), emptyList(), false, now).result().partitioned)
    }

    @Test
    fun rowsThatBrowsersRejectAreLeftOut() {
        assertTrue(CookieMerge.isValid(cookie("a")))
        assertFalse(CookieMerge.isValid(cookie("a").copy(path = "")))
        assertFalse(CookieMerge.isValid(cookie("a").copy(host = "bad host")))
        assertFalse(CookieMerge.isValid(cookie("a").copy(value = "x;y")))
        assertFalse(CookieMerge.isValid(cookie("__Host-a")))
        assertTrue(CookieMerge.isValid(cookie("__Host-a", host = "example.com")))
        assertFalse(CookieMerge.isValid(cookie("__Secure-a").copy(secure = false)))
    }

    @Test
    fun hostsAreGroupedBySite() {
        assertEquals("example.com", CookieMerge.siteOf(".accounts.example.com"))
        assertEquals("example.co.uk", CookieMerge.siteOf("www.example.co.uk"))
        assertEquals("example.com.tr", CookieMerge.siteOf("giris.example.com.tr"))
        assertEquals("abc.de", CookieMerge.siteOf("www.abc.de"))
        assertEquals("127.0.0.1", CookieMerge.siteOf("127.0.0.1"))
        assertEquals("localhost", CookieMerge.siteOf("localhost"))
    }

    @Test
    fun googleSignInIsRecognised() {
        val cookies = listOf(cookie("SID", ".google.com"), cookie("NID", ".google.com"), cookie("SID", ".notgoogle.com"), cookie("HSID", ".google.com.tr"))
        assertEquals(2, GoogleSignIn.count(cookies))
    }
}
