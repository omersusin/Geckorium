package com.omersusin.geckorium.core.detect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The listings below have the shape that `find` and `stat` print on a phone. */
class ProfileMapTest {

    private val dir = "/data/data/some.browser"

    private fun map(
        listing: String,
        ini: String = "",
        lastUsed: String = "",
        extensions: String = "",
        google: String = ""
    ) = ProfileMap.parse(
        dir,
        listing.trimIndent() + "\n__PROFILES_INI__\n${ini.trimIndent()}\n__LAST_USED__\n$lastUsed" +
            "\n__RUNS_EXTENSIONS__\n$extensions\n__GOOGLE_PASSWORDS__\n$google\n"
    )

    @Test
    fun aChromiumProfileIsFoundInItsUsualPlace() {
        val profile = map(
            """
            4096 1798000000 ./app_chrome/Local State
            126976 1798000001 ./app_chrome/Default/History
            20480 1798000002 ./app_chrome/Default/Cookies
            7000 1798000003 ./app_chrome/Default/Preferences
            """
        ).chromium()!!
        assertEquals("$dir/app_chrome", profile.baseDir)
        assertEquals("$dir/app_chrome/Default", profile.profileDir)
    }

    @Test
    fun aForkMayNameItsFolderAsItLikes() {
        val profile = map(
            """
            4096 1798000000 ./app_myfork/user data/Local State
            126976 1798000001 ./app_myfork/user data/Default/History
            """
        ).chromium()!!
        assertEquals("$dir/app_myfork/user data/Default", profile.profileDir)
    }

    @Test
    fun oneFileCalledHistoryDoesNotMakeABrowser() {
        assertNull(map("10 1798000000 ./files/player/History").chromium())
        assertFalse(map("10 1798000000 ./files/player/History").signals.chromium)
    }

    @Test
    fun theLastUsedProfileWinsAndGuestsNeverDo() {
        val listing = """
            4096 1 ./app_chrome/Local State
            10 1 ./app_chrome/Default/History
            900000 1 ./app_chrome/Profile 1/History
            999999 1 ./app_chrome/Guest Profile/History
        """
        assertEquals("$dir/app_chrome/Profile 1", map(listing).chromium()!!.profileDir)
        assertEquals(
            "$dir/app_chrome/Default",
            map(listing, lastUsed = "\"last_used\":\"Default\"").chromium()!!.profileDir
        )
    }

    @Test
    fun extensionSupportIsReadFromTheProfileNotFromAName() {
        val listing = """
            4096 1 ./app_chrome/Local State
            10 1 ./app_chrome/Default/Preferences
            10 1 ./app_chrome/Default/Login Data
        """
        assertEquals(false, map(listing).runsExtensions)
        assertEquals(true, map(listing, extensions = "./app_chrome/Default/Preferences").runsExtensions)
        // Never opened: nobody knows.
        assertNull(map("4096 1 ./app_chrome/Local State").runsExtensions)
    }

    @Test
    fun passwordsAtGoogleAreNoticed() {
        val both = """
            10 1 ./app_chrome/Default/Preferences
            10 1 ./app_chrome/Default/Login Data
        """
        assertFalse(map(both).keepsPasswordsAtGoogle)
        assertTrue(map(both, google = "./app_chrome/Default/Preferences").keepsPasswordsAtGoogle)
        // New versions of Chrome delete the file.
        assertTrue(
            map("10 1 ./app_chrome/Default/Preferences\n10 1 ./app_chrome/Default/History").keepsPasswordsAtGoogle
        )
    }

    @Test
    fun firefoxProfileComesFromProfilesIni() {
        val listing = """
            100 1798000000 ./files/mozilla/profiles.ini
            5000 1798000009 ./files/mozilla/old1.default/prefs.js
            5000 1798000001 ./files/mozilla/new2.default-release/prefs.js
            50 1798000001 ./files/mozilla/new2.default-release/times.json
            900000 1798000005 ./files/places.sqlite
        """
        val ini = """
            [Install4F96D1932A9F858E]
            Default=new2.default-release
            [Profile1]
            Name=default
            Path=old1.default
            Default=1
            [Profile0]
            Path=new2.default-release
        """
        val profile = map(listing, ini).gecko()!!
        assertEquals("$dir/files/mozilla/new2.default-release", profile.profileDir)
        assertEquals("$dir/files/places.sqlite", profile.placesDb)
        // Without the file the folder that was used last is the best guess.
        assertEquals("$dir/files/mozilla/old1.default", map(listing).gecko()!!.profileDir)
    }

    @Test
    fun foldersThatThisAppOnceMadeAreNotProfiles() {
        val made = "10 9 ./files/mozilla/migrator.1700000000.default/cookies.sqlite"
        assertNull(map(made).gecko())
        val used = "$made\n10 9 ./files/mozilla/migrator.1700000000.default/times.json"
        assertEquals("$dir/files/mozilla/migrator.1700000000.default", map(used).gecko()!!.profileDir)
    }

    @Test
    fun namesWithSpacesSurviveAndRubbishIsIgnored() {
        val found = map("4096 1798000000 ./app_chrome/Local State\nfind: ./x: Permission denied\n12").files
        assertEquals(listOf("app_chrome/Local State"), found.map { it.path })
    }

    @Test
    fun iniOrderIsInstallThenDefaultThenRest() {
        assertEquals(
            listOf("c", "b", "a"),
            GeckoIni.candidates("[Profile0]\nPath=a\n[Profile1]\nPath=b\nDefault=1\n[InstallX]\nDefault=c\n")
        )
        assertEquals(emptyList<String>(), GeckoIni.candidates(""))
    }

    @Test
    fun theCommandNeverLooksIntoAnEmbeddedWebView() {
        val command = ProfileMap.command(dir)
        assertTrue(command.contains("app_webview*"))
        assertTrue(command.startsWith("cd '$dir'"))
    }
}
