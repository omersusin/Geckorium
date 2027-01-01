package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.TransferLedger
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.safeFileName
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.GZIPInputStream

/** Files that desktop browsers wrote themselves, see resources/desktop/README.md. */
class DesktopFilesTest {

    @get:Rule val temp = TemporaryFolder()

    private fun bytes(name: String) = checkNotNull(javaClass.getResourceAsStream("/desktop/$name")).use { it.readBytes() }

    private val keyFile: File by lazy {
        temp.newFile("key4.db").apply { writeBytes(GZIPInputStream(bytes("key4.db.gz").inputStream()).readBytes()) }
    }
    private val keys get() = (FirefoxKeys.open(keyFile) as FirefoxKeys.Opened.Ready).keys

    // ---- Passwords of Firefox ---------------------------------------------------

    @Test
    fun `real key4 opens real logins`() {
        val read = FirefoxLoginStore.read(String(bytes("logins.json")), keys)
        assertEquals(0, read.unreadable)
        assertEquals(listOf("ada", "bob"), read.logins.map { it.username })
        assertEquals(listOf("pä$$ ff", "basic-ff"), read.logins.map { it.password })
        assertEquals("Area", read.logins[1].httpRealm)
        assertNull(read.logins[1].formAction)
    }

    @Test
    fun `a wrong primary password is not a damaged file`() {
        assertSame(FirefoxKeys.Opened.WrongPassword, FirefoxKeys.open(keyFile, "wrong"))
        assertSame(FirefoxKeys.Opened.Unreadable, FirefoxKeys.open(temp.newFile("other.db").apply { writeText("not a database") }))
    }

    @Test
    fun `merge adds, changes only older passwords and keeps the rest`() {
        val old = String(bytes("logins.json"))
        val merged = FirefoxLoginStore.merge(
            old, keys, listOf(
                SavedLogin("https://new.example", "ece", "ünlü", formAction = "https://new.example"),
                SavedLogin("https://login.example", "ada", "older", formAction = "https://login.example", changedMillis = 5)
            ), 1_000
        )!!
        assertEquals(1, merged.result.added)
        assertEquals(1, merged.result.keptNewer)
        val back = FirefoxLoginStore.read(merged.json, keys)
        assertEquals(mapOf("ada" to "pä$$ ff", "bob" to "basic-ff", "ece" to "ünlü"), back.logins.associate { it.username to it.password })
        assertNull("a damaged file is never replaced", FirefoxLoginStore.merge("{", keys, back.logins, 0))
    }

    // ---- Tabs ---------------------------------------------------------------------

    @Test
    fun `tabs of both desktop browsers are read`() {
        val firefox = FirefoxSession.read(bytes("sessionstore.jsonlz4"))!!
        val chrome = ChromiumSession.read(bytes("Session_chrome"))!!
        assertTrue(firefox.isNotEmpty())
        assertTrue(chrome.isNotEmpty())
        for (tab in firefox + chrome) assertTrue(tab.url, tab.url.startsWith("http"))
        // The other tab shows chrome://password-manager, and such pages stay behind.
        assertEquals(listOf("/tab2"), chrome.map { it.url.substringAfterLast("8772") })
    }

    @Test
    fun `damaged session files give null and never throw`() {
        val chrome = bytes("Session_chrome")
        for (size in 0 until chrome.size step 97) ChromiumSession.read(chrome.copyOf(size))
        assertNull(ChromiumSession.read(ByteArray(40)))
        val firefox = bytes("sessionstore.jsonlz4")
        assertNull(FirefoxSession.read(firefox.copyOf(firefox.size / 2)))
        assertNull(FirefoxSession.append(ByteArray(30), emptyList(), 0))
    }

    @Test
    fun `added tabs stay next to the old ones and are not doubled`() {
        val old = bytes("sessionstore.jsonlz4")
        val before = FirefoxSession.read(old)!!
        val new = PortableTab("https://a.example/ş", "A", 7)
        val done = FirefoxSession.append(old, listOf(new, before.first()), 9)!!
        assertEquals(1, done.added)
        assertEquals(1, done.alreadyOpen)
        fun facts(tabs: List<PortableTab>) = tabs.map { listOf(it.url, it.title, it.lastAccessMillis) }
        assertEquals(facts(before + new), facts(FirefoxSession.read(done.bytes)!!))
    }

    @Test
    fun `lz4 round trip at the borders of its length fields`() {
        for (size in listOf(1, 14, 15, 16, 269, 270, 271, 70_000)) {
            val data = ByteArray(size) { (it * 31).toByte() }
            assertArrayEquals("$size", data, MozLz4.decode(MozLz4.encode(data)))
        }
        assertNull(MozLz4.decode("plain text, no lz4".toByteArray()))
    }

    // ---- Addresses ---------------------------------------------------------------

    @Test
    fun `addresses are added once and cards stay as they are`() {
        val old = """{"version":1,"addresses":[{"guid":"x","name":"Ada","tel":"+90 555"}],"creditCards":[{"guid":"card"}]}"""
        val new = SavedAddress(name = "Ece", city = "İzmir", country = "TR")
        val done = FirefoxAddressStore.merge(old, listOf(new, FirefoxAddressStore.read(old)!!.first()), 1)!!
        assertEquals(1, done.added)
        assertEquals(listOf("Ada", "Ece"), FirefoxAddressStore.read(done.json)!!.map { it.name })
        assertTrue("\"card\"" in done.json)
        assertEquals(0, FirefoxAddressStore.merge(done.json, listOf(new), 2)!!.added)
        assertNull(FirefoxAddressStore.merge("{", listOf(new), 1))
        assertEquals(emptyList<SavedAddress>(), FirefoxAddressStore.read(null))
    }

    // ---- The log and the ledger ------------------------------------------------------

    @Test
    fun `names that could tell something about a person are hidden`() {
        for (name in listOf("https_example.org_0.localstorage", "addon@name.xpi", "{1ec1f3ab-0000-0000-0000-000000000000}.xpi", "abcdefghijklmnopabcdefghijklmnop"))
            assertEquals("private", safeFileName("/data/x/$name"))
        for (name in listOf("places.sqlite", "Login Data", "key4.db")) assertEquals(name, safeFileName("/data/x/$name/"))
    }

    @Test
    fun `items that were there before are neither moved nor lost`() {
        val ledger = TransferLedger(listOf(TransferCategory.HISTORY))
        ledger.moved(TransferCategory.HISTORY, 1, there = 12)
        ledger.finish(TransferCategory.HISTORY)
        val row = ledger.snapshot().single()
        assertEquals(StepState.DONE, row.state)
        assertEquals(1L to 12L, row.moved to row.there)
    }
}
