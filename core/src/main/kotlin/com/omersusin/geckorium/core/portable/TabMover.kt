package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile
import java.io.File
import java.util.Locale

/** What happened to the open tabs. */
sealed interface TabOutcome {
    data class Placed(val added: Int, val alreadyOpen: Int) : TabOutcome

    /** This browser keeps its tabs in a form nobody may write. Open them one by one. */
    object NeedsOpening : TabOutcome
    object WriteFailed : TabOutcome
}

/** Reads and writes tab lists directly, without starting a browser. */
class TabMover(private val files: BrowserFiles) {

    /** Null when the browser does not use this storage. */
    suspend fun read(source: BrowserPlace): List<PortableTab>? = when (source) {
        is BrowserPlace.Chromium -> read(source.profile)
        is BrowserPlace.Gecko -> read(source.profile)
    }

    suspend fun write(target: BrowserPlace, tabs: List<PortableTab>, nowMillis: Long): TabOutcome = when (target) {
        is BrowserPlace.Chromium -> write(target.profile, target.packageName, tabs, nowMillis)
        is BrowserPlace.Gecko -> write(target.profile, target.packageName, tabs, nowMillis)
    }

    private suspend fun read(profile: GeckoProfile): List<PortableTab>? =
        FenixSession.read(files.pullText(sessionFile(profile)))
            ?: FenixSession.read(files.pullText(sessionFile(profile) + ".bak"))

    private suspend fun read(profile: ChromiumProfile): List<PortableTab>? {
        val dir = tabDir(profile)
        val names = files.names(dir)
        val lists = names.filter { ChromiumTabs.isListFile(it) || it == ARCHIVE_LIST }
        if (lists.isEmpty()) return null
        val entries = files.pullAll(dir, lists, "source_lists").values
            .mapNotNull { ChromiumTabs.parseList(it.readBytes()) }
            .flatMap { it.regular }
            .distinctBy { it.id }
        val present = names.toSet()
        val stateNames = entries.flatMap { entry -> ChromiumTabs.stateFileNames(entry.id).filter { it in present } }
        val states = files.pullAll(dir, stateNames, "source_tabs")
        return entries.map { entry ->
            val state = ChromiumTabs.stateFileNames(entry.id).firstNotNullOfOrNull { name ->
                states[name]?.let { ChromiumTabs.readState(name, it.readBytes()) }
            }
            PortableTab(
                url = entry.url.ifEmpty { state?.url.orEmpty() },
                title = state?.title.orEmpty(),
                lastAccessMillis = state?.timestampMillis ?: 0,
                chromiumState = state?.contents
            )
        }
    }

    private suspend fun write(profile: GeckoProfile, packageName: String, tabs: List<PortableTab>, nowMillis: Long): TabOutcome {
        // Only browsers built on Android Components keep places.sqlite here.
        if (!profile.placesDb.startsWith(profile.filesDir + "/places")) return TabOutcome.NeedsOpening
        val path = sessionFile(profile)
        val text = files.pullText(path)
        val open = FenixSession.read(text).orEmpty().map { it.url }.toSet()
        val fresh = fresh(tabs, open)
        if (fresh.isEmpty()) return TabOutcome.Placed(0, tabs.size)
        val next = FenixSession.append(text, fresh, nowMillis) ?: return TabOutcome.NeedsOpening
        if (!files.pushText(next, path, packageName)) return TabOutcome.WriteFailed
        return TabOutcome.Placed(fresh.size, tabs.size - fresh.size)
    }

    private suspend fun write(profile: ChromiumProfile, packageName: String, tabs: List<PortableTab>, nowMillis: Long): TabOutcome {
        val settings = files.pullText("${profile.dataDir}/shared_prefs/${packageName}_preferences.xml").orEmpty()
        // Newer Chromium can move the list into a database. 1 means "files".
        val store = AUTHORITATIVE_STORE.find(settings)?.groupValues?.get(1)
        if (store != null && store != "1") return TabOutcome.NeedsOpening

        val dir = tabDir(profile)
        val names = files.names(dir)
        val lists = files.pullAll(dir, names.filter { ChromiumTabs.isListFile(it) || it == ARCHIVE_LIST }, "target_lists")
            .mapValues { ChromiumTabs.parseList(it.value.readBytes()) }
        if (lists.values.any { it == null }) return TabOutcome.NeedsOpening
        val known = lists.values.filterNotNull().flatMap { it.regular + it.incognito }
        val regularUrls = lists.values.filterNotNull().flatMap { it.regular }.map { it.url }.toSet()
        val fresh = fresh(tabs, regularUrls)
        if (fresh.isEmpty()) return TabOutcome.Placed(0, tabs.size)

        val firstId = maxOf(
            known.maxOfOrNull { it.id } ?: 0,
            names.mapNotNull(ChromiumTabs::idFromFileName).maxOrNull() ?: 0,
            (NEXT_ID.find(settings)?.groupValues?.get(1)?.toIntOrNull() ?: 0) - 1
        ) + 1
        val folder = files.local("target_tabs").apply { mkdirs() }
        val entries = ArrayList<ChromiumTabs.Entry>()
        val written = ArrayList<File>()
        fresh.forEachIndexed { index, tab ->
            val id = firstId + index
            val time = tab.lastAccessMillis.takeIf { it > 0 } ?: nowMillis
            val contents = tab.chromiumState ?: NavigationState.single(tab.url, tab.title, time)
            entries.add(ChromiumTabs.Entry(id, tab.url))
            written.add(File(folder, "tab$id").apply { writeBytes(ChromiumTabs.encodeState(id, time, contents)) })
        }
        val list = files.local("new_list").apply {
            writeBytes(ChromiumTabs.encodeList(ChromiumTabs.append(lists[ChromiumTabs.LIST_FILE], entries)))
        }
        val placed = files.ensureDir("${profile.dataDir}/app_tabs", packageName) &&
            files.ensureDir(dir, packageName) &&
            // The tabs first. A list that names missing files loads every page.
            files.pushNew(written, dir, packageName) &&
            files.push(list, "$dir/${ChromiumTabs.LIST_FILE}", packageName)
        return if (placed) TabOutcome.Placed(fresh.size, tabs.size - fresh.size) else TabOutcome.WriteFailed
    }

    private fun fresh(tabs: List<PortableTab>, open: Set<String>): List<PortableTab> =
        tabs.filter { isMovableUrl(it.url) && it.url !in open }
            .map { if (it.title.isNotBlank()) it else it.withTitle(hostOf(it.url)) }

    private fun PortableTab.withTitle(title: String) =
        PortableTab(url, title, lastAccessMillis, chromiumState, geckoState)

    private fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').removePrefix("www.").lowercase(Locale.ROOT)

    private fun sessionFile(profile: GeckoProfile) = "${profile.filesDir}/${FenixSession.FILE}"
    private fun tabDir(profile: ChromiumProfile) = "${profile.dataDir}/app_tabs/0"

    private companion object {
        /** Tabs that Chrome put away after some weeks. */
        const val ARCHIVE_LIST = "tab_statearchived"
        val AUTHORITATIVE_STORE =
            Regex("name=\"Chrome\\.TabPersistence\\.CurrentAuthoritativeStore\\.0\"\\s+value=\"(-?\\d+)\"")
        val NEXT_ID =
            Regex("name=\"org\\.chromium\\.chrome\\.browser\\.tab\\.TabIdManager\\.NEXT_ID\"\\s+value=\"(\\d+)\"")
    }
}
