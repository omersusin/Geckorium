package com.omersusin.geckorium.pc.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.pc.Machine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Draws every screen without a window. It fails when a screen crashes, and the
 * pictures are in build/screens, so a change of the look can be checked by eye.
 *
 * ./gradlew :desktop:test -Pscreens.home=<folder> uses the browsers of a test home.
 */
class ScreensTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val out = File("build/screens").apply { mkdirs() }
    private val realHome = System.getProperty("screens.home")?.takeIf { it.isNotBlank() }?.let(::File)

    private fun home(): File {
        realHome?.let { return it }
        val home = folder.newFolder()
        val config = when (Machine.system()) {
            com.omersusin.geckorium.pc.Os.WINDOWS -> "AppData/Local/Google/Chrome/User Data" to "AppData/Roaming/Mozilla/Firefox"
            com.omersusin.geckorium.pc.Os.MACOS -> "Library/Application Support/Google/Chrome" to "Library/Application Support/Firefox"
            else -> ".config/google-chrome" to ".mozilla/firefox"
        }
        val chrome = File(home, config.first)
        File(chrome, "Default").mkdirs()
        File(chrome, "Local State").writeText("{}")
        File(chrome, "Last Version").writeText("159.0.1.2")
        File(chrome, "Default/Preferences").writeText("{}")
        File(chrome, "Default/History").writeText("")
        val firefox = File(home, config.second)
        File(firefox, "Profiles/a.default").mkdirs()
        File(firefox, "profiles.ini").writeText("[Profile0]\nName=default\nIsRelative=1\nPath=Profiles/a.default\nDefault=1\n")
        File(firefox, "Profiles/a.default/places.sqlite").writeText("")
        return home
    }

    private class Camera(val desk: Desk, dark: Boolean, width: Int, height: Int, private val out: File) : AutoCloseable {
        private val scene = ImageComposeScene(width * 2, height * 2, Density(2f)) { App(desk, dark) }
        private var time = 0L

        fun shoot(name: String) {
            // Two seconds of frames, so that every animation has ended.
            repeat(60) { scene.render(time); time += 33_000_000 ; if (it < 6) Thread.sleep(30) }
            val image = scene.render(time)
            val data = image.encodeToData(EncodedImageFormat.PNG)
            assertNotNull(data)
            File(out, "$name.png").writeBytes(data!!.bytes)
        }

        override fun close() = scene.close()
    }

    private fun desk(language: String, scope: CoroutineScope) = Desk(Machine.current(home()), scope, language).also { runBlocking { it.look() } }

    private fun waitFor(what: String, done: () -> Boolean) {
        val end = System.nanoTime() + 30_000_000_000
        while (!done()) {
            assertTrue("Timeout: $what", System.nanoTime() < end)
            Thread.sleep(20)
        }
    }

    @Test
    fun everyScreenInBothLanguages() {
        for ((language, dark) in listOf("en" to false, "tr" to true)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val desk = desk(language, scope)
            assertTrue(desk.browsers.size >= 2)
            Camera(desk, dark, 1080, 780, out).use { camera ->
                camera.shoot("$language-move")
                desk.go(Tab.RECEIVE)
                camera.shoot("$language-receive")
                desk.go(Tab.HISTORY)
                camera.shoot("$language-history")
                desk.go(Tab.SETTINGS)
                camera.shoot("$language-settings")
            }
            // The smallest window that the app allows.
            desk.go(Tab.MOVE)
            Camera(desk, dark, 860, 600, out).use { it.shoot("$language-small") }
            scope.cancel()
        }
    }

    @Test
    fun aWholeTransfer() {
        // Only with real test profiles, see kit-src/_work/pc-lab.
        org.junit.Assume.assumeTrue(realHome != null)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val desk = desk("en", scope)
        Camera(desk, false, 1080, 860, out).use { camera ->
            desk.chooseFrom(Spot.Browser(desk.profiles.first { it.browser.label == "Firefox" }))
            desk.chooseTo(Spot.Browser(desk.profiles.first { it.browser.label != "Firefox" }))
            desk.toggle(TransferCategory.PASSWORDS)
            camera.shoot("run-1-choose")
            desk.startReading()
            waitFor("reading") { !desk.busy }
            assertEquals(desk.problem, Stage.REVIEW, desk.stage)
            camera.shoot("run-2-review")
            desk.startWriting { null }
            waitFor("writing") { !desk.busy }
            assertEquals(desk.problem, Stage.DONE, desk.stage)
            camera.shoot("run-3-done")
            desk.go(Tab.HISTORY)
            waitFor("history") { desk.runs.isNotEmpty() }
            camera.shoot("run-4-history")
            desk.opened = desk.runs.first()
            camera.shoot("run-5-detail")
            desk.undo(desk.runs.first())
            waitFor("undo") { desk.runs.any { it.status == "UNDONE" } || desk.problem != null }
            assertEquals(null, desk.problem)
        }
        scope.cancel()
    }
}
