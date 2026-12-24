package com.omersusin.geckorium.core

import com.omersusin.geckorium.model.BrowserType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TargetBackupScriptTest {

    @Test
    fun chromiumBackupIsCompleteV2AndIncludesLocalState() {
        withTempDir { rootFile ->
            val root = rootFile.absolutePath
            val base = File(rootFile, "app_chrome")
            val source = File(base, "Default").apply { mkdirs() }
            File(source, "Preferences").writeText("{}")
            File(base, "Local State").writeText("state")
            val backup = File(rootFile, "backup_20261223_064420")
            val dest = File(backup, "target_original_profile")
            val createdAt = 1_798_000_000_000L
            val manifest = CrossEngineMigrator.targetBackupManifest(
                targetPkg = "org.barebrowser",
                engine = BrowserType.CHROMIUM,
                profile = source.absolutePath,
                dataDir = base.absolutePath,
                baseDir = base.absolutePath,
                backupId = backup.name,
                createdAtMs = createdAt,
                date = "Wed Dec 23 06:44:20 UTC 2026"
            )
            val script = CrossEngineMigrator.targetBackupScript(
                backup = backup.absolutePath,
                source = source.absolutePath,
                dest = dest.absolutePath,
                sharedSrc = null,
                localStorage = File(base, "Local State").absolutePath,
                manifest = manifest,
                fullHash = true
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
                "SCHEMA=GECKORIUM_BACKUP_V2",
                "BACKUP_ID=backup_20261223_064420",
                "CREATED_AT_MS=$createdAt",
                "TARGET=org.barebrowser",
                "TARGET_PACKAGE=org.barebrowser",
                "ENGINE=CHROMIUM",
                "PROFILE=${source.absolutePath}",
                "TARGET_PROFILE=${source.absolutePath}",
                "DATA_DIR=${base.absolutePath}",
                "TARGET_DATA_DIR=${base.absolutePath}",
                "BASE_DIR=${base.absolutePath}",
                "TARGET_BASE=${base.absolutePath}",
                "BACKUP_KIND=profile",
                "FILE_COUNT=2",
                "TOTAL_BYTES=7",
                "PAYLOAD_FILES=2",
                "PAYLOAD_BYTES=7"
            ).forEach { expected ->
                assertTrue("manifest missing '$expected':\n$text", text.contains(expected))
            }
            assertEquals(
                "expected one FILE hash per payload file",
                2,
                Regex("(?m)^FILE\\t").findAll(text).count()
            )
            val parsed = BackupManifest.parse(text)
            assertNotNull(parsed)
            assertEquals(2L, parsed!!.fileCount)
            assertEquals(7L, parsed.totalBytes)
            val errors = BackupManifest.verifyBackupDirectory(backup, root)
            assertTrue("backup v2 verification failed: $errors", errors.isEmpty())
        }
    }

    @Test
    fun geckoBackupSkipsMissingSharedPrefsInsteadOfFailing() {
        withTempDir { rootFile ->
            val root = rootFile.absolutePath
            val source = File(rootFile, "files").apply { mkdirs() }
            File(source, "places.sqlite").writeText("db")
            val backup = File(rootFile, "backup_20261223_064420")
            val dest = File(backup, "target_files")
            val sharedSrc = File(rootFile, "shared_prefs")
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
                    dataDir = root,
                    baseDir = "",
                    backupId = backup.name,
                    createdAtMs = 1_798_000_000_000L,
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
            assertTrue(text.contains("FILE_COUNT=1"))
            assertTrue(text.contains("TOTAL_BYTES=2"))
            assertFalse("non-full backup should not contain hash rows", text.contains("FILE\t"))
            val errors = BackupManifest.verifyBackupDirectory(backup, root)
            assertTrue("backup v2 verification failed: $errors", errors.isEmpty())
        }
    }

    @Test
    fun geckoBackupIncludesExistingSharedPrefs() {
        withTempDir { rootFile ->
            val root = rootFile.absolutePath
            val source = File(rootFile, "files").apply { mkdirs() }
            File(source, "places.sqlite").writeText("db")
            val sharedSrc = File(rootFile, "shared_prefs").apply { mkdirs() }
            File(sharedSrc, "org.mozilla.firefox_preferences.xml").writeText("<map/>")
            val backup = File(rootFile, "backup_20261223_064420")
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
                    dataDir = root,
                    baseDir = "",
                    backupId = backup.name,
                    createdAtMs = 1_798_000_000_000L,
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
            val errors = BackupManifest.verifyBackupDirectory(backup, root)
            assertTrue("backup v2 verification failed: $errors", errors.isEmpty())
        }
    }

    @Test
    fun geckoBackupRemovesEphemeralLockSymlinkBeforeSealing() {
        withTempDir { rootFile ->
            val root = rootFile.absolutePath
            val source = File(rootFile, "files").apply { mkdirs() }
            File(source, "places.sqlite").writeText("db")
            val profile = File(source, "mozilla/profile").apply { mkdirs() }
            val lock = File(profile, "lock").toPath()
            Files.createSymbolicLink(lock, java.nio.file.Paths.get("127.0.0.1:+1234"))
            val backup = File(rootFile, "backup_20261223_064420")
            val dest = File(backup, "target_files")
            val script = CrossEngineMigrator.targetBackupScript(
                backup = backup.absolutePath,
                source = source.absolutePath,
                dest = dest.absolutePath,
                sharedSrc = null,
                localStorage = null,
                manifest = CrossEngineMigrator.targetBackupManifest(
                    targetPkg = "org.mozilla.firefox",
                    engine = BrowserType.GECKO,
                    profile = profile.absolutePath,
                    dataDir = root,
                    baseDir = "",
                    backupId = backup.name,
                    createdAtMs = 1_798_000_000_000L,
                    date = "Wed Dec 23 06:44:20 UTC 2026"
                )
            )

            runShell(script)

            assertTrue(File(dest, "places.sqlite").isFile)
            assertFalse(
                "ephemeral Firefox lock symlink must not be inside the backup",
                Files.isSymbolicLink(File(dest, "mozilla/profile/lock").toPath())
            )
            assertFalse(File(dest, "mozilla/profile/lock").exists())
            assertTrue(
                "original source lock symlink should remain untouched",
                Files.isSymbolicLink(lock)
            )
            val text = File(backup, "manifest.txt").readText()
            assertTrue(text.contains("FILE_COUNT=1"))
            val errors = BackupManifest.verifyBackupDirectory(backup, root)
            assertTrue("backup v2 verification failed: $errors", errors.isEmpty())
        }
    }

    private fun runShell(script: String) {
        val scriptFile = File.createTempFile("geckorium_backup_", ".sh")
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
        val dir = Files.createTempDirectory("geckorium-backup-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }
}
