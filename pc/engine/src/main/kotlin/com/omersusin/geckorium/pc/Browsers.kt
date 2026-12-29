package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.StandardOpenOption

/** One profile of one browser on this computer. */
class PcProfile(
    val browser: PcBrowser,
    val folder: File,
    /** The name that the user gave it. Private: show it, never log it. */
    val name: String,
    val isDefault: Boolean
) {
    /** For the command line: "brave" or "brave:2". */
    val id: String get() = browser.profiles.indexOf(this).let { if (it <= 0) browser.id else "${browser.id}:${it + 1}" }

    /** "Brave", or "Brave · Work" when there are several. */
    val label: String get() = if (browser.profiles.size > 1) "${browser.label} · $name" else browser.label
}

class PcBrowser(
    /** Short and without spaces, "brave". Unique in one list. */
    val id: String,
    val label: String,
    val engine: EngineKind,
    /** "User Data" of Chromium, the folder with profiles.ini of Firefox. */
    val root: File,
    val version: String,
    /** The row of [KnownBrowser], null for a browser that nobody has listed yet. It works all the same. */
    val known: KnownBrowser?,
    /** "", "Flatpak", "Snap" or "Store" */
    val packaging: String
) {
    var profiles: List<PcProfile> = emptyList()
        internal set
}

/**
 * Names for folders. The list only makes names nicer and tells where the
 * password key is. A browser that is missing here is found as well.
 *
 * [path] is the end of the folder, with "/" and in lower case.
 */
enum class KnownBrowser(
    val label: String,
    val paths: List<String>,
    /** Name of the entry in the keychain of macOS, without " Safe Storage". */
    val keychain: String = "",
    /** Attribute "application" in the Linux keyring. */
    val keyring: String = "",
    val programs: List<String> = emptyList()
) {
    CHROME("Chrome", listOf("google/chrome", "google-chrome"), "Chrome", "chrome", listOf("google-chrome-stable", "google-chrome", "chrome.exe", "Google Chrome")),
    CHROME_BETA("Chrome Beta", listOf("google/chrome beta", "google-chrome-beta"), "Chrome", "chrome", listOf("google-chrome-beta")),
    CHROME_DEV("Chrome Dev", listOf("google/chrome dev", "google-chrome-unstable"), "Chrome", "chrome", listOf("google-chrome-unstable")),
    CHROME_CANARY("Chrome Canary", listOf("google/chrome sxs", "google/chrome canary"), "Chrome", "chrome"),
    CHROMIUM("Chromium", listOf("chromium"), "Chromium", "chromium", listOf("chromium", "chromium-browser", "Chromium")),
    BRAVE("Brave", listOf("bravesoftware/brave-browser"), "Brave", "brave", listOf("brave-browser", "brave", "brave.exe", "Brave Browser")),
    BRAVE_BETA("Brave Beta", listOf("bravesoftware/brave-browser-beta"), "Brave", "brave", listOf("brave-browser-beta")),
    BRAVE_NIGHTLY("Brave Nightly", listOf("bravesoftware/brave-browser-nightly"), "Brave", "brave", listOf("brave-browser-nightly")),
    EDGE("Edge", listOf("microsoft/edge", "microsoft edge", "microsoft-edge"), "Microsoft Edge", "chromium", listOf("microsoft-edge-stable", "microsoft-edge", "msedge.exe", "Microsoft Edge")),
    VIVALDI("Vivaldi", listOf("vivaldi"), "Vivaldi", "chrome", listOf("vivaldi-stable", "vivaldi", "vivaldi.exe", "Vivaldi")),
    OPERA("Opera", listOf("opera software/opera stable", "com.operasoftware.opera", "opera"), "Opera", "chromium", listOf("opera", "opera.exe", "Opera")),
    OPERA_GX("Opera GX", listOf("opera software/opera gx stable", "com.operasoftware.operagx"), "Opera", "chromium"),
    ARC("Arc", listOf("arc"), "Arc", "", listOf("Arc")),
    THORIUM("Thorium", listOf("thorium"), "Thorium", "chromium", listOf("thorium-browser", "Thorium")),
    HELIUM("Helium", listOf("imput/helium", "net.imput.helium"), "Helium", "chromium", listOf("helium")),
    CHROME_FOR_TESTING("Chrome for Testing", listOf("google/chrome for testing", "google-chrome-for-testing"), "Chromium", "chromium"),
    FIREFOX("Firefox", listOf("mozilla/firefox", ".mozilla/firefox", "application support/firefox"), programs = listOf("firefox", "firefox.exe", "Firefox")),
    LIBREWOLF("LibreWolf", listOf("librewolf", ".librewolf", "librewolf/librewolf"), programs = listOf("librewolf", "librewolf.exe", "LibreWolf")),
    WATERFOX("Waterfox", listOf("waterfox", ".waterfox"), programs = listOf("waterfox", "waterfox.exe", "Waterfox")),
    FLOORP("Floorp", listOf("floorp", ".floorp"), programs = listOf("floorp", "floorp.exe", "Floorp")),
    ZEN("Zen", listOf("zen", ".zen"), programs = listOf("zen-browser", "zen", "zen.exe", "Zen Browser")),
    MULLVAD("Mullvad Browser", listOf("mullvad browser", "mullvad/mullvadbrowser"));

    companion object {
        fun of(root: File): KnownBrowser? {
            val path = root.invariantSeparatorsPath.lowercase().removeSuffix("/user data")
            return entries.flatMap { row -> row.paths.filter { path.endsWith("/$it") }.map { row to it } }
                .maxByOrNull { it.second.length }?.first
        }
    }
}

