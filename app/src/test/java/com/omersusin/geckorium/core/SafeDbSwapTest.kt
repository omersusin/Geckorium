package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SafeDbSwapTest {

    private fun sh(command: String): String {
        val process = ProcessBuilder("/bin/sh", "-c", command)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().readText()
        assertEquals(output, 0, process.waitFor())
        return output
    }

    @Test
    fun verifiedInstallKeepsOldCopyUntilVerificationThenCleansIt() {
        val dir = Files.createTempDirectory("safe-db-swap").toFile()
        try {
            val local = File(dir, "local.db").apply { writeText("new database") }
            val target = File(dir, "target.db").apply { writeText("old database") }
            val size = local.length()
            val sha = BackupManifest.sha256(local)
            val failedStage = sh(
                SafeDbSwap.stageCommand(
                    local.absolutePath, target.absolutePath, size, "0".repeat(64), null
                )
            )
            assertTrue(failedStage.contains("__STAGE_FAILED__"))
            assertFalse(File(target.absolutePath + SafeDbSwap.STAGED_SUFFIX).exists())

            val staged = sh(
                SafeDbSwap.stageCommand(
                    local.absolutePath, target.absolutePath, size, sha, null
                )
            )
            assertTrue(staged.contains("__STAGED__"))
            assertTrue(File(target.absolutePath + SafeDbSwap.STAGED_SUFFIX).isFile)

            val swapped = sh(SafeDbSwap.swapCommand(target.absolutePath))
            assertTrue(swapped.contains("__SWAPPED__"))
            assertTrue("old copy must remain before verification", File(target.absolutePath + SafeDbSwap.OLD_SUFFIX).isFile)
            assertEquals("new database", target.readText())

            val verified = sh(SafeDbSwap.verifyCommand(target.absolutePath, size, sha))
            assertTrue(verified.contains("__VERIFIED__"))
            sh(SafeDbSwap.cleanupCommand(target.absolutePath))
            assertFalse(File(target.absolutePath + SafeDbSwap.OLD_SUFFIX).exists())
            assertEquals("new database", target.readText())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun verificationFailureRestoresPreviousTarget() {
        val dir = Files.createTempDirectory("safe-db-restore").toFile()
        try {
            val local = File(dir, "local.db").apply { writeText("new database") }
            val target = File(dir, "target.db").apply { writeText("old database") }
            val size = local.length()
            val sha = BackupManifest.sha256(local)
            assertTrue(
                sh(SafeDbSwap.stageCommand(local.absolutePath, target.absolutePath, size, sha, null))
                    .contains("__STAGED__")
            )
            assertTrue(sh(SafeDbSwap.swapCommand(target.absolutePath)).contains("__SWAPPED__"))
            val verify = sh(SafeDbSwap.verifyCommand(target.absolutePath, size, "f".repeat(64)))
            assertTrue(verify.contains("__VERIFY_FAILED__"))
            val restored = sh(SafeDbSwap.restoreOldCommand(target.absolutePath))
            assertTrue(restored.contains("__RESTORED__"))
            assertEquals("old database", target.readText())
            assertFalse(File(target.absolutePath + SafeDbSwap.OLD_SUFFIX).exists())
            assertFalse(File(target.absolutePath + SafeDbSwap.STAGED_SUFFIX).exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
