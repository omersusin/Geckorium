package com.omersusin.geckorium.core.detect

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.EngineDetector
import com.omersusin.geckorium.core.GeckoProfile
import com.omersusin.geckorium.root.RootHelper

/**
 * Finds the profiles of a browser by what is inside its private folder.
 *
 * No browser names, no fixed folder names: a Chromium profile is a folder with
 * Chromium's files in it, wherever a fork decided to put it. The whole picture
 * comes from one root command ([command]); everything after that is plain code
 * with unit tests.
 */
class ProfileMap(val dataDir: String, val files: List<Found>, private val ini: String = "", private val lastUsed: String = "") {

    /** A marker file. [path] is relative to the app's data folder. */
    class Found(val path: String, val size: Long, val modified: Long) {
        val name: String get() = path.substringAfterLast('/')
        val folder: String get() = path.substringBeforeLast('/', "")
    }

    private val present = files.mapTo(HashSet()) { it.path }

    // ---- Chromium ---------------------------------------------------------

    /**
     * Folders that hold a browser profile. One marker alone is not enough,
     * because many apps have a file called "History".
     */
    private val chromiumFolders: List<String> = files
        .filter { it.name in CHROMIUM_MARKERS && it.folder.contains('/') }
        .groupBy { it.folder }
        .filter { (folder, found) ->
            found.size >= 2 || "${folder.substringBeforeLast('/')}/$LOCAL_STATE" in present
        }
        .keys.filter { it.substringAfterLast('/') !in NOT_A_USER }

    fun chromium(): ChromiumProfile? {
        val folder = chromiumFolders.maxWithOrNull(
            compareBy<String> { it.substringAfterLast('/') == lastUsed }
                // The profile with the most data is the one that people use.
                .thenBy { folder -> files.filter { it.folder == folder && it.name in CHROMIUM_MARKERS }.sumOf { it.size } }
                .thenBy { it.endsWith("/Default") }
        ) ?: return null
        return ChromiumProfile(
            dataDir = dataDir,
            baseDir = "$dataDir/${folder.substringBeforeLast('/')}",
            profileDir = "$dataDir/$folder"
        )
    }

    // ---- Gecko --------------------------------------------------------------

    private val geckoFolders: List<Found> = files.filter { it.name in GECKO_MARKERS && it.folder != "files" }

    fun gecko(): GeckoProfile? {
        val profile = geckoProfileFolder()
        // Browsers built on Android Components keep history beside the profile.
        val places = files.filter { it.name == PLACES }
            .maxWithOrNull(compareBy<Found> { it.path == "files/$PLACES" }.thenBy { it.folder == profile }.thenBy { it.modified })
        if (profile == null && places == null) return null
        return GeckoProfile(
            dataDir = dataDir,
            filesDir = "$dataDir/files",
            profileDir = profile?.let { "$dataDir/$it" },
            placesDb = "$dataDir/${places?.path ?: "files/$PLACES"}"
        )
    }

    /**
     * profiles.ini knows which profile the browser opens. Taking the first or
     * the newest folder can mean copying data where nobody will ever see it.
     */
    private fun geckoProfileFolder(): String? {
        val folders = geckoFolders.groupBy { it.folder }.filter { (folder, found) -> !isMadeUp(folder, found) }
        val root = files.firstOrNull { it.name == PROFILES_INI }?.folder ?: "files/mozilla"
        for (path in GeckoIni.candidates(ini)) {
            val folder = if (path.startsWith("/")) path.removePrefix("$dataDir/") else "$root/$path"
            if (folder in folders) return folder
        }
        return folders.maxByOrNull { (_, found) -> found.maxOf { it.modified } }?.key
    }

    /**
     * Early versions of this app created "migrator.<time>.default" themselves.
     * Such a folder is a profile only after the browser has really used it.
     */
    private fun isMadeUp(folder: String, found: List<Found>): Boolean =
        folder.substringAfterLast('/').startsWith("migrator.") &&
            found.none { it.name == "times.json" || it.name == "compatibility.ini" }

