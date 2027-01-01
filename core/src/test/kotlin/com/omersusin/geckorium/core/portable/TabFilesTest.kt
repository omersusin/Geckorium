package com.omersusin.geckorium.core.portable

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class TabFilesTest {

    private fun list(vararg urls: String, active: Int = 0) = ChromiumTabs.TabList(
        incognito = listOf(ChromiumTabs.Entry(9, "https://private.example/")),
        regular = urls.mapIndexed { i, url -> ChromiumTabs.Entry(i + 1, url) },
        incognitoActive = 0,
        regularActive = active
    )

    @Test
    fun tabListRoundTripsAndKeepsPrivateTabsFirst() {
        val back = ChromiumTabs.parseList(ChromiumTabs.encodeList(list("https://a.example/", "https://ş.example/", active = 1)))!!
        assertEquals(listOf(9), back.incognito.map { it.id })
        assertEquals(listOf("https://a.example/", "https://ş.example/"), back.regular.map { it.url })
        assertEquals(1, back.regularActive)
        assertEquals(0, back.incognitoActive)
    }

    @Test
    fun appendedTabsDoNotStealTheActiveTab() {
        val more = listOf(ChromiumTabs.Entry(20, "https://c.example/"))
        assertEquals(1, ChromiumTabs.append(list("a", "b", active = 1), more).regularActive)
        val first = ChromiumTabs.append(null, more)
        assertEquals(0, first.regularActive)
        assertEquals(-1, first.incognitoActive)
    }

    @Test
    fun unknownListVersionsAreRefused() {
        val bytes = ChromiumTabs.encodeList(list("https://a.example/"))
        bytes[3] = 6
        assertNull(ChromiumTabs.parseList(bytes))
        assertNull(ChromiumTabs.parseList(ByteArray(3)))
    }

    @Test
    fun fileNamesGiveTheId() {
        assertEquals(12, ChromiumTabs.idFromFileName("tab12"))
        assertEquals(12, ChromiumTabs.idFromFileName("flatbufferv1_tab12"))
        assertNull(ChromiumTabs.idFromFileName("tab_state0"))
        assertNull(ChromiumTabs.idFromFileName("cryptonito3"))
    }

    @Test
    fun oneTabRoundTrips() {
        val contents = NavigationState.single("https://a.example/x?y=1", "Başlık 🦎", 1_798_000_000_000L)
        assertEquals("https://a.example/x?y=1" to "Başlık 🦎", NavigationState.current(contents))
        val file = ChromiumTabs.encodeState(7, 1_798_000_000_000L, contents)
        val state = ChromiumTabs.readState("tab7", file)!!
        assertEquals(1_798_000_000_000L, state.timestampMillis)
        assertEquals("Başlık 🦎", state.title)
        assertArrayEquals(contents, state.contents)
    }

    /** The smallest table that follows tab_state.fbs: time in field 2, contents in field 3. */
    @Test
    fun newChromiumFilesAreRead() {
        val contents = NavigationState.single("https://new.example/", "New", 5_000)
        val b = ByteBuffer.allocate(64 + contents.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(0, 20) // root table
        b.putShort(4, 12) // vtable size: header and four fields
        b.putShort(6, 16) // table size
        b.putShort(8, 0).putShort(10, 0) // no parent id, no root id
        b.putShort(12, 8) // time
        b.putShort(14, 4) // contents
        b.putInt(20, 20 - 4) // table to vtable
        b.putInt(24, 40 - 24) // offset of the vector
        b.putLong(28, 1_234L)
        b.putInt(40, contents.size)
        b.position(44)
        b.put(contents)
        val state = ChromiumTabs.readState("flatbufferv1_tab3", b.array())!!
        assertEquals(1_234L, state.timestampMillis)
        assertEquals("https://new.example/", state.url)
        assertNull(ChromiumTabs.readState("flatbufferv1_tab3", ByteArray(2)))
        assertNull(ChromiumTabs.readState("flatbufferv1_tab3", ByteArray(40)))
    }

    @Test
    fun fenixListKeepsItsOwnTabs() {
        val old = JSONObject(
            "{\"version\":2,\"selectedTabId\":\"x\",\"extra\":true,\"sessionStateTuples\":[" +
                "{\"session\":{\"url\":\"https://old.example/\",\"uuid\":\"x\",\"title\":\"Old\",\"lastAccess\":5}," +
                "\"engineSession\":{\"GECKO_STATE\":\"{}\"}}]}"
        ).toString()
        val next = FenixSession.append(old, listOf(PortableTab("https://new.example/", "New", 0)), 99)!!
        val root = JSONObject(next)
        assertEquals("x", root.getString("selectedTabId"))
        assertEquals(true, root.getBoolean("extra"))
        val tabs = FenixSession.read(next)!!
        assertEquals(listOf("Old", "New"), tabs.map { it.title })
        assertEquals("{}", tabs[0].geckoState)
        assertNull(tabs[1].geckoState)
        assertEquals(99L, tabs[1].lastAccessMillis)
    }

    @Test
    fun fenixListOfAnotherVersionIsNotTouched() {
        val tab = listOf(PortableTab("https://a.example/", "A", 1))
        assertNull(FenixSession.append("{\"version\":9,\"sessionStateTuples\":[]}", tab, 1))
        assertNull(FenixSession.append("[]", tab, 1))
        assertEquals(1, FenixSession.read(FenixSession.append(null, tab, 1))!!.size)
    }
}
