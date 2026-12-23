package com.browserrelay.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReportShellCommandTest {

    @Test
    fun backupScriptsDoNotWriteSharedStorage() {
        val script = CrossEngineMigrator.targetBackupScript(
            backup = "/data/local/tmp/browser_relay/backup_20261223_064447",
            source = "/data/user/0/org.mozilla.firefox/files",
            dest = "/data/local/tmp/browser_relay/backup_20261223_064447/target_files",
            sharedSrc = null,
            localStorage = null,
            manifest = "SCHEMA=TRESTLE_BACKUP_V2\n",
            fullHash = false
        )
        assertFalse(script.contains("/sdcard/Download"))
        assertFalse(script.contains("PUBLIC_REPORT"))
    }

    @Test
    fun kotlinSourcesDoNotContainUnescapedShellSubstitution() {
        val roots = listOf(
            File("src/main/java"),
            File("app/src/main/java")
        )
        val root = roots.firstOrNull { it.isDirectory }
            ?: error("Kotlin source root not found from ${File(".").absolutePath}")
        val pattern = Regex("""(?<!\\)\$\(""")
        val offenders = root.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file ->
                file.readLines().mapIndexedNotNull { index, line ->
                    if (pattern.containsMatchIn(line)) {
                        "${file.path}:${index + 1}: ${line.trim()}"
                    } else {
                        null
                    }
                }.asSequence()
            }
            .toList()
        assertTrue(
            "Unescaped \$() in Kotlin strings is parsed by Kotlin instead of the shell: $offenders",
            offenders.isEmpty()
        )
    }
}
