package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.capability.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Browsers are found by what is in their folders. To support a new place, write
 * its real path here first and then change BrowserFinder.places().
 */
class BrowsersTest {

    @get:Rule val temp = TemporaryFolder()

    private fun file(path: String, text: String = "") =
        File(temp.root, path).apply { parentFile.mkdirs(); writeText(text) }

    private fun chromium(root: String, vararg profiles: String) {
        file("$root/Local State", """{"profile":{"info_cache":{"Default":{"name":"Me"},"Profile 1":{"name":"Work"}}}}""")
        for (profile in profiles) {
            file("$root/$profile/Preferences", "{}")
            file("$root/$profile/History")
        }
    }

    private fun gecko(root: String, vararg files: String) {
        file("$root/profiles.ini", "[Profile0]\nName=main\nIsRelative=1\nPath=abc.main\nDefault=1\n")
        for (name in files) file("$root/abc.main/$name")
    }

    private fun find(os: Os) = BrowserFinder(Machine(os, temp.root)).find()

    @Test
    fun `linux packages of the same browser get their own names`() {
        chromium(".config/BraveSoftware/Brave-Browser", "Default", "Profile 1")
        gecko(".mozilla/firefox", "places.sqlite")
        gecko("snap/firefox/common/.mozilla/firefox", "places.sqlite")
        gecko(".var/app/org.mozilla.firefox/.mozilla/firefox", "places.sqlite")

        val browsers = find(Os.LINUX)
        assertEquals(4, browsers.size)
        assertEquals(4, browsers.map { it.id }.toSet().size)
        assertEquals(listOf("brave", "brave:2"), browsers.first { it.label == "Brave" }.profiles.map { it.id })
        assertEquals(setOf("", "Snap", "Flatpak"), browsers.filter { it.engine == EngineKind.GECKO }.map { it.packaging }.toSet())
    }

    @Test
    fun `a browser that nobody listed is found and named after its folder`() {
        chromium("AppData/Local/Vendor/Some Browser/User Data", "Default")
        val browser = find(Os.WINDOWS).single()
        assertEquals("Some Browser", browser.label)
        assertEquals("some-browser", browser.id)
        assertNull(browser.known)
    }

    @Test
    fun `mac folders`() {
        chromium("Library/Application Support/Google/Chrome", "Default")
        gecko("Library/Application Support/Firefox", "places.sqlite")
        assertEquals(listOf("chrome", "firefox"), find(Os.MACOS).map { it.id })
    }

    @Test
    fun `chat apps and mail programs are no browsers`() {
        file(".config/SomeChat/Local State", "{}")
        file(".config/SomeChat/Default/Preferences", "{}")
        gecko(".config/mail", "places.sqlite", "abook.sqlite")
        assertEquals(emptyList<PcBrowser>(), find(Os.LINUX))
    }
}
