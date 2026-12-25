package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.detect.ProfileMap
import com.omersusin.geckorium.root.RootHelper
import java.util.concurrent.ConcurrentHashMap

data class ChromiumProfile(
    val dataDir: String,
    val baseDir: String,
    val profileDir: String
) {
    val history: String get() = "$profileDir/History"
    val bookmarks: String get() = "$profileDir/Bookmarks"
    val preferences: String get() = "$profileDir/Preferences"
    val securePreferences: String get() = "$profileDir/Secure Preferences"
    val networkCookies: String get() = "$profileDir/Network/Cookies"
    val legacyCookies: String get() = "$profileDir/Cookies"
}

data class GeckoProfile(
    val dataDir: String,
    val filesDir: String,
    /** Null for browsers that keep only the files of Android Components. */
    val profileDir: String?,
    val placesDb: String
)

/**
 * Where a browser keeps its data. Every answer comes through [RootHelper],
 * because an app cannot look into the private folder of another app.
 *
 * Nothing here knows the name of a browser. [ProfileMap] finds the profile by
 * the files that are inside.
 */
object BrowserPaths {

    /** Makes a value safe for a shell command. */
    fun q(value: String): String = RootHelper.shellQuote(value)

    suspend fun exists(path: String): Boolean = existsAll(listOf(path)).isNotEmpty()

    /** Checks many paths with one root command. */
    suspend fun existsAll(paths: List<String>): Set<String> {
        if (paths.isEmpty()) return emptySet()
        val command = paths.mapIndexed { i, path -> "[ -e ${q(path)} ] && echo $i" }.joinToString("; ")
        val found = RootHelper.exec(command).stdout.lineSequence().mapNotNull { it.trim().toIntOrNull() }.toSet()
        return paths.filterIndexed { i, _ -> i in found }.toSet()
    }

    private val dataDirs = ConcurrentHashMap<String, String>()

    /** The private folder of an app for the Android user that runs Geckorium. */
    suspend fun dataDir(pkg: String): String? {
        dataDirs[pkg]?.let { return it }
        // A work profile or a second user has a folder of its own for every app.
        val user = android.os.Process.myUid() / UIDS_PER_USER
        val candidates =
            if (user == 0) listOf("/data/data/$pkg", "/data/user/0/$pkg") else listOf("/data/user/$user/$pkg")
        val existing = existsAll(candidates)
        return candidates.firstOrNull { it in existing }?.also { dataDirs[pkg] = it }
    }

    /** Everything that is known about the profiles of an app, or null when it has no data. */
    suspend fun scan(pkg: String): ProfileMap? = dataDir(pkg)?.let { ProfileMap.scan(it) }

    suspend fun chromiumProfile(pkg: String): ChromiumProfile? = scan(pkg)?.chromium()

    suspend fun geckoProfile(pkg: String): GeckoProfile? = scan(pkg)?.gecko()

    /** Newer Chromium keeps cookies in a subfolder. Both places are in use on Android. */
    suspend fun chromiumCookies(profile: ChromiumProfile): String? =
        firstExisting(profile.networkCookies, profile.legacyCookies)

    suspend fun geckoCookies(profile: GeckoProfile): String? =
        firstExisting(profile.profileDir?.let { "$it/cookies.sqlite" }, "${profile.filesDir}/cookies.sqlite")

    private suspend fun firstExisting(vararg paths: String?): String? {
        val candidates = paths.filterNotNull()
        val existing = existsAll(candidates)
        return candidates.firstOrNull { it in existing }
    }

    /** The Linux user that owns the files of an app. */
    suspend fun uid(pkg: String): String? {
        val dir = dataDir(pkg) ?: return null
        return RootHelper.exec("stat -c '%u' ${q(dir)} 2>/dev/null").stdout.trim().takeIf { it.toIntOrNull() != null }
    }

    private const val UIDS_PER_USER = 100_000
}
