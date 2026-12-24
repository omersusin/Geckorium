package com.omersusin.geckorium.root

import com.omersusin.geckorium.core.BrowserPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class RootCommandEncodingTest {

    /** U+0127, U+0227 and U+2027 all end in 0x27, the single quote. */
    @Test
    fun `non latin characters never become a quote`() {
        val hostile = "\u0127; reboot; \u0227 \u2027"
        val command = "printf '%s' " + BrowserPaths.q(hostile)
        val bytes = RootHelper.encodeCommand("", command)
        val quotes = bytes.count { it == '\''.code.toByte() }
        // Two around the format and two around the argument, nothing else.
        assertEquals(4, quotes)
        assertEquals("$command\nexit\n", bytes.toString(Charsets.UTF_8))
    }

    @Test
    fun `namespace prefix is a separate line`() {
        assertEquals("enter\nid\nexit\n", RootHelper.encodeCommand("enter", "id").toString(Charsets.UTF_8))
        assertFalse(RootHelper.encodeCommand("  ", "id").toString(Charsets.UTF_8).startsWith("\n"))
    }
}