/**
 * Finds browsers by what is in their folders, not by a list of names.
 *
 * Chromium: a file "Local State" and a profile with "History" and "Preferences".
 * Many programs are built on Chromium (chat apps, editors). They have no history.
 * Firefox: "profiles.ini" that names a folder with places.sqlite. A mail
 * program has the same files, so it needs a session store or cookies as well,
 * and Thunderbird is told apart by its address book.
 */
class BrowserFinder(private val machine: Machine) {

    private class Place(val folder: File, val depth: Int, val packaging: String = "")

    fun find(): List<PcBrowser> {
        val found = LinkedHashMap<String, PcBrowser>()
        for (place in places()) walk(place.folder, place.depth) { folder ->
            val key = try { folder.canonicalPath } catch (_: IOException) { folder.absolutePath }
            if (key in found) return@walk true
            (chromium(folder, place.packaging) ?: gecko(folder, place.packaging))?.let { found[key] = it } != null
        }
        return withUniqueIds(found.values.sortedBy { it.label.lowercase() })
    }

    private fun places(): List<Place> = when (machine.os) {
        Os.WINDOWS -> listOf(
            Place(machine.localAppData, 3),
            Place(machine.roamingAppData, 3),
            Place(File(machine.localAppData, "Packages"), 6, "Store")
        )
        Os.MACOS -> listOf(Place(machine.applicationSupport, 3))
        Os.LINUX -> listOf(
            Place(machine.config, 3),
            Place(File(machine.home, ".mozilla"), 1),
            Place(File(machine.home, "snap"), 6, "Snap"),
            Place(File(machine.home, ".var/app"), 5, "Flatpak")
        ) + listOf(".librewolf", ".waterfox", ".floorp", ".zen").map { Place(File(machine.home, it), 0) }
    }

    /** [visit] says true when the folder is a browser. Nothing inside it is searched then. */
    private fun walk(folder: File, depth: Int, visit: (File) -> Boolean) {
        if (!folder.isDirectory || visit(folder) || depth == 0) return
        for (child in folder.listFiles().orEmpty().sorted()) {
            if (child.name.lowercase() in SKIP || !child.isDirectory || Files.isSymbolicLink(child.toPath())) continue
            walk(child, depth - 1, visit)
        }
    }

    private fun chromium(root: File, packaging: String): PcBrowser? {
        val state = File(root, "Local State").takeIf { it.isFile } ?: return null
        val names = profileNames(state)
        // Old Opera has its only profile in the root itself.
        val folders = (listOf(root) + root.listFiles().orEmpty().filter { it.isDirectory && it.name !in NO_PROFILE })
            .filter { File(it, "Preferences").isFile && File(it, "History").isFile }
        if (folders.isEmpty()) return null
        val version = try { File(root, "Last Version").readText().trim() } catch (_: IOException) { "" }
        val known = KnownBrowser.of(root)
        val browser = PcBrowser(known?.name.orEmpty(), known?.label ?: nameOf(root), EngineKind.CHROMIUM, root, version, known, packaging)
        browser.profiles = folders
            .map { PcProfile(browser, it, names[it.name] ?: it.name, it.name == "Default" || it == root) }
            .sortedWith(compareBy({ !it.isDefault }, { it.folder.name.length }, { it.folder.name }))
        return browser
    }

    private fun profileNames(state: File): Map<String, String> = try {
        val cache = JSONObject(state.readText()).optJSONObject("profile")?.optJSONObject("info_cache") ?: JSONObject()
        cache.keySet().associateWith { cache.optJSONObject(it)?.optString("name").orEmpty().ifBlank { it } }
    } catch (_: JSONException) {
        emptyMap()
    } catch (_: IOException) {
        emptyMap()
    }

