package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile
import java.io.Closeable
import java.io.File

/**
 * Carries files between a browser's folder and a private work folder.
 *
 * All code in this package works on copies: it pulls a file, changes the copy
 * and pushes it back. Android does this with a root shell (RootFiles), a PC
 * with normal file operations (PcFiles).
 */
interface BrowserFiles : Closeable {

    /** A path inside the private work folder. */
    fun local(name: String): File

    /**
     * Copies one file. SQLite side files come along and are folded into the
     * copy. Null when the source is missing, empty or damaged.
     */
    suspend fun pull(source: String, name: String): File?

    /** Text of a small file, or null. */
    suspend fun pullText(source: String): String?

    /** Copies many small files from one folder. Returns the files that arrived, by name. */
    suspend fun pullAll(sourceDir: String, names: List<String>, into: String): Map<String, File>

    /** Swaps a changed file into the browser and verifies it. The old file stays on any error. */
    suspend fun push(local: File, target: String, packageName: String): Boolean

    suspend fun pushText(text: String, target: String, packageName: String): Boolean

    /** Adds files that do not exist in the browser yet: all of them or none. */
    suspend fun pushNew(files: List<File>, targetDir: String, packageName: String): Boolean

    /** Creates a folder that belongs to the browser. */
    suspend fun ensureDir(path: String, packageName: String): Boolean

    suspend fun delete(path: String)

    /** Names in a folder of a browser. Empty when the folder is missing. */
    suspend fun names(dir: String): List<String>

    /** The paths of [paths] that exist. */
    suspend fun existing(paths: List<String>): Set<String>

    suspend fun exists(path: String): Boolean = path in existing(listOf(path))
}

/** Newer Chromium keeps cookies in a subfolder. Both places are in use. */
suspend fun BrowserFiles.cookieFile(profile: ChromiumProfile): String? =
    firstExisting(profile.networkCookies, profile.legacyCookies)

suspend fun BrowserFiles.cookieFile(profile: GeckoProfile): String? =
    firstExisting(profile.profileDir?.let { "$it/cookies.sqlite" }, "${profile.filesDir}/cookies.sqlite")

private suspend fun BrowserFiles.firstExisting(vararg paths: String?): String? {
    val candidates = paths.filterNotNull()
    val found = existing(candidates)
    return candidates.firstOrNull { it in found }
}

private const val SQLITE_HEADER = "SQLite format 3"

fun isSqlite(file: File): Boolean {
    val header = ByteArray(SQLITE_HEADER.length)
    return file.length() > header.size &&
        file.inputStream().use { it.read(header) } == header.size &&
        String(header, Charsets.US_ASCII) == SQLITE_HEADER
}
