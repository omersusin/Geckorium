package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Runs the real command in a real shell. */
class SafeDbSwapTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val local by lazy { File(temp.root, "local.db").apply { writeText("new database") } }
    private val target by lazy { File(temp.root, "it's target.db").apply { writeText("old database") } }

    private fun sibling(ending: String) = File(target.path + ending)

    private fun install(sha256: String = BackupManifest.sha256(local), size: Long = local.length()): Boolean {
        val script = temp.newFile().apply {
            writeText(SafeDbSwap.command(local.path.shell(), target.path.shell(), size, sha256, null))
        }
        val process = ProcessBuilder("sh", script.path).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(output, 0, process.waitFor())
        return SafeDbSwap.succeeded(output)
    }

    /** The shell of Git for Windows wants forward slashes. */
    private fun String.shell() = replace(File.separatorChar, '/')

    private fun leftovers() = temp.root.list()!!.filter { SafeDbSwap.STAGED_SUFFIX in it || SafeDbSwap.OLD_SUFFIX in it }

    @Test
    fun aGoodFileTakesThePlaceOfTheOldOne() {
        target
        assertTrue(install())
        assertEquals("new database", target.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun aFileThatDidNotExistIsCreated() {
        assertFalse(sibling("").exists().also { target.delete() } && target.exists())
        assertTrue(install())
        assertEquals("new database", target.readText())
    }

    @Test
    fun aBadCopyChangesNothing() {
        sibling("-wal").writeText("old wal")
        assertFalse(install(sha256 = "0".repeat(64)))
        assertFalse(install(size = 5))
        assertEquals("old database", target.readText())
        assertEquals("old wal", sibling("-wal").readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun oldSidecarsNeverMeetTheNewDatabase() {
        target
        sibling("-wal").writeText("old wal")
        sibling("-journal").writeText("old journal")
        File(local.path + "-wal").writeText("new wal")
        assertTrue(install())
        assertEquals("new wal", sibling("-wal").readText())
        assertFalse(sibling("-journal").exists())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun aHalfDoneSwapOfADeadPhoneIsRepairedFirst() {
        target.delete()
        sibling(SafeDbSwap.OLD_SUFFIX).writeText("old database")
        sibling(SafeDbSwap.STAGED_SUFFIX).writeText("half")
        assertFalse(install(sha256 = "0".repeat(64)))
        assertEquals("old database", target.readText())
        assertEquals(emptyList<String>(), leftovers())
    }

    @Test
    fun theCommandNeedsNoAwk() {
        assertFalse("Android 8 has none", SafeDbSwap.command("/a", "/b", 1, "0", "10123").contains("awk"))
    }
}
