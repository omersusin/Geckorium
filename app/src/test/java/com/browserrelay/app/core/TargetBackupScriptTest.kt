package com.browserrelay.app.core

import com.browserrelay.app.model.BrowserType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TargetBackupScriptTest {

    @Test
    fun chromiumBackupIsCompleteAndIncludesLocalState() {
        withTempDir { root ->
            val base = File(root, "app_chrome")
            val source = File(base, "Default").apply { mkdirs() }
            File(source, "Preferences").writeText("{}")
            File(base, "Local State").writeText("state")
            val backup = File(root, "backup_20261223_064420")
            val dest = File(backup, "target_original_profile")
            val manifest = CrossEngineMigrator.targetBackupManifest(
                targetPkg = "org.barebrowser",
                engine = BrowserType.CHROMIUM,
                profile = source.absolutePath,
                dataDir = "/data/data/org.barebrowser",
                baseDir = base.absolutePath,
                date = "Wed Dec 23 06:44:20 UTC 2026"
            )
            val script = CrossEngineMigrator.targetBackupScript(
                backup = backup.absolutePath,
                source = source.absolutePath,
                dest = dest.absolutePath,
                sharedSrc = null,
                localStorage = File(base, "Local State").absolutePath,
                manifest = manifest
            )

            runShell(script)

            assertTrue("profile payload was not copied", File(dest, "Preferences").isFile)
            assertTrue(
                "Local State was not backed up",
                File(backup, "target_local_state/Local State").isFile
            )
            assertTrue("COMPLETE marker missing", File(backup, "COMPLETE").isFile)
            val text = File(backup, "manifest.txt").readText()
            listOf(
                "TARGET=org.barebrowser",
                "TARGET_PACKAGE=org.barebrowser",
                "ENGINE=CHROMIUM",
                "PROFILE=${source.absolutePath}",
                "TARGET_PROFILE=${source.absolutePath}",
                "DATA_DIR=/data/data/org.barebrowser",
                "TARGET_DATA_DIR=/data/data/org.barebrowser",
                "BASE_DIR=${base.absolutePath}",
                "TARGET_BASE=${base.absolutePath}",
                "BACKUP_KIND=profile"
            ).forEach { expected ->
                assertTrue("manifest missing '$expected':\n$text", text.contains(expected))
            }
            assertTrue(
                "manifest lacks PAYLOAD_FILES:\n$text",
                Regex("(?m)^PAYLOAD_FILES=[1-9][0-9]*$").containsMatchIn(text)
            )
            assertTrue(
                "manifest lacks PAYLOAD_BYTES:\n$text",
                Regex("(?m)^PAYLOAD_BYTES=[1-9][0-9]*$").containsMatchIn(text)
            )
        }
    }

    @Test
    fun geckoBackupSkipsMissingSharedPrefsInsteadOfFailing() {
        withTempDir { root ->
            val source = File(root, "files").apply { mkdirs() }
            File(source, "places.sqlite").writeText("db")
            val backup = File(root, "backup_20261223_064420")
            val dest = File(backup, "target_files")
            val sharedSrc = File(root, "shared_prefs")
            val script = CrossEngineMigrator.targetBackupScript(
                backup = backup.absolutePath,
                source = source.absolutePath,
                dest = dest.absolutePath,
                sharedSrc = sharedSrc.absolutePath,
                localStorage = null,
                manifest = CrossEngineMigrator.targetBackupManifest(
                    targetPkg = "org.mozilla.firefox",
                    engine = BrowserType.GECKO,
                    profile = source.absolutePath,
                    dataDir = "/data/data/org.mozilla.firefox",
                    baseDir = "",
                    date = "Wed Dec 23 06:44:20 UTC 2026"
                )
            )

            runShell(script)

            assertTrue(File(dest, "places.sqlite").isFile)
            assertTrue(File(backup, "COMPLETE").isFile)
            assertFalse(
                "absent shared_prefs must not create an empty backup dir",
                File(backup, "target_shared_prefs").exists()
            )
            val text = File(backup, "manifest.txt").readText()
            assertTrue(text.contains("ENGINE=GECKO"))
            assertTrue(text.contains("BACKUP_KIND=files"))
        }
    }

    @Test
    fun geckoBackupIncludesExistingSharedPrefs() {
        withTempDir { root ->
            val source = File(root, "files").apply { mkdirs() }
            File(source, "places.sqlite").writeText("db")
            val sharedSrc = File(root, "shared_prefs").apply { mkdirs() }
            File(sharedSrc, "org.mozilla.firefox_preferences.xml").writeText("<map/>")
            val backup = File(root, "backup_20261223_064420")
            val dest = File(backup, "target_files")
            val script = CrossEngineMigrator.targetBackupScript(
                backup = backup.absolutePath,
                source = source.absolutePath,
                dest = dest.absolutePath,
                sharedSrc = sharedSrc.absolutePath,
                localStorage = null,
                manifest = CrossEngineMigrator.targetBackupManifest(
                    targetPkg = "org.mozilla.firefox",
                    engine = BrowserType.GECKO,
                    profile = source.absolutePath,
                    dataDir = "/data/data/org.mozilla.firefox",
                    baseDir = "",
                    date = "Wed Dec 23 06:44:20 UTC 2026"
                )
            )

            runShell(script)

            assertTrue(
                "shared_prefs were not copied",
                File(
                    backup,
                    "target_shared_prefs/org.mozilla.firefox_preferences.xml"
                ).isFile
            )
        }
    }

    private fun runShell(script: String) {
        val scriptFile = File.createTempFile("trestle_backup_", ".sh")
        try {
            scriptFile.writeText(script)
            val process = ProcessBuilder("sh", scriptFile.absolutePath)
                .redirectErrorStream(true)
                .start()
            val output = process.inputStream.bufferedReader().readText()
            val code = process.waitFor()
            assertEquals("backup script failed:\n$output\n---\n$script", 0, code)
        } finally {
            scriptFile.delete()
        }
    }

    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("trestle-backup-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