    private fun gecko(root: File, packaging: String): PcBrowser? {
        val ini = File(root, "profiles.ini").takeIf { it.isFile } ?: return null
        val sections = Ini.read(ini)
        // [Install…] names the profile that the installed program really opens.
        val preferred = sections.filter { it.name.startsWith("Install") }.mapNotNull { it["Default"] }
        val known = KnownBrowser.of(root)
        class Row(val folder: File, val name: String, val first: Boolean)

        val rows = sections.filter { it.name.startsWith("Profile") }.mapNotNull { section ->
            val path = section["Path"] ?: return@mapNotNull null
            val folder = if (section["IsRelative"] == "0") File(path) else File(root, path)
            Row(folder, section["Name"] ?: folder.name, if (preferred.isNotEmpty()) path in preferred else section["Default"] == "1")
        }.filter { File(it.folder, "places.sqlite").isFile && !File(it.folder, "abook.sqlite").isFile }.sortedByDescending { it.first }
        if (rows.isEmpty()) return null
        val version = Ini.read(File(rows[0].folder, "compatibility.ini")).firstNotNullOfOrNull { it["LastVersion"] }
            .orEmpty().substringBefore('_')
        val browser = PcBrowser(known?.name.orEmpty(), known?.label ?: nameOf(root), EngineKind.GECKO, root, version, known, packaging)
        browser.profiles = rows.map { PcProfile(browser, it.folder, it.name, it.first) }
        return browser
    }

    /** ".../Vendor/Some Browser/User Data" is "Some Browser". */
    private fun nameOf(root: File): String {
        val folder = if (root.name.equals("User Data", true) || root.name.equals("Profiles", true)) root.parentFile else root
        return folder.name.removePrefix(".").replaceFirstChar { it.uppercase() }
    }

    private fun withUniqueIds(browsers: List<PcBrowser>): List<PcBrowser> {
        val used = HashSet<String>()
        return browsers.map { old ->
            val base = (old.known?.name ?: old.label).lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifEmpty { "browser" }
            var id = base
            if (!used.add(id)) {
                id = "$base-${old.packaging.lowercase().ifEmpty { "2" }}"
                var number = 2
                while (!used.add(id)) id = "$base-${++number}"
            }
            val label = if (id == base || old.packaging.isEmpty()) old.label else "${old.label} (${old.packaging})"
            PcBrowser(id, label, old.engine, old.root, old.version, old.known, old.packaging).also { new ->
                new.profiles = old.profiles.map { PcProfile(new, it.folder, it.name, it.isDefault) }
            }
        }
    }

    private companion object {
        val SKIP = setOf(
            "temp", "tmp", "cache", "caches", "code cache", "gpucache", "node_modules", "logs", "crashpad", "programs",
            "geckorium", "tempstate", "ac", "pip", "npm-cache", "history", "temporary internet files", "application data"
        )
        val NO_PROFILE = setOf("System Profile", "Guest Profile", "Crashpad")
    }
}

/** The simple text format of profiles.ini. */
internal object Ini {
    class Section(val name: String, private val values: Map<String, String>) {
        operator fun get(key: String): String? = values[key]
    }

    fun read(file: File): List<Section> {
        val text = try { file.readText() } catch (_: IOException) { return emptyList() }
        val sections = ArrayList<Pair<String, HashMap<String, String>>>()
        for (line in text.lineSequence().map { it.trim() }) when {
            line.startsWith("[") && line.endsWith("]") -> sections.add(line.substring(1, line.length - 1) to HashMap())
            '=' in line && sections.isNotEmpty() -> sections.last().second[line.substringBefore('=')] = line.substringAfter('=')
        }
        return sections.map { Section(it.first, it.second) }
    }
}

/** A running browser writes its files at any moment, so nobody may read or change them then. */
object RunningCheck {

    fun isRunning(profile: PcProfile, os: Os): Boolean = when (profile.browser.engine) {
        EngineKind.GECKO -> geckoLock(File(profile.folder, if (os == Os.WINDOWS) "parent.lock" else ".parentlock"))
        else -> chromium(profile.browser.root, os, profile.browser.packaging)
    }

    /** Firefox holds a lock on this file as long as it runs. The file itself stays. */
    private fun geckoLock(file: File): Boolean {
        if (!file.exists()) return false
        return try {
            FileChannel.open(file.toPath(), StandardOpenOption.WRITE).use { channel ->
                val lock = channel.tryLock() ?: return true
                lock.release()
                false
            }
        } catch (_: IOException) {
            true
        } catch (_: OverlappingFileLockException) {
            true
        }
    }

    private fun chromium(root: File, os: Os, packaging: String): Boolean {
        // Windows deletes this file when the browser ends, also after a crash.
        if (os == Os.WINDOWS) return File(root, "lockfile").exists()
        val lock = File(root, "SingletonLock").toPath()
        if (!Files.isSymbolicLink(lock)) return false
        val pid = try {
            Files.readSymbolicLink(lock).toString().substringAfterLast('-').toLongOrNull()
        } catch (_: IOException) {
            null
        } ?: return true
        // The numbers inside a Flatpak are not the numbers of this system. Better ask once too often.
        if (packaging == "Flatpak") return true
        return ProcessHandle.of(pid).map { it.isAlive }.orElse(false)
    }
}

internal fun Diary.browser(role: String, profile: PcProfile) = add(
    DiaryCode.BROWSER, "role" to role, "name" to (profile.browser.known?.name ?: "UNLISTED"), "engine" to profile.browser.engine,
    "version" to profile.browser.version, "packaging" to profile.browser.packaging, "profiles" to profile.browser.profiles.size,
    "default_profile" to profile.isDefault
)
