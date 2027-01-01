package com.omersusin.geckorium.core.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChromiumCookieStoreTest {

    private fun cookie(
        host: String = ".example.com",
        secure: Boolean = true,
        scheme: Int = 0
    ) = SavedCookie(
        host = host,
        name = "session",
        value = "v",
        path = "/",
        expiresSeconds = 1_800_000_000,
        secure = secure,
        httpOnly = true,
        sameSite = SameSite.LAX,
        scheme = scheme
    )

    @Test
    fun cromiteHeuristicAppliesToEmptyOrClearedProfiles() {
        assertTrue(ChromiumCookieStore.partitionsAllCookiesByDefault("org.cromite.cromite"))
        assertTrue(ChromiumCookieStore.partitionsAllCookiesByDefault("org.cromite.cromite_beta"))
        assertFalse(ChromiumCookieStore.partitionsAllCookiesByDefault("com.android.chrome"))
        assertFalse(ChromiumCookieStore.partitionsAllCookiesByDefault("org.barebrowser"))
        assertFalse(ChromiumCookieStore.partitionsAllCookiesByDefault(null))
    }

    @Test
    fun existingRowsCanStillSelectOwnSitePartition() {
        assertTrue(ChromiumCookieStore.bindsEveryCookieToOwnSite(ownSiteKeys = 3, emptyKeys = 0))
        assertTrue(ChromiumCookieStore.bindsEveryCookieToOwnSite(ownSiteKeys = 3, emptyKeys = 1))
        assertFalse(ChromiumCookieStore.bindsEveryCookieToOwnSite(ownSiteKeys = 0, emptyKeys = 0))
        assertFalse(ChromiumCookieStore.bindsEveryCookieToOwnSite(ownSiteKeys = 1, emptyKeys = 4))
    }

    @Test
    fun ownSiteKeyUsesSecureSchemeAndRegistrableSite() {
        assertEquals("https://example.com", ChromiumCookieStore.ownKey(cookie(".accounts.example.com")))
        assertEquals("http://example.com", ChromiumCookieStore.ownKey(cookie("www.example.com", secure = false, scheme = 1)))
        assertEquals("https://example.co.uk", ChromiumCookieStore.ownKey(cookie("www.example.co.uk")))
        assertEquals("http://127.0.0.1", ChromiumCookieStore.ownKey(cookie("127.0.0.1", secure = false)))
    }
}
