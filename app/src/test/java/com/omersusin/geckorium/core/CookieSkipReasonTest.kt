package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CookieSkipReasonTest {

    private fun cookie(
        host: String = "example.com",
        name: String = "session",
        path: String = "/",
        expiry: Long = 0L
    ) = SourceCookie(
        host = host,
        name = name,
        value = "value",
        path = path,
        expiryEpochSeconds = expiry,
        secure = true,
        httpOnly = true,
        sameSite = 1
    )

    @Test
    fun splitSkipReasonsWithoutIncludingCookieValues() {
        val now = 1_000L
        assertEquals(
            CookieSkipReason.BLANK_FIELDS,
            CrossEngineConverter.cookieRejectReason(cookie(host = " "), now)
        )
        assertEquals(
            CookieSkipReason.BLANK_FIELDS,
            CrossEngineConverter.cookieRejectReason(cookie(name = ""), now)
        )
        assertEquals(
            CookieSkipReason.INVALID_HOST_OR_PATH,
            CrossEngineConverter.cookieRejectReason(cookie(host = "bad host"), now)
        )
        assertEquals(
            CookieSkipReason.INVALID_HOST_OR_PATH,
            CrossEngineConverter.cookieRejectReason(cookie(path = ""), now)
        )
        assertEquals(
            CookieSkipReason.EXPIRED,
            CrossEngineConverter.cookieRejectReason(cookie(expiry = now - 1), now)
        )
        assertNull(CrossEngineConverter.cookieRejectReason(cookie(expiry = now + 60), now))
        assertNull(CrossEngineConverter.cookieRejectReason(cookie(expiry = 0L), now))
    }

    @Test
    fun messageShowsSeparateReasonCountsAndIntegrityWarning() {
        val counts = CookieImportCounts(
            blankFields = 2,
            invalidHostOrPath = 3,
            expired = 4,
            duplicates = 5,
            writeErrors = 1
        )
        val message = counts.messageFor(10, "Bare Browser", integrityOk = false)

        assertEquals(10, counts.skippedTotal)
        assertTrue(message.contains("Imported 10 cookie(s) into Bare Browser"))
        assertTrue(message.contains("10 skipped: 2 blank fields, 3 invalid host or path, 4 expired, 1 write errors; 5 existing updated"))
        assertTrue(message.contains("integrity check failed"))
        assertFalse(message.contains("value"))
        assertFalse(message.contains("example.com"))
    }

    @Test
    fun cleanImportOmitsSkipBreakdownAndIntegrityWarning() {
        val message = CookieImportCounts().messageFor(7, "Bare Browser", integrityOk = true)
        assertEquals("Imported 7 cookie(s) into Bare Browser.", message)
    }
}
