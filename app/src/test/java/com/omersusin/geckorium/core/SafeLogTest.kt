package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

class SafeLogTest {

    @Test
    fun stripsControlCharactersAndRedactsBeforeWriting() {
        val result = SafeLog.lines("Open https://example.com/private?token=secret\nnext\u0007")
        assertEquals(2, result.size)
        assertEquals("Open https://example.com/[redacted]", result[0])
        assertEquals("next", result[1])
        assertFalse(result.joinToString("\n").contains("secret"))
        assertFalse(result.joinToString("\n").contains("\u0007"))
    }

    @Test
    fun appendCommandNeverUsesHeredocAndQuotesUntrustedText() {
        val dir = Files.createTempDirectory("safelog").toFile()
        try {
            val log = File(dir, "migration.log")
            val marker = File(dir, "pwned")
            val message = "first\nCE_LOG\n$(touch ${marker.absolutePath})\nlast"
            val command = SafeLog.appendCommand(log.absolutePath, message)
            assertTrue(command != null)
            assertFalse(command!!.contains("<<"))
            val process = ProcessBuilder("/bin/sh", "-c", command)
                .redirectErrorStream(true)
                .start()
            val exit = process.waitFor()
            val output = process.inputStream.bufferedReader().readText()
            assertEquals(output, 0, exit)
            assertFalse(marker.exists())
            val text = log.readText()
            assertTrue(text.contains("CE_LOG"))
            assertTrue(text.contains("$(touch"))
            assertEquals(
                setOf(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE
                ),
                Files.getPosixFilePermissions(log.toPath())
            )
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun redactLineRemovesLineBreaksAndCapsLength() {
        val line = SafeLog.redactLine("a\nb\u0000c", 2)
        assertEquals("a ", line)
    }
}
