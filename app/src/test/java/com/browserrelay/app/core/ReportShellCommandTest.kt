package com.browserrelay.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ReportShellCommandTest {

    @Test
    fun publicReportCopyUsesResolvedFileName() {
        val commands = CrossEngineMigrator.publicReportCopyCommands(
            "/data/user/0/com.browserrelay.app/cache/report.txt",
            "/data/local/tmp/browser_relay/open_tabs_20261223_064447.txt"
        )
        assertTrue(commands.size == 2)
        assertTrue(
            commands[0].contains(
                "'/sdcard/Download/BrowserRelay/open_tabs_20261223_064447.txt'"
            )
        )
        assertTrue(
            commands[1].contains(
                "'/sdcard/Download/BrowserRelay/open_tabs_20261223_064447.txt'"
            )
        )
        commands.forEach { command ->
            assertFalse("Unexpected shell substitution: $command", command.contains("\$("))
            assertFalse("Kotlin expression leaked into shell: $command", command.contains("substring"))
        }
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
