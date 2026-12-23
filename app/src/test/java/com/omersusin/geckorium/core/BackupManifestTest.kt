package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class BackupManifestTest {

    private fun manifestText(
        root: String,
        backupId: String = "backup_20261223_064420",
        schema: String = BackupManifest.SCHEMA,
        targetPackage: String = "org.example.chrome",
        engine: String = "CHROMIUM",
        profile: String = "$root/app_chrome/Default",
        dataDir: String = root,
        baseDir: String = "$root/app_chrome",
        kind: String = "profile",
        fileCount: Long = 1,
        totalBytes: Long = 2,
        hashLine: String? = null
    ): String = buildString {
        appendLine("SCHEMA=$schema")
        appendLine("BACKUP_ID=$backupId")
        appendLine("CREATED_AT_MS=1798000000000")
        appendLine("TARGET_PACKAGE=$targetPackage")
        appendLine("ENGINE=$engine")
        appendLine("TARGET_PROFILE=$profile")
        appendLine("TARGET_DATA_DIR=$dataDir")
        appendLine("TARGET_BASE=$baseDir")
        appendLine("BACKUP_KIND=$kind")
        appendLine("FILE_COUNT=$fileCount")
        appendLine("TOTAL_BYTES=$totalBytes")
        if (hashLine != null) appendLine(hashLine)
    }

    private fun createBackup(root: File, manifest: String): File {
        val backup = File(root, "backup_20261223_064420")
        val payload = File(backup, "target_original_profile").apply { mkdirs() }
        File(payload, "Preferences").writeText("{}")
        File(backup, "manifest.txt").writeText(manifest)
        File(backup, "COMPLETE").writeText("")
        return backup
    }

    @Test
    fun parsesAndVerifiesV2BackupWithHash() {
        val dir = Files.createTempDirectory("geckorium-manifest-test").toFile()
        try {
            val hash = BackupManifest.sha256(File(dir, "hash-source").apply { writeText("{}") })
            val manifest = manifestText(
                dir.absolutePath,
                hashLine = "FILE\ttarget_original_profile/Preferences\t2\t$hash"
            )
            val backup = createBackup(dir, manifest)
            val parsed = BackupManifest.parse(manifest)
            assertNotNull(parsed)
            assertEquals(1L, parsed!!.fileCount)
            assertEquals(2L, parsed.totalBytes)
            assertEquals(1, parsed.hashes.size)
            assertTrue(
                BackupManifest.validateFields(parsed, backup.name, dir.absolutePath).isEmpty()
            )
            assertTrue(BackupManifest.verifyBackupDirectory(backup, dir.absolutePath).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun acceptsLegacyTrestleV2ManifestSchema() {
        val dir = Files.createTempDirectory("geckorium-manifest-legacy").toFile()
        try {
            val manifest = manifestText(
                dir.absolutePath,
                schema = "TRESTLE_BACKUP_V2"
            )
            val backup = createBackup(dir, manifest)
            val parsed = BackupManifest.parse(manifest)
            assertNotNull(parsed)
            assertTrue(
                BackupManifest.validateFields(parsed!!, backup.name, dir.absolutePath).isEmpty()
            )
            assertTrue(BackupManifest.verifyBackupDirectory(backup, dir.absolutePath).isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsWrongSchemaAndMismatchedBackupId() {
        val root = "/data/user/0/org.example.chrome"
        val valid = BackupManifest.parse(manifestText(root))
        assertNotNull(valid)
        val schemaErrors = BackupManifest.validateFields(
            valid!!.copy(schema = "GECKORIUM_BACKUP_V1"),
            "backup_20261223_064420",
            root
        )
        assertTrue(schemaErrors.any { it.contains("Unsupported backup schema") })
        val idErrors = BackupManifest.validateFields(
            valid,
            "backup_20261223_999999",
            root
        )
        assertTrue(idErrors.any { it.contains("Backup id") })
        assertTrue(BackupManifest.validateFields(valid, "bad name", root).isNotEmpty())
    }

    @Test
    fun rejectsPathsOutsideAllowedTargetRootAndTraversalPayload() {
        val root = "/data/data/org.example.chrome"
        val outside = BackupManifest.parse(
            manifestText(root, profile = "/data/data/org.other/files/profile")
        )!!
        assertTrue(
            BackupManifest.validateFields(outside, "backup_20261223_064420", root)
                .any { it.contains("TARGET_PROFILE") }
        )
        val outsideData = BackupManifest.parse(
            manifestText(root, dataDir = "/data/data/org.other")
        )!!
        assertTrue(
            BackupManifest.validateFields(outsideData, "backup_20261223_064420", root)
                .any { it.contains("TARGET_DATA_DIR") }
        )
        val traversal = BackupManifest.parse(
            manifestText(
                root,
                hashLine = "FILE\ttarget_original_profile/../evil\t2\t" + "a".repeat(64)
            )
        )!!
        assertTrue(
            BackupManifest.validateFields(traversal, "backup_20261223_064420", root)
                .any { it.contains("Unsafe manifest path") }
        )
        assertTrue(BackupManifest.isSafeAbsolutePath("/data/data/a/../b").not())
        assertTrue(BackupManifest.isSafeAbsolutePath("relative/path").not())
        assertTrue(BackupManifest.isSafeAbsolutePath("/data/data/a\\b").not())
        assertTrue(
            BackupManifest.isSafeRelativePayloadPath("target_files/places.sqlite")
        )
        assertFalse(BackupManifest.isSafeRelativePayloadPath("target_files/../../etc/passwd"))
        assertFalse(BackupManifest.isSafeRelativePayloadPath("other/places.sqlite"))
    }

    @Test
    fun detectsTamperedSizeHashCompeteMarkerAndSymlinks() {
        val dir = Files.createTempDirectory("geckorium-manifest-tamper").toFile()
        try {
            val hash = BackupManifest.sha256(File(dir, "hash-source").apply { writeText("{}") })
            val manifest = manifestText(
                dir.absolutePath,
                hashLine = "FILE\ttarget_original_profile/Preferences\t2\t$hash"
            )
            val backup = createBackup(dir, manifest)
            File(backup, "target_original_profile/Preferences").writeText("[]")
            assertTrue(
                BackupManifest.verifyBackupDirectory(backup, dir.absolutePath)
                    .any { it.contains("SHA-256 mismatch") }
            )

            File(backup, "target_original_profile/Preferences").writeText("{}")
            File(backup, "COMPLETE").delete()
            assertTrue(
                BackupManifest.verifyBackupDirectory(backup, dir.absolutePath)
                    .any { it.contains("COMPLETE") }
            )
            File(backup, "COMPLETE").writeText("")

            val symlink = File(backup, "target_original_profile/link")
            try {
                Files.createSymbolicLink(symlink.toPath(), File(backup, "COMPLETE").toPath())
                assertTrue(
                    BackupManifest.verifyBackupDirectory(backup, dir.absolutePath)
                        .any { it.contains("Symlink") }
                )
                symlink.delete()
            } catch (_: UnsupportedOperationException) {
                // Filesystem does not allow symlinks in this environment.
            }

            val malformed = File(backup, "manifest.txt").apply {
                writeText(manifest.replace("FILE_COUNT=1", "FILE_COUNT=oops"))
            }
            assertNull(BackupManifest.parse(malformed.readText()))
            assertTrue(BackupManifest.verifyBackupDirectory(backup, dir.absolutePath).isNotEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }
}