    // ---- For both ------------------------------------------------------------

    fun exists(absolute: String): Boolean = absolute.removePrefix("$dataDir/") in present

    /** Evidence for the engine, for browsers that no list knows. */
    val signals: EngineDetector.ProfileSignals
        get() = EngineDetector.ProfileSignals(
            gecko = geckoFolders.isNotEmpty() || "files/$PLACES" in present,
            chromium = chromiumFolders.isNotEmpty()
        )

    companion object {
        private const val LOCAL_STATE = "Local State"
        private const val PLACES = "places.sqlite"
        private const val PROFILES_INI = "profiles.ini"
        private val CHROMIUM_MARKERS = setOf("History", "Preferences", "Bookmarks", "Cookies", "Login Data", "Web Data")
        private val GECKO_MARKERS = setOf("prefs.js", "times.json", "compatibility.ini", "extensions.json", "cookies.sqlite", PLACES)
        private val NOT_A_USER = setOf("Guest Profile", "System Profile", "Network")

        /** The copy of Chromium inside an app, and caches, are not a browser's own data. */
        private val SKIPPED = listOf("cache", "code_cache", "app_webview*", "app_textures", "no_backup", "lib")

        /** One root call. Prints "size time path" lines, then the two small texts. */
        internal fun command(dataDir: String): String {
            val skip = SKIPPED.joinToString(" -o ") { "-name '$it'" }
            val names = (CHROMIUM_MARKERS + GECKO_MARKERS + LOCAL_STATE + PROFILES_INI).joinToString(" -o ") { "-name '$it'" }
            return "cd ${RootHelper.shellQuote(dataDir)} 2>/dev/null || exit 0; " +
                "find . -maxdepth 5 \\( -type d \\( $skip \\) -prune \\) -o " +
                "\\( -type f \\( $names \\) -exec stat -c '%s %Y %n' {} + \\) 2>/dev/null; " +
                "echo $INI_MARK; cat files/mozilla/profiles.ini 2>/dev/null; " +
                "echo; echo $LAST_MARK; cat */'Local State' 2>/dev/null | grep -o '\"last_used\":\"[^\"]*\"' | head -1"
        }

        internal fun parse(dataDir: String, output: String): ProfileMap {
            val list = output.substringBefore(INI_MARK)
            val rest = output.substringAfter(INI_MARK, "")
            val files = list.lineSequence().mapNotNull { line ->
                val parts = line.trim().split(' ', limit = 3)
                val size = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                val time = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
                val path = parts.getOrNull(2)?.removePrefix("./") ?: return@mapNotNull null
                Found(path, size, time)
            }.toList()
            val last = rest.substringAfter(LAST_MARK, "").trim()
                .removePrefix("\"last_used\":\"").removeSuffix("\"")
            return ProfileMap(dataDir, files, rest.substringBefore(LAST_MARK), last)
        }

        suspend fun scan(dataDir: String): ProfileMap = parse(dataDir, RootHelper.exec(command(dataDir)).stdout)

        private const val INI_MARK = "__PROFILES_INI__"
        private const val LAST_MARK = "__LAST_USED__"
    }
}

/** Reads profiles.ini, the file in which Firefox names its profiles. */
internal object GeckoIni {

    /** Paths in the order in which Firefox would pick them. */
    fun candidates(text: String): List<String> {
        var section = ""
        var path = ""
        val installed = ArrayList<String>()
        val default = ArrayList<String>()
        val others = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            when {
                line.startsWith("[") -> {
                    section = line
                    path = ""
                }
                line.startsWith("Path=") -> {
                    path = line.substringAfter('=').trim()
                    others.add(path)
                }
                section.startsWith("[Install") && line.startsWith("Default=") ->
                    installed.add(line.substringAfter('=').trim())
                section.startsWith("[Profile") && line == "Default=1" -> default.add(path)
            }
        }
        return (installed + default + others).filter { it.isNotEmpty() }.distinct()
    }
}
