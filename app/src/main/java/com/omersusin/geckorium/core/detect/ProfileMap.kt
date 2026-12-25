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
class ProfileMap(
    val dataDir: String,
    val files: List<Found>,
    private val ini: String = "",
    private val lastUsed: String = "",
    /** Chromium preference files that contain [EXTENSION_PROOF] or [GOOGLE_PROOF]. */
    private val withExtensions: Set<String> = emptySet(),
    private val withGooglePasswords: Set<String> = emptySet()
) {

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

    private val chromiumFolder: String? = chromiumFolders.maxWithOrNull(
        compareBy<String> { it.substringAfterLast('/') == lastUsed }
            // The profile with the most data is the one that people use.
            .thenBy { folder -> files.filter { it.folder == folder && it.name in CHROMIUM_MARKERS }.sumOf { it.size } }
            .thenBy { it.endsWith("/Default") }
    )

    fun chromium(): ChromiumProfile? = chromiumFolder?.let { folder ->
        ChromiumProfile(
            dataDir = dataDir,
            baseDir = "$dataDir/${folder.substringBeforeLast('/')}",
            profileDir = "$dataDir/$folder"
        )
    }

    /**
     * Whether this Chromium browser was built with extensions. Such a build
     * writes its version into the extension part of its preferences at every
     * start. Null while the browser has never been opened.
     */
    val runsExtensions: Boolean?
        get() = chromiumFolder?.let { "$it/$PREFERENCES" }?.takeIf { it in present }?.let { it in withExtensions }

    /** Chrome can hand all passwords over to Google Password Manager. Its own file is then empty, old or gone. */
    val keepsPasswordsAtGoogle: Boolean
        get() = chromiumFolder?.let { "$it/$PREFERENCES" in withGooglePasswords || "$it/$LOGINS" !in present } ?: false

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
        private const val PREFERENCES = "Preferences"
        private const val LOGINS = "Login Data"
        private const val PLACES = "places.sqlite"
        private const val PROFILES_INI = "profiles.ini"
        private val CHROMIUM_MARKERS = setOf("History", PREFERENCES, "Bookmarks", "Cookies", LOGINS, "Web Data")
        private val GECKO_MARKERS = setOf("prefs.js", "times.json", "compatibility.ini", "extensions.json", "cookies.sqlite", PLACES)
        private val NOT_A_USER = setOf("Guest Profile", "System Profile", "Network")

        /** The copy of Chromium inside an app, and caches, are not a browser's own data. */
        private val SKIPPED = listOf("cache", "code_cache", "app_webview*", "app_textures", "no_backup", "lib")

        /** "extensions.last_chrome_version", see extensions/browser/pref_names.h in Chromium. */
        private const val EXTENSION_PROOF = "\"last_chrome_version\":"

        /** 2 = "on" in password_manager::prefs::UseUpmLocalAndSeparateStoresState. */
        private const val GOOGLE_PROOF = "\"passwords_use_upm_local_and_separate_stores\":2"

        /** One root call. Prints "size time path" lines, then a few small texts. */
        internal fun command(dataDir: String): String {
            fun anyOf(names: Collection<String>) = names.joinToString(" -o ") { "-name '$it'" }
            fun find(names: Collection<String>, action: String) =
                "find . -maxdepth 5 \\( -type d \\( ${anyOf(SKIPPED)} \\) -prune \\) -o " +
                    "\\( -type f \\( ${anyOf(names)} \\) -exec $action {} + \\) 2>/dev/null; "
            return "cd ${RootHelper.shellQuote(dataDir)} 2>/dev/null || exit 0; " +
                find(CHROMIUM_MARKERS + GECKO_MARKERS + LOCAL_STATE + PROFILES_INI, "stat -c '%s %Y %n'") +
                "echo $INI_MARK; cat files/mozilla/profiles.ini 2>/dev/null; " +
                "echo; echo $LAST_MARK; cat */'Local State' 2>/dev/null | grep -o '\"last_used\":\"[^\"]*\"' | head -1; " +
                "echo $EXTENSIONS_MARK; " + find(listOf(PREFERENCES), "grep -lF '$EXTENSION_PROOF'") +
                "echo $GOOGLE_MARK; " + find(listOf(PREFERENCES), "grep -lF '$GOOGLE_PROOF'")
        }

        internal fun parse(dataDir: String, output: String): ProfileMap {
            fun part(mark: String, next: String) = output.substringAfter(mark, "").substringBefore(next)
            fun paths(text: String) = text.lineSequence().map { it.trim().removePrefix("./") }.filter { it.isNotEmpty() }.toSet()
            val files = output.substringBefore(INI_MARK).lineSequence().mapNotNull { line ->
                val parts = line.trim().split(' ', limit = 3)
                val size = parts.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
                val time = parts.getOrNull(1)?.toLongOrNull() ?: return@mapNotNull null
                val path = parts.getOrNull(2)?.removePrefix("./") ?: return@mapNotNull null
                Found(path, size, time)
            }.toList()
            return ProfileMap(
                dataDir = dataDir,
                files = files,
                ini = part(INI_MARK, LAST_MARK),
                lastUsed = part(LAST_MARK, EXTENSIONS_MARK).trim().removePrefix("\"last_used\":\"").removeSuffix("\""),
                withExtensions = paths(part(EXTENSIONS_MARK, GOOGLE_MARK)),
                withGooglePasswords = paths(output.substringAfter(GOOGLE_MARK, ""))
            )
        }

        suspend fun scan(dataDir: String): ProfileMap = parse(dataDir, RootHelper.exec(command(dataDir)).stdout)

        private const val INI_MARK = "__PROFILES_INI__"
        private const val LAST_MARK = "__LAST_USED__"
        private const val EXTENSIONS_MARK = "__RUNS_EXTENSIONS__"
        private const val GOOGLE_MARK = "__GOOGLE_PASSWORDS__"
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
