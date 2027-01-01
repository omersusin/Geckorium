package com.omersusin.geckorium.core.parcel

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.portable.BookmarkFolder
import com.omersusin.geckorium.core.portable.BookmarkRoot
import com.omersusin.geckorium.core.portable.BookmarkTree
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.SameSite
import com.omersusin.geckorium.core.portable.SavedAddress
import com.omersusin.geckorium.core.portable.SavedBookmark
import com.omersusin.geckorium.core.portable.SavedCookie
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.portable.SavedPage
import com.omersusin.geckorium.core.portable.SavedVisit
import com.omersusin.geckorium.core.portable.VisitKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class ParcelTest {

    private val password = "correct horse".toCharArray()

    private fun seal(parcel: Parcel) = ByteArrayOutputStream().also { SealedFile.write(parcel, password, it, rounds = 1_000) }.toByteArray()

    private fun reason(work: () -> Unit): ParcelException.Reason? = try {
        work()
        null
    } catch (e: ParcelException) {
        e.reason
    }

    @Test
    fun `everything survives the way through a file`() {
        val back = SealedFile.read(ByteArrayInputStream(seal(sample())), password)
        val old = sample()
        assertEquals(old.counts, back.counts)
        assertEquals("Brave", back.source.label)
        assertEquals(EngineKind.CHROMIUM, back.source.engine)
        assertEquals(old.cookies, back.cookies)
        assertEquals(old.logins, back.logins)
        assertEquals(old.addresses, back.addresses)
        assertEquals(old.extensions, back.extensions)
        val page = back.pages!![1]
        assertEquals("Ömer\u2028 \"x\"\n", page.title)
        assertEquals(listOf(VisitKind.TYPED, VisitKind.LINK), page.visits.map { it.kind })
        assertEquals(9, page.visitCount)
        val folder = back.bookmarks!!.roots.getValue(BookmarkRoot.BAR)[0] as BookmarkFolder
        assertEquals("https://a.example/", (folder.children[0] as SavedBookmark).url)
        assertEquals(7L, back.tabs!![0].lastAccessMillis)
    }

    @Test
    fun `a category that was not chosen stays null and an empty one stays empty`() {
        val back = SealedFile.read(ByteArrayInputStream(seal(Parcel(source, pages = emptyList()))), password)
        assertTrue(back.pages!!.isEmpty())
        assertNull(back.logins)
        assertEquals(setOf(TransferCategory.PASSWORDS), sample().only(setOf(TransferCategory.PASSWORDS)).counts.keys)
    }

    @Test
    fun `nothing readable is in the file`() {
        val text = String(seal(sample()), Charsets.ISO_8859_1)
        for (word in listOf("a.example", "secret", "manifest", "Brave")) assertFalse(word, word in text)
    }

    @Test
    fun `sizes around a block border`() {
        for (size in listOf(0, 1, 65_535, 65_536, 65_537, 131_072, 200_000)) {
            val data = ByteArray(size) { it.toByte() }
            val key = javax.crypto.spec.SecretKeySpec(ByteArray(32), "AES")
            val out = ByteArrayOutputStream()
            SealedStream.Writer(out, key, ByteArray(7), ByteArray(0)).use { it.write(data) }
            val back = SealedStream.Reader(ByteArrayInputStream(out.toByteArray()), key, ByteArray(7), ByteArray(0)).readBytes()
            assertTrue("$size", data.contentEquals(back))
        }
    }

    @Test
    fun `damage is always noticed`() {
        val many = Parcel(source, pages = List(9_000) { SavedPage("https://$it.example/${java.util.UUID.nameUUIDFromBytes(byteArrayOf(it.toByte(), (it shr 8).toByte()))}", "$it", listOf(SavedVisit(it + 1L, VisitKind.LINK, 0))) })
        val good = seal(many)
        assertTrue(good.size > 2 * 65_552)
        assertEquals(ParcelException.Reason.WRONG_PASSWORD, reason { SealedFile.read(ByteArrayInputStream(good), "wrong password".toCharArray()) })
        assertEquals(ParcelException.Reason.NOT_A_PARCEL, reason { SealedFile.read(ByteArrayInputStream(ByteArray(100)), password) })
        assertEquals(ParcelException.Reason.NOT_A_PARCEL, reason { SealedFile.read(ByteArrayInputStream(ByteArray(3)), password) })
        // One changed byte in the middle, a cut at a block border, a cut inside a block.
        assertEquals(ParcelException.Reason.DAMAGED, reason { SealedFile.read(ByteArrayInputStream(good.copyOf().also { it[90_000]++ }), password) })
        val header = 37
        assertEquals(ParcelException.Reason.WRONG_PASSWORD, reason { SealedFile.read(ByteArrayInputStream(good.copyOf(header + 65_552)), password) })
        assertEquals(ParcelException.Reason.DAMAGED, reason { SealedFile.read(ByteArrayInputStream(good.copyOf(good.size - 5)), password) })
        assertEquals(ParcelException.Reason.NEWER_VERSION, reason { SealedFile.read(ByteArrayInputStream(good.copyOf().also { it[9] = 2 }), password) })
    }

    @Test
    fun `new passwords are long and different`() {
        val one = SealedFile.newPassword()
        assertTrue(one, Regex("([A-Z2-9]{5}-){3}[A-Z2-9]{5}").matches(one))
        assertFalse(one == SealedFile.newPassword())
        try {
            SealedFile.write(sample(), "short".toCharArray(), ByteArrayOutputStream())
            fail()
        } catch (_: IllegalArgumentException) {
        }
    }

    companion object {
        val source = ParcelSource("Brave", EngineKind.CHROMIUM, "Android", 1_700_000_000_000)

        fun sample() = Parcel(
            source,
            pages = listOf(
                SavedPage("https://a.example/", "A", listOf(SavedVisit(5, VisitKind.LINK, 1))),
                SavedPage("https://b.example/?q=ü", "Ömer\u2028 \"x\"\n", listOf(SavedVisit(1, VisitKind.TYPED, 2), SavedVisit(2, VisitKind.LINK, 3)), 9)
            ),
            bookmarks = BookmarkTree(mapOf(BookmarkRoot.BAR to listOf(
                BookmarkFolder("F", listOf(SavedBookmark("A", "https://a.example/", 3)), 2), SavedBookmark("B", "https://b.example/", 4)
            ))),
            cookies = listOf(SavedCookie(".a.example", "sid", "secret", "/", 99, true, true, SameSite.LAX, 1, 2, 2, "p")),
            logins = listOf(
                SavedLogin("https://a.example", "u", "secret", "https://a.example", null, timesUsed = 3, changedMillis = 8),
                SavedLogin("https://b.example", "u", "secret", null, "Area")
            ),
            addresses = listOf(SavedAddress(name = "N", city = "C")),
            tabs = listOf(PortableTab("https://a.example/", "A", 7)),
            extensions = listOf(BrowserExtension("uBlock0@raymondhill.net", "uBlock Origin", "1.60", true))
        )
    }
}
