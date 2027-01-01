package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.sql.JdbcSql
import com.omersusin.geckorium.core.sql.Sql
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions

enum class Os(val label: String) { WINDOWS("Windows"), MACOS("macOS"), LINUX("Linux") }

/**
 * The computer. Tests give another [home], and then nothing outside of it is
 * looked at. Never read a folder of the user in any other way.
 */
class Machine(val os: Os, val home: File, private val environment: Map<String, String> = emptyMap()) {

    private fun folder(variable: String, other: String): File =
        environment[variable]?.takeIf { it.isNotBlank() }?.let(::File) ?: File(home, other)

    val localAppData: File get() = folder("LOCALAPPDATA", "AppData/Local")
    val roamingAppData: File get() = folder("APPDATA", "AppData/Roaming")
    val applicationSupport: File get() = File(home, "Library/Application Support")
    val config: File get() = folder("XDG_CONFIG_HOME", ".config")

    /** Backups and logs of Geckorium. */
    val ownFolder: File
        get() = when (os) {
            Os.WINDOWS -> File(localAppData, "Geckorium")
            Os.MACOS -> File(applicationSupport, "Geckorium")
            Os.LINUX -> File(folder("XDG_DATA_HOME", ".local/share"), "geckorium")
        }

    /** For copies of browser files. What a crash left behind goes away with the next call. */
    fun newWorkFolder(): File {
        val work = privateFolder(File(privateFolder(ownFolder.toPath()).toFile(), "work").toPath())
        val yesterday = System.currentTimeMillis() - 24 * 60 * 60 * 1000
        for (old in work.toFile().listFiles().orEmpty()) if (old.lastModified() < yesterday) old.deleteRecursively()
        return privateFolder(Files.createTempDirectory(work, "copy")).toFile()
    }

    companion object {
        fun system(): Os = System.getProperty("os.name").lowercase().let {
            when {
                it.startsWith("windows") -> Os.WINDOWS
                it.startsWith("mac") -> Os.MACOS
                else -> Os.LINUX
            }
        }

        /** [home] replaces the folder of the user, for tests and for disks of another computer. */
        fun current(home: File? = null): Machine {
            Sql.driver = JdbcSql
            return if (home != null) Machine(system(), home.absoluteFile)
            else Machine(system(), File(System.getProperty("user.home")), System.getenv())
        }

        /** A folder that other users of this computer cannot open. On Windows the user's own folders already are. */
        fun privateFolder(path: Path): Path {
            Files.createDirectories(path)
            try {
                Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"))
            } catch (_: UnsupportedOperationException) {
                // Windows
            }
            return path
        }
    }
}
