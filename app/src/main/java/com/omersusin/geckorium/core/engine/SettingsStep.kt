package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.GeckoProfile
import com.omersusin.geckorium.core.capability.TransferCategory.SETTINGS
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumSettings
import com.omersusin.geckorium.core.portable.FenixSettings
import com.omersusin.geckorium.core.portable.GeckoSmallTables
import com.omersusin.geckorium.core.portable.PrefsJs
import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles
import kotlinx.coroutines.CancellationException
import java.io.File

/**
 * Settings of the browser and of websites, inside one engine only. Which
 * settings are a choice of the user is decided in [FenixSettings],
 * [ChromiumSettings] and [PrefsJs]. Ids, counters and dates stay where they are.
 */
internal class SettingsStep(
    private val session: TransferSession,
    private val files: RootFiles,
    private val source: BrowserPlace,
    private val target: BrowserPlace
) {
    private val owner = target.packageName
    private var changed = 0
    private var failed = 0

    suspend fun run() {
        val from = source
        val to = target
        when {
            from is BrowserPlace.Gecko && to is BrowserPlace.Gecko -> gecko(from.profile, to.profile)
            from is BrowserPlace.Chromium && to is BrowserPlace.Chromium -> chromium(from.profile, to.profile)
        }
        session.show("Settings: $changed taken over, $failed files not written")
        session.diary.add(DiaryCode.MERGE, "category" to SETTINGS, "added" to changed, "failed_parts" to failed)
        session.ledger.moved(SETTINGS, changed.toLong())
        if (failed > 0) {
            session.ledger.partial(SETTINGS, CoreMessageId.SETTINGS_NOT_WRITTEN.name)
            session.note(CoreMessageId.SETTINGS_NOT_WRITTEN, target.label)
        }
    }

    private suspend fun gecko(from: GeckoProfile, to: GeckoProfile) {
        val engine = from.profileDir
        val profile = to.profileDir
        if (engine != null && profile != null) {
            part("PREFS_JS") {
                val path = "$profile/prefs.js"
                val old = files.pullText(path)
                val known = PrefsJs.read(old)
                val new = PrefsJs.settings(files.pullText("$engine/prefs.js")).filter { (name, value) -> known[name] != value }
                if (new.isNotEmpty()) write(PrefsJs.merge(old, new), path)
                new.size
            }
            part("PERMISSIONS") { table("$engine/permissions.sqlite", "$profile/permissions.sqlite", GeckoSmallTables::addPermissions) }
        }
        part("SHORTCUTS") { table("${from.dataDir}/databases/top_sites", "${to.dataDir}/databases/top_sites", GeckoSmallTables::addShortcuts) }
        // Only browsers built from Firefox for Android have this file. Others have settings of their own.
        part("APP_CHOICES") { prefs("fenix_preferences.xml", from, to) { FenixSettings.choices(it, source.packageName) } }
        part("SEARCH_ENGINES") { searchEngines("${from.filesDir}/search-engines", "${to.filesDir}/search-engines") }
        part("SEARCH_CHOICE") { prefs("mozac_feature_search_metadata.xml", from, to, FenixSettings::searchChoices) }
    }

    private suspend fun chromium(from: ChromiumProfile, to: ChromiumProfile) {
        part("PREFERENCES") {
            val old = files.pullText(to.preferences) ?: return@part 0
            val merge = ChromiumSettings.merge(old, files.pullText(from.preferences))
            if (merge.changed > 0) write(merge.text, to.preferences)
            merge.changed
        }
        part("APP_CHOICES") {
            xml(
                "${from.dataDir}/shared_prefs/${source.packageName}_preferences.xml",
                "${to.dataDir}/shared_prefs/${target.packageName}_preferences.xml",
                ChromiumSettings::androidChoices
            )
        }
    }

    // ---- Kinds of files ---------------------------------------------------------

    private suspend fun prefs(name: String, from: GeckoProfile, to: GeckoProfile, pick: (String) -> Map<String, String>) =
        xml("${from.dataDir}/shared_prefs/$name", "${to.dataDir}/shared_prefs/$name", pick)

    /** Takes over entries when both browsers have the file. Returns how many are different now. */
    private suspend fun xml(from: String, to: String, pick: (String) -> Map<String, String>): Int {
        val source = files.pullText(from) ?: return 0
        val old = files.pullText(to) ?: return 0
        val known = PrefsXml.entries(old)
        val new = pick(source).filter { (name, element) -> known[name] != element }
        if (new.isNotEmpty()) write(PrefsXml.merge(old, new), to)
        return new.size
    }

    private suspend fun table(from: String, to: String, add: (File, File) -> Int): Int {
        val source = files.pull(from, "table_source.sqlite") ?: return 0
        val target = files.pull(to, "table_target.sqlite") ?: return 0
        val added = add(source, target)
        if (added > 0) check(files.push(target, to, owner)) { "Not written" }
        return added
    }

    /** Search engines that the user added are one small file each. */
    private suspend fun searchEngines(from: String, to: String): Int {
        val known = files.names(to).toSet()
        val new = files.names(from).filter { it.endsWith(".xml") && it !in known }
        if (new.isEmpty()) return 0
        val copies = files.pullAll(from, new, "search_engines").values.toList()
        check(files.ensureDir(to, owner) && files.pushNew(copies, to, owner)) { "Not written" }
        return copies.size
    }

    private suspend fun write(text: String, path: String) = check(files.pushText(text, path, owner)) { "Not written" }

    /** The parts have nothing to do with each other. If one fails, its file stays as it was and the next goes on. */
    private suspend fun part(name: String, work: suspend () -> Int) {
        session.checkCancelled()
        try {
            val count = work()
            session.diary.add(DiaryCode.MERGE, "category" to SETTINGS, "part" to name, "added" to count)
            changed += count
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            session.show("Settings: one file was left out (${e.javaClass.simpleName})")
            session.diary.error("SETTINGS_$name", e)
            failed++
        }
    }
}
