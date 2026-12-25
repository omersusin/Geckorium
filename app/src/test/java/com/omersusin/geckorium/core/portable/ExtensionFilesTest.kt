package com.omersusin.geckorium.core.portable

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionFilesTest {

    // ---- Firefox -------------------------------------------------------------

    private fun addon(id: String, version: String, location: String = "app-profile", type: String = "extension") =
        """{"id":"$id","version":"$version","type":"$type","location":"$location","active":true,
           "path":"/data/data/org.mozilla.firefox/files/mozilla/a.default/extensions/$id.xpi",
           "defaultLocale":{"name":"Name of $id"}}"""

    private val source = """{"schemaVersion":37,"addons":[${addon("u@x", "2.0")},${addon("t@x", "1")},
        ${addon("search@mozac.org", "1", "app-builtin")},${addon("look@x", "1", type = "theme")}]}"""

    @Test
    fun onlyAddonsOfTheUserAreListed() {
        assertEquals(listOf("u@x", "t@x"), GeckoAddons.list(source).map { it.id })
        assertEquals("Name of u@x", GeckoAddons.list(source).first().name)
        assertTrue(GeckoAddons.list(null).isEmpty())
        assertTrue(GeckoAddons.list("{broken").isEmpty())
    }

    @Test
    fun registrationMovesAndOtherAddonsStay() {
        val target = """{"schemaVersion":36,"addons":[${addon("u@x", "1.0")},${addon("own@x", "9")},
            ${addon("search@mozac.org", "1", "app-builtin")}]}"""
        val merged = GeckoAddons.merge(target, source, setOf("u@x"), "/data/data/other/files/mozilla/b c.default")
        val rows = JSONObject(merged).getJSONArray("addons").objects().associateBy { it.getString("id") }
        assertEquals(setOf("search@mozac.org", "own@x", "u@x"), rows.keys)
        assertEquals("2.0", rows.getValue("u@x").getString("version"))
        assertEquals(
            "/data/data/other/files/mozilla/b c.default/extensions/u@x.xpi", rows.getValue("u@x").getString("path")
        )
        assertEquals(
            "jar:file:///data/data/other/files/mozilla/b%20c.default/extensions/u@x.xpi!/",
            rows.getValue("u@x").getString("rootURI")
        )
        assertEquals("a profile keeps the version of its own file", 36, JSONObject(merged).getInt("schemaVersion"))
        assertEquals(37, JSONObject(GeckoAddons.merge(null, source, setOf("u@x"), "/p")).getInt("schemaVersion"))
    }

    @Test
    fun theTargetTakesOverTheUuidOfTheSource() {
        val from = PrefsJs.read(
            "user_pref(\"extensions.webextensions.uuids\", \"{\\\"u@x\\\":\\\"1111\\\",\\\"t@x\\\":\\\"2222\\\"}\");\n" +
                "user_pref(\"extensions.webextensions.ExtensionStorageIDB.migrated.u@x\", true);\n"
        )
        val to = PrefsJs.read("user_pref(\"extensions.webextensions.uuids\", \"{\\\"own@x\\\":\\\"3333\\\",\\\"u@x\\\":\\\"4444\\\"}\");\n")
        val changes = GeckoAddons.prefChanges(to, from, setOf("u@x"))
        assertEquals(mapOf("own@x" to "3333", "u@x" to "1111"), GeckoAddons.uuids(changes))
        assertEquals("true", changes["extensions.webextensions.ExtensionStorageIDB.migrated.u@x"])
        assertTrue(GeckoAddons.prefChanges(to, from, setOf("unknown@x")).isEmpty())
    }

    @Test
    fun permissionsMoveOnlyForChosenAddons() {
        val merged = GeckoAddons.mergePermissions("""{"own@x":{"permissions":[]}}""", """{"u@x":{"origins":["*"]},"t@x":{}}""", setOf("u@x"))
        assertEquals(setOf("own@x", "u@x"), JSONObject(merged!!).keySet())
        assertNull(GeckoAddons.mergePermissions("{}", "{}", setOf("u@x")))
    }

    // ---- Chromium --------------------------------------------------------------

    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val c = "c".repeat(32)

    private fun entry(id: String, version: String, extra: String = "", location: Int = 1, path: String = "$id/${version}_0") =
        """"$id":{"location":$location,"path":"$path","manifest":{"name":"N $version","version":"$version"}$extra}"""

    private fun preferences(vararg entries: String) =
        """{"extensions":{"last_chrome_version":"1","settings":{${entries.joinToString(",")}}},"other":{"keep":true}}"""

    @Test
    fun builtInExtensionsAreNotListed() {
        val found = ChromiumExtensions.list(
            preferences(
                entry(a, "1.2"), entry(b, "1", location = 5),
                entry(c, "1", path = "/product/app/chrome/resources/pdf"), "\"short\":{}"
            )
        )
        assertEquals(listOf(a), found.map { it.id })
        assertEquals("N 1.2", found.single().name)
        assertTrue(ChromiumExtensions.list(null).isEmpty())
    }

    @Test
    fun switchedOffIsRecognisedInEveryFormat() {
        fun enabled(extra: String) = ChromiumExtensions.list(preferences(entry(a, "1", extra))).single().enabled
        assertTrue(enabled(""))
        assertTrue(enabled(""","disable_reasons":[]"""))
        assertFalse(enabled(""","disable_reasons":[1]"""))
        assertFalse(enabled(""","disable_reasons":1"""))
        assertFalse(enabled(""","state":0"""))
    }

    @Test
    fun registrationMovesWithoutTheTracesOfOneInstallation() {
        val source = preferences(
            entry(a, "2", ""","service_worker_registration_info":{"version":"2"},"granted_permissions":{"api":["tabs"]}""", path = "/data/user/0/x/app_chrome/Default/Extensions/$a/2_0"),
            entry(b, "1")
        )
        val merged = JSONObject(ChromiumExtensions.merge(preferences(entry(a, "1"), entry(c, "5")), source, setOf(a)))
        val settings = merged.getJSONObject("extensions").getJSONObject("settings")
        assertEquals(setOf(a, c), settings.keySet())
        assertEquals("$a/2_0", settings.getJSONObject(a).getString("path"))
        assertFalse(settings.getJSONObject(a).has("service_worker_registration_info"))
        assertTrue(settings.getJSONObject(a).has("granted_permissions"))
        assertTrue(merged.getJSONObject("other").getBoolean("keep"))
        assertTrue(ChromiumExtensions.merge("{}", source, setOf(b)).contains(b))
    }
}
