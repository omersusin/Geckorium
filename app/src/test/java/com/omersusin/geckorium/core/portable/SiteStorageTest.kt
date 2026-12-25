package com.omersusin.geckorium.core.portable

import org.iq80.snappy.Snappy
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** LevelDB folders of Chromium and structured clones of Firefox. */
class SiteStorageTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun db(name: String, vararg rows: Pair<String, String>): File = File(temp.root, name).also { folder ->
        LevelDb.open(folder).use { db -> rows.forEach { (k, v) -> db.put(k.toByteArray(), v.toByteArray()) } }
    }

    private fun read(folder: File): Map<String, String> = LevelDb.open(folder).use { db ->
        db.iterator().use { rows ->
            rows.seekToFirst()
            rows.asSequence().associate { String(it.key) to String(it.value) }
        }
    }

    @Test
    fun websitesThatTheTargetKnowsKeepTheirState() {
        val source = db(
            "source", "VERSION" to "1", "META:https://a.example" to "m", "_https://a.example\u0000\u0001k" to "from source",
            "META:https://b.example" to "m", "METAACCESS:https://b.example" to "t", "_https://b.example\u0000\u0001k" to "new",
            "_chrome://settings\u0000\u0001k" to "internal",
            "_chrome-extension://abcdefghijklmnop\u0000\u0001k" to "extension",
            "_extension://other\u0000\u0001k" to "extension"
        )
        val target = db("target", "META:https://a.example" to "m", "_https://a.example\u0000\u0001own" to "stays")
        assertEquals(1, LevelDb.mergeLocalStorage(source, target))
        val now = read(target)
        assertEquals("stays", now["_https://a.example\u0000\u0001own"])
        assertNull(now["_https://a.example\u0000\u0001k"])
        assertEquals("new", now["_https://b.example\u0000\u0001k"])
        assertTrue(now.containsKey("METAACCESS:https://b.example"))
        assertEquals("1", now["VERSION"])
        assertTrue(now.keys.none { it.contains("chrome://") })
        assertTrue(now.keys.none { it.contains("extension://") })
    }

    @Test
    fun websiteFoldersExcludeExtensionAndInternalOrigins() {
        assertTrue(WebsiteData.isWebsiteFolder("https+++example.com"))
        assertTrue(WebsiteData.isWebsiteFolder("http+++example.com"))
        assertTrue(WebsiteData.isWebsiteFolder("https_example.com_0.indexeddb.leveldb"))
        assertTrue(WebsiteData.isWebsiteFolder("http_example.com_0.indexeddb.leveldb"))
        assertFalse(WebsiteData.isWebsiteFolder("moz-extension+++d8d20b79-fe64-4a2e-86fd-eea881650abd"))
        assertFalse(WebsiteData.isWebsiteFolder("chrome-extension_abcdefghijklmnop_0.indexeddb.leveldb"))
        assertFalse(WebsiteData.isWebsiteFolder("chrome"))
    }

    @Test
    fun onlyWebOriginsEnterLocalStorage() {
        assertTrue(WebsiteData.isWebsiteOrigin("https://example.com"))
        assertTrue(WebsiteData.isWebsiteOrigin("http://example.com"))
        assertFalse(WebsiteData.isWebsiteOrigin("chrome-extension://abcdefghijklmnop"))
        assertFalse(WebsiteData.isWebsiteOrigin("extension://other"))
        assertFalse(WebsiteData.isWebsiteOrigin("chrome://settings"))
        assertFalse(WebsiteData.isWebsiteOrigin("moz-extension://uuid"))
    }

    @Test
    fun settingsOfAnExtensionAreOnlyAdded() {
        val target = db("settings", "theme" to "\"dark\"")
        val merge = LevelDb.mergeSettings(target, mapOf("theme" to "\"light\"", "lists" to "[1,2]"))
        assertEquals(1, merge.added)
        assertEquals(1, merge.kept)
        assertEquals(mapOf("theme" to "\"dark\"", "lists" to "[1,2]"), read(target))
    }

    // ---- Structured clone -----------------------------------------------------

    private class Clone {
        private val out = ByteArrayOutputStream()
        fun word(tag: Long, low: Long = 0) = apply {
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong((tag shl 32) or low).array())
        }
        fun text(value: String, wide: Boolean = false) = apply {
            val bytes = value.toByteArray(if (wide) Charsets.UTF_16LE else Charsets.ISO_8859_1)
            word(0xFFFF0004L, value.length.toLong() or if (wide) 0 else 0x80000000L)
            out.write(bytes)
            out.write(ByteArray((8 - bytes.size % 8) % 8))
        }
        fun bytes(): ByteArray = out.toByteArray()
    }

    /** {"on":true,"list":[7,"ş"],"n":1.5,"none":null} */
    private val sample = Clone().word(0xFFF10000L, 8).word(0xFFFF0008L)
        .text("on").word(0xFFFF0002L, 1)
        .text("list").word(0xFFFF0007L, 2)
        .word(0xFFFF0003L, 0).word(0xFFFF0003L, 7)
        .word(0xFFFF0003L, 1).text("ş", wide = true)
        .word(0xFFFF0013L)
        .text("n").word(1.5.toRawBits() ushr 32, 1.5.toRawBits() and 0xFFFFFFFFL)
        .text("none").word(0xFFFF0000L)
        .word(0xFFFF0013L).bytes()

    private val meaning = mapOf("on" to true, "list" to listOf(7, "ş"), "n" to 1.5, "none" to null)

    @Test
    fun nestedValuesAreRead() {
        assertEquals(meaning, StructuredClone.decode(sample))
        assertEquals("packed the way IndexedDB does it", meaning, StructuredClone.decode(Snappy.compress(sample)))
    }

    @Test
    fun framedFilesAreRead() {
        val packed = Snappy.compress(sample)
        val size = packed.size + 4
        val framed = byteArrayOf(-1, 6, 0, 0) + "sNaPpY".toByteArray() +
            byteArrayOf(0, size.toByte(), (size shr 8).toByte(), 0, 0, 0, 0, 0) + packed
        assertEquals(meaning, StructuredClone.decode(framed))
    }

    @Test
    fun valuesWithoutAPlainFormAreRefused() {
        // A Date. An extension must not find a hole where its value was.
        val date = Clone().word(0xFFF10000L, 8).word(0xFFFF0005L).word(0).bytes()
        assertThrows(IllegalArgumentException::class.java) { StructuredClone.decode(date) }
        assertThrows(IllegalArgumentException::class.java) { StructuredClone.decode(sample.copyOf(40)) }
    }

    @Test
    fun keysOfIndexedDbAreReadBack() {
        val raw = byteArrayOf(0x30) + "theme".toByteArray().map { (it + 1).toByte() }
        assertEquals("theme", GeckoAddonStorage.key(raw))
        assertNull("a number is no name", GeckoAddonStorage.key(byteArrayOf(0x10, 1)))
        assertArrayEquals(byteArrayOf(), ByteArray(0))
    }
}
