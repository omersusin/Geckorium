package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class MigrationCacheCleanerTest {

    @Test
    fun removesKnownStaleMigrationArtifactsButKeepsUnrelatedCacheFiles() {
        val dir = Files.createTempDirectory("cache-cleaner").toFile()
        try {
            File(dir, "cross_engine").mkdirs()
            File(dir, "trestle_import").mkdirs()
            File(dir, "cross_engine/temp.db").writeText("data")
            File(dir, "trestle_import/trestle.db").writeText("data")
            File(dir, "gecko_merge_src_places.db").writeText("data")
            File(dir, "chromium_path_History_1.db").writeText("data")
            File(dir, "jpatch_123.tmp").writeText("data")
            File(dir, "s_common.sh").writeText("data")
            File(dir, "unrelated.dat").writeText("keep")

            val removed = MigrationCacheCleaner.cleanup(dir)

            assertEquals(6, removed)
            assertFalse(File(dir, "cross_engine").exists())
            assertFalse(File(dir, "trestle_import").exists())
            assertFalse(File(dir, "gecko_merge_src_places.db").exists())
            assertFalse(File(dir, "chromium_path_History_1.db").exists())
            assertFalse(File(dir, "jpatch_123.tmp").exists())
            assertFalse(File(dir, "s_common.sh").exists())
            assertTrue(File(dir, "unrelated.dat").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun keepsBackupDirectoriesAndLegacyNamedFilesInAppCache() {
        val dir = Files.createTempDirectory("cache-cleaner-preserve").toFile()
        try {
            File(dir, "backup_20261224_183815").mkdirs()
            File(dir, "backup_20261224_183815/COMPLETE").writeText("ok")
            File(dir, "browser_relay").mkdirs()
            File(dir, "browser_relay/old_backup").writeText("legacy")
            File(dir, "cross_engine").mkdirs()

            val removed = MigrationCacheCleaner.cleanup(dir)

            assertEquals(1, removed)
            assertTrue(File(dir, "backup_20261224_183815/COMPLETE").isFile)
            assertTrue(File(dir, "browser_relay/old_backup").isFile)
        } finally {
            dir.deleteRecursively()
        }
    }
}
