package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.diary.Diary
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PcBackupTest {

    @get:Rule val temp = TemporaryFolder()

    private val home by lazy { temp.newFolder("home") }
    private val machine by lazy { Machine.current(home) }
    private val folder by lazy { temp.newFolder("profile") }
    private val profile by lazy {
        val browser = PcBrowser("test", "Test", EngineKind.CHROMIUM, folder, "1", null, "")
        PcProfile(browser, folder, "Private name", true).also { browser.profiles = listOf(it) }
    }

    private fun state() = folder.walkTopDown().filter { it.isFile }.associate { it.name to it.readText() }

    @Test
    fun `restore gives exactly the old files, with side files and without new ones`() = runBlocking {
        File(folder, "db").writeText("old")
        File(folder, "db-wal").writeText("old changes")
        File(folder, "other").writeText("not touched")
        val before = state()
        val backup = PcBackup.begin(machine, profile, 0)
        PcFiles(machine, Diary(), backup).use { files ->
            assertTrue(files.pushText("new", File(folder, "db").path, ""))
            assertTrue(files.pushText("new", File(folder, "created").path, ""))
            files.delete(File(folder, "other").path)
        }
        assertEquals(mapOf("db" to "new", "created" to "new"), state())
        File(folder, "db-wal").writeText("changes of the browser after the transfer")
        assertTrue(PcBackup.list(machine).single().restore())
        assertEquals(before, state())
    }

    @Test
    fun `a damaged backup changes nothing`() = runBlocking {
        File(folder, "db").writeText("old")
        val backup = PcBackup.begin(machine, profile, 0)
        PcFiles(machine, Diary(), backup).use { it.pushText("new", File(folder, "db").path, "") }
        File(backup.folder, "files/0").writeText("damaged")
        assertFalse(PcBackup.list(machine).single().restore())
        assertEquals(mapOf("db" to "new"), state())
    }

    @Test
    fun `nothing is written without a backup and no copy stays behind`() = runBlocking {
        File(folder, "db").writeText("old")
        try {
            PcFiles(machine, Diary()).use { it.pushText("new", File(folder, "db").path, "") }
            throw AssertionError("written")
        } catch (_: IllegalStateException) {
        }
        assertEquals("old", File(folder, "db").readText())
        assertTrue(File(machine.ownFolder, "work").list()!!.isEmpty())
    }
}
