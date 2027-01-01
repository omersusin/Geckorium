package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.portable.isMovableUrl
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Starts a browser with pages. Only after the user asked for it. */
class Launcher(private val machine: Machine) {

    /** Null when the program was not found. Then show the list of pages instead. */
    fun command(profile: PcProfile): List<String>? {
        val browser = profile.browser
        val program = program(browser) ?: return null
        return program + if (browser.engine == EngineKind.GECKO) listOf("-P", profile.name)
        else listOf("--profile-directory=${profile.folder.name}")
    }

    /** True when every page was handed over. */
    fun open(profile: PcProfile, urls: List<String>): Boolean {
        val command = command(profile) ?: return false
        // Never pass anything that the browser could take for an option.
        val pages = urls.filter { isMovableUrl(it) && it.length < 2_000 }
        return try {
            // Windows allows 32000 characters for one command.
            for (part in pages.chunked(12)) {
                ProcessBuilder(command + part).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
                TimeUnit.MILLISECONDS.sleep(1_200)
            }
            pages.size == urls.size
        } catch (_: IOException) {
            false
        }
    }

    private fun program(browser: PcBrowser): List<String>? {
        val names = browser.known?.programs.orEmpty()
        return when (machine.os) {
            Os.WINDOWS -> names.filter { it.endsWith(".exe") }.firstNotNullOfOrNull(::windowsProgram)?.let { listOf(it) }
            Os.MACOS -> names.firstOrNull { File("/Applications/$it.app").isDirectory }
                ?.let { File("/Applications/$it.app/Contents/MacOS").listFiles()?.singleOrNull { f -> f.canExecute() } }?.let { listOf(it.path) }
            Os.LINUX -> when (browser.packaging) {
                "Flatpak" -> browser.root.path.substringAfter("/.var/app/", "").substringBefore('/').ifEmpty { null }?.let { listOf("flatpak", "run", it) }
                "Snap" -> browser.root.path.substringAfter("/snap/", "").substringBefore('/').ifEmpty { null }?.let { listOf("snap", "run", it) }
                else -> System.getenv("PATH").orEmpty().split(File.pathSeparator)
                    .firstNotNullOfOrNull { dir -> names.map { File(dir, it) }.firstOrNull { it.canExecute() } }?.let { listOf(it.path) }
            }
        }
    }

    private fun windowsProgram(name: String): String? {
        val key = "Software\\Microsoft\\Windows\\CurrentVersion\\App Paths\\$name"
        return try {
            listOf(com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER, com.sun.jna.platform.win32.WinReg.HKEY_LOCAL_MACHINE)
                .firstNotNullOfOrNull { root ->
                    if (!com.sun.jna.platform.win32.Advapi32Util.registryKeyExists(root, key)) null
                    else com.sun.jna.platform.win32.Advapi32Util.registryGetStringValue(root, key, "").trim('"').takeIf { File(it).isFile }
                }
        } catch (_: com.sun.jna.platform.win32.Win32Exception) {
            null
        }
    }
}
