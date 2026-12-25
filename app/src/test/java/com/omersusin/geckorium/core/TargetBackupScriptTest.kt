package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * The script writes backups, Kotlin lists and checks them. This test runs the
 * script and lets Kotlin judge the result, so the two can never drift apart.
 */
class TargetBackupScriptTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val root get() = temp.root.canonicalFile
    private val work by lazy { File(root, "work").apply { mkdirs() } }

    private fun file(path: String, text: String) = File(root, path).apply {
        parentFile!!.mkdirs()
        writeText(text)
    }

    private fun backup(
        engine: String, pkg: String, profile: File, data: File, base: String, kind: String, hash: String = "none"
    ): File {
        val scripts = listOf(File("src/main/assets/scripts"), File("app/src/main/assets/scripts")).first { it.isDirectory }
        val command = ". '${File(scripts, "common.sh").canonicalPath}'; stop_pkg() { :; }; " +
            "make_backup '$engine' '$pkg' '${profile.path}' '${data.path}' '$base' '$kind'"
        val process = ProcessBuilder("sh", "-c", command).apply {
            environment()["WORK_DIR"] = work.path
            environment()["HASH_MODE"] = hash
            environment()["GECKORIUM_ALLOWED_TARGET_ROOT"] = root.path
        }.start()
        val output = process.inputStream.bufferedReader().readText()
        val errors = process.errorStream.bufferedReader().readText()
        assertEquals(errors, 0, process.waitFor())
        val folder = File(output.trim())
        assertTrue(folder.path, folder.isDirectory && File(folder, "COMPLETE").isFile)
        assertEquals(emptyList<String>(), BackupManifest.verifyBackupDirectory(folder, root.path))
        return folder
    }

    private fun File.manifest() = BackupManifest.parse(File(this, "manifest.txt").readText())!!

    @Test
    fun aChromiumBackupHoldsProfileLocalStateAndTabs() {
        val data = File(root, "data")
        file("data/app_chrome/Default/Preferences", "{}")
        file("data/app_chrome/Local State", "state")
        file("data/app_tabs/0/tab_state0", "tabs")
        file("data/shared_prefs/org.barebrowser_preferences.xml", "<map/>")
        val base = File(data, "app_chrome")
        val made = backup("CHROMIUM", "org.barebrowser", File(base, "Default"), data, base.path, "profile", hash = "full")
        assertEquals("{}", File(made, "target_original_profile/Preferences").readText())
        assertEquals("state", File(made, "target_local_state/Local State").readText())
        assertEquals("tabs", File(made, "target_tabs/0/tab_state0").readText())
        val manifest = made.manifest()
        assertEquals(BackupManifest.SCHEMA, manifest.schema)
        assertEquals("org.barebrowser", manifest.targetPackage)
        assertEquals(4L, manifest.fileCount)
        assertEquals("one hash for each file", 4, manifest.hashes.size)
    }

    @Test
    fun aGeckoBackupHoldsFilesDatabasesAndPreferences() {
        val data = File(root, "data")
        file("data/files/places.sqlite", "db")
        file("data/files/mozilla/p.default/prefs.js", "//")
        file("data/databases/logins2.sqlite", "l")
        file("data/shared_prefs/fenix_preferences.xml", "<map/>")
        val made = backup("GECKO", "org.mozilla.firefox", File(data, "files/mozilla/p.default"), data, "", "files")
        assertTrue(File(made, "target_databases/logins2.sqlite").isFile)
        assertTrue(File(made, "target_shared_prefs/fenix_preferences.xml").isFile)
        assertEquals(4L, made.manifest().fileCount)
        assertTrue("no hashes unless asked for", made.manifest().hashes.isEmpty())
    }

    @Test
    fun foldersThatDoNotExistAreWrittenDownAsAbsent() {
        val data = File(root, "data")
        file("data/files/places.sqlite", "db")
        val made = backup("GECKO", "org.mozilla.firefox", File(data, "files/mozilla/p.default"), data, "", "files")
        assertFalse(File(made, "target_shared_prefs").exists())
        // A rollback has to remove what the transfer created.
        assertTrue("ABSENT=databases" in File(made, "manifest.txt").readLines())
    }

    @Test
    fun theLockOfARunningFirefoxIsLeftOut() {
        val data = File(root, "data")
        file("data/files/places.sqlite", "db")
        val profile = File(data, "files/mozilla/p.default").apply { mkdirs() }
        val lock = File(profile, "lock").toPath()
        Files.createSymbolicLink(lock, Paths.get("127.0.0.1:+1234"))
        val made = backup("GECKO", "org.mozilla.firefox", profile, data, "", "files")
        assertFalse(Files.isSymbolicLink(File(made, "target_files/mozilla/p.default/lock").toPath()))
        assertTrue("the browser keeps its own lock", Files.isSymbolicLink(lock))
        assertEquals(1L, made.manifest().fileCount)
    }
}
