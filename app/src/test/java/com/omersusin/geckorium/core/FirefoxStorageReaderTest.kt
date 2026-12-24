package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FirefoxStorageReaderTest {

    @Test
    fun parsesEscapedUuidPref() {
        val prefs = """
            user_pref("browser.startup.page", 3);
            user_pref("extensions.webextensions.uuids", "{\"uBlock0@raymondhill.net\":\"d8d20b79-5c3e-4b1a-9f2d-1a2b3c4d5e6f\",\"addon@darkreader.org\":\"f01f750f-1111-2222-3333-444455556666\"}");
            user_pref("extensions.enabledScopes", 15);
        """.trimIndent()

        val map = FirefoxStorageReader.parseExtensionUuidMap(prefs)

        assertEquals(2, map.size)
        assertEquals(
            "d8d20b79-5c3e-4b1a-9f2d-1a2b3c4d5e6f",
            map["uBlock0@raymondhill.net"]
        )
        assertEquals(
            "f01f750f-1111-2222-3333-444455556666",
            map["addon@darkreader.org"]
        )
    }

    @Test
    fun returnsEmptyWhenPrefIsMissing() {
        assertTrue(FirefoxStorageReader.parseExtensionUuidMap("user_pref(\"a\", 1);").isEmpty())
    }

    @Test
    fun ignoresMalformedJsonInsteadOfCrashing() {
        val prefs = "user_pref(\"extensions.webextensions.uuids\", \"{bad json}\");"
        assertTrue(FirefoxStorageReader.parseExtensionUuidMap(prefs).isEmpty())
    }

    @Test
    fun handlesEmptyJsonObject() {
        val prefs = "user_pref(\"extensions.webextensions.uuids\", \"{}\");"
        assertTrue(FirefoxStorageReader.parseExtensionUuidMap(prefs).isEmpty())
    }

    @Test
    fun selectsStorageLocalSiblingInsteadOfCacheOnlyDatabase() {
        val uuid = "d8d20b79-fe64-4a2e-86fd-eea881650abd"
        val base = "/profile/storage/default"
        val cacheDir = "$base/moz-extension+++$uuid"
        val dataDir = "$base/moz-extension+++$uuid^userContextId=4294967295"
        val otherDir = "$base/moz-extension+++f01f750f-9cb7-4299-8e3b-ec58991198bc"

        val candidates = FirefoxStorageReader.idbCandidateDirs(
            listOf(cacheDir, dataDir, otherDir),
            uuid
        )
        assertEquals(2, candidates.size)
        assertTrue(candidates.contains(cacheDir))
        assertTrue(candidates.contains(dataDir))

        val cacheIdb = "$cacheDir/idb"
        val dataIdb = "$dataDir/idb"
        val values = mapOf(
            cacheIdb to emptyMap<String, Any?>(),
            dataIdb to mapOf("filters" to "storage-local-data")
        )
        val selected = FirefoxStorageReader.selectStorageLocalIdb(
            listOf(cacheIdb, dataIdb)
        ) { values[it] }

        assertEquals(dataIdb, selected?.first)
        assertEquals("storage-local-data", selected?.second?.get("filters"))
    }

    @Test
    fun skipsCacheOnlyDatabaseAndReturnsNullWhenNoStorageLocalExists() {
        val cacheIdb = "/profile/storage/default/moz-extension+++uuid/idb"
        val selected = FirefoxStorageReader.selectStorageLocalIdb(
            listOf(cacheIdb)
        ) { emptyMap() }
        assertEquals(null, selected)

        // Reordering the valid sibling still lets selectStorageLocalIdb find it.
        val reversed = FirefoxStorageReader.selectStorageLocalIdb(
            listOf(cacheIdb, "/profile/storage/default/moz-extension+++uuid^userContextId=1/idb")
        ) { dir ->
            when {
                dir.endsWith("^userContextId=1/idb") -> mapOf("key" to 1)
                else -> null
            }
        }
        assertTrue(reversed?.first?.endsWith("^userContextId=1/idb") == true)
    }
}
