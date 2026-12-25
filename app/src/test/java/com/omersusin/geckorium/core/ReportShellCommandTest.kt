package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Mistakes in shell text that only show up on a phone. */
class ReportShellCommandTest {

    private fun folder(path: String) = listOf(File("src/main/$path"), File("app/src/main/$path"))
        .firstOrNull { it.isDirectory } ?: error("$path not found from ${File(".").absolutePath}")

    private val scripts = folder("assets/scripts").listFiles { f -> f.extension == "sh" }!!.toList()

    private fun offenders(files: List<File>, pattern: Regex): List<String> = files.flatMap { file ->
        file.readLines().mapIndexedNotNull { i, line ->
            "${file.name}:${i + 1}: ${line.trim()}".takeIf { !line.trimStart().startsWith("#") && pattern.containsMatchIn(line) }
        }
    }

    @Test
    fun scriptsNeverWriteWhereOtherAppsCanRead() {
        assertTrue(scripts.isNotEmpty())
        assertEquals(emptyList<String>(), offenders(scripts, Regex("/sdcard/|/storage/|PUBLIC_REPORT")))
    }

    @Test
    fun scriptsHaveUnixLineEndings() {
        for (script in scripts) assertFalse(script.name, script.readText().contains('\r'))
    }

    /** restorecon -R alone skips everything below /data/data and still reports success. */
    @Test
    fun labelsAreAlwaysSetWithTheDataFlag() {
        val kotlin = folder("java").walkTopDown().filter { it.extension == "kt" }.toList()
        assertEquals(emptyList<String>(), offenders(scripts + kotlin, Regex("restorecon -(?=[A-Za-z]*R)(?![A-Za-z]*D)")))
    }

    @Test
    fun kotlinSourcesDoNotContainUnescapedShellSubstitution() {
        val offenders = folder("java").walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .flatMap { file -> offenders(listOf(file), Regex("""(?<!\\)\$\(""")).asSequence() }
            .toList()
        assertTrue(
            "Unescaped \$() in Kotlin strings is parsed by Kotlin instead of the shell: $offenders",
            offenders.isEmpty()
        )
    }
}
