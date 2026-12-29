package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.GeckoProfile
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.capability.TransferCategory.EXTENSIONS
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionPlan
import com.omersusin.geckorium.core.extensions.ExtensionReader
import com.omersusin.geckorium.core.extensions.ExtensionTwins
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumExtensions
import com.omersusin.geckorium.core.portable.GeckoAddonStorage
import com.omersusin.geckorium.core.portable.GeckoAddons
import com.omersusin.geckorium.core.portable.LevelDb
import com.omersusin.geckorium.core.portable.PrefsJs
import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.root.RootHelper
import org.json.JSONException

/**
 * Extensions. What can move depends on the pair:
 *
 *   Firefox  -> Firefox    program, settings, permissions and registration
 *   Chromium -> Chromium   program, settings and registration
 *   Firefox  -> Chromium   the settings, the program has to come from the store
 *   Chromium -> Firefox    nothing, the user gets the list with links
 *
 * The program files are copied first and registered last. A browser that finds
 * a registration without a program throws the settings away, too.
 */
internal class ExtensionStep(
    private val session: TransferSession,
    private val files: RootFiles,
    private val source: BrowserPlace,
    private val target: BrowserPlace,
    private val options: MigrationOptions,
    private val twins: ExtensionTwins
) {
    private val reader = ExtensionReader(files)
    private val owner = target.packageName

    suspend fun run() {
        val from = source
        val to = target
        val chosen = when (from) {
            is BrowserPlace.Gecko -> reader.gecko(from.profile)
            is BrowserPlace.Chromium -> reader.chromium(from.profile)
        }.filter { options.isExtensionSelected(it.id) }
        session.diary.add(
            DiaryCode.READ, "category" to EXTENSIONS, "chosen" to chosen.size, "from" to from.javaClass.simpleName, "to" to to.javaClass.simpleName
        )
        if (chosen.isEmpty()) {
            session.show("Extensions: nothing to move")
            return session.ledger.moved(EXTENSIONS, 0)
        }
        when (from) {
            is BrowserPlace.Gecko -> when (to) {
                is BrowserPlace.Gecko -> copied(chosen, copyGecko(from.profile, to.profile, chosen))
                is BrowserPlace.Chromium -> bridge(from.profile, to.profile, chosen)
            }
            is BrowserPlace.Chromium -> when (to) {
                is BrowserPlace.Chromium -> copied(chosen, copyChromium(from.profile, to.profile, chosen))
                is BrowserPlace.Gecko -> fromStore(chosen, reader.gecko(to.profile))
            }
        }
    }

    // ---- Firefox to Firefox ---------------------------------------------------

    private suspend fun copyGecko(from: GeckoProfile, to: GeckoProfile, chosen: List<BrowserExtension>): Set<String> {
        val (root, registered) = reader.geckoRoot(from) ?: return emptySet()
        val profile = to.profileDir ?: return emptySet()
        val prefs = PrefsJs.read(files.pullText("$root/prefs.js"))
        val uuids = GeckoAddons.uuids(prefs)
        val programs = GeckoAddons.list(registered).associate { it.id to it.path }
        val stored = files.names("$root/$STORAGE")
        val beside = chosen.flatMap { listOf(programs[it.id], "$root/extensions/${it.id}.xpi", "$root/$OLD_DATA/${it.id}") }
        val there = BrowserPaths.existsAll(beside.filterNotNull())

        val ids = copy(chosen) { extension ->
            val id = extension.id
            val program = listOf(programs[id], "$root/extensions/$id.xpi").firstOrNull { it in there } ?: return@copy null
            val data = uuids[id]?.let { GeckoAddonStorage.folders(stored, it) }.orEmpty().map { "$STORAGE/$it" } +
                listOf("$OLD_DATA/$id").filter { "$root/$it" in there }
            listOf(program to "$profile/extensions/$id.xpi") + data.map { "$root/$it" to "$profile/$it" }
        }
        if (ids.isEmpty()) return ids

        val oldPrefs = files.pullText("$profile/prefs.js")
        val known = PrefsJs.read(oldPrefs)
        val changes = GeckoAddons.prefChanges(known, prefs, ids)
        val permissions = GeckoAddons.mergePermissions(
            files.pullText("$profile/${GeckoAddons.PERMISSIONS_FILE}"),
            files.pullText("$root/${GeckoAddons.PERMISSIONS_FILE}"),
            ids
        )
        val old = files.pullText("$profile/${GeckoAddons.FILE}")
        val done = files.pushText(PrefsJs.merge(oldPrefs, changes), "$profile/prefs.js", owner) &&
            (permissions == null || files.pushText(permissions, "$profile/${GeckoAddons.PERMISSIONS_FILE}", owner)) &&
            files.pushText(
                GeckoAddons.merge(old, registered, ids, asBrowserWrites(profile)), "$profile/${GeckoAddons.FILE}", owner
            )
        session.diary.add(
            DiaryCode.MERGE, "category" to EXTENSIONS, "part" to "REGISTRATION", "programs" to ids.size, "prefs_changed" to changes.size,
            "permissions" to (permissions != null), "written" to done
        )
        if (!done) {
            // Without a registration the programs would be strangers in the profile.
            val before = GeckoAddons.list(old).mapTo(HashSet()) { it.id }
            for (id in ids - before) files.delete("$profile/extensions/$id.xpi")
            return emptySet()
        }
        files.delete("$profile/${GeckoAddons.STARTUP_CACHE}")
        syncedSettings(root, profile, ids)
        dropReplacedData(profile, GeckoAddons.uuids(known), uuids, ids)
        QuotaCache.forget(files, profile, owner)
        forgetSwitches(to)
        return ids
    }

    /** Settings that add-ons keep in storage.sync are in one table for all of them. */
    private suspend fun syncedSettings(root: String, profile: String, ids: Set<String>) {
        val path = "$profile/${GeckoAddonStorage.SYNC_FILE}"
        val from = files.pull("$root/${GeckoAddonStorage.SYNC_FILE}", "sync_source.sqlite") ?: return
        val to = files.pull(path, "sync_target.sqlite") ?: return
        if (GeckoAddonStorage.mergeSync(from, to, ids) > 0) files.push(to, path, owner)
    }

    /** An add-on that was in the target before had data under another uuid. Nobody can find it any more. */
    private suspend fun dropReplacedData(
        profile: String,
        before: Map<String, String>,
        now: Map<String, String>,
        ids: Set<String>
    ) {
        val unused = ids.mapNotNull { id -> before[id]?.takeIf { it != now[id] } }
        if (unused.isEmpty()) return
        val names = files.names("$profile/$STORAGE")
        val folders = unused.flatMap { GeckoAddonStorage.folders(names, it) }
        if (folders.isEmpty()) return
        RootHelper.exec("rm -rf " + folders.joinToString(" ") { BrowserPaths.q("$profile/$STORAGE/$it") })
    }

    /** Some browsers keep a list of the add-ons that are on. An add-on that is not in it would stay off. */
    private suspend fun forgetSwitches(profile: GeckoProfile) {
        val folder = "${profile.dataDir}/shared_prefs"
        val found = RootHelper.exec("grep -l 'name=\"$SWITCHES' ${BrowserPaths.q(folder)}/*.xml 2>/dev/null").outputLines
        for (path in found.filter { it.startsWith(folder) }) {
            val xml = files.pullText(path) ?: continue
            files.pushText(PrefsXml.remove(xml) { it.startsWith(SWITCHES) }, path, owner)
        }
    }

    /** Browsers write the path of the current Android user. Both paths lead to the same folder. */
    private fun asBrowserWrites(path: String) =
        if (path.startsWith("/data/data/")) "/data/user/0/" + path.removePrefix("/data/data/") else path

    // ---- Chromium to Chromium ---------------------------------------------------

    private suspend fun copyChromium(from: ChromiumProfile, to: ChromiumProfile, chosen: List<BrowserExtension>): Set<String> {
        val current = files.pullText(to.preferences) ?: return emptySet()
        val there = BrowserPaths.existsAll(chosen.flatMap { ChromiumExtensions.folders(it.id) }.map { "${from.profileDir}/$it" })
        val ids = copy(chosen) { extension ->
            val folders = ChromiumExtensions.folders(extension.id).filter { "${from.profileDir}/$it" in there }
            // The first folder is the program. Without it there is nothing to register.
            if (folders.firstOrNull() != ChromiumExtensions.folders(extension.id).first()) return@copy null
            folders.map { "${from.profileDir}/$it" to "${to.profileDir}/$it" }
        }
        if (ids.isEmpty()) return ids
        val merged = ChromiumExtensions.merge(current, files.pullText(from.preferences), ids)
        val done = files.pushText(merged, to.preferences, owner)
        session.diary.add(DiaryCode.MERGE, "category" to EXTENSIONS, "part" to "REGISTRATION", "programs" to ids.size, "written" to done)
        return if (done) ids else emptySet()
    }

    /**
     * Copies what [paths] names for each extension and returns the ids of the
     * extensions that arrived completely. Labels are numbers, so the log never
     * shows what somebody has installed.
     */
    private suspend fun copy(
        chosen: List<BrowserExtension>,
        paths: (BrowserExtension) -> List<Pair<String, String>>?
    ): Set<String> {
        val uid = BrowserPaths.uid(owner) ?: return emptySet()
        val parts = chosen.mapIndexedNotNull { i, extension ->
            paths(extension)?.let { list -> extension.id to list.map { (from, to) -> CopyItem(from, to, "extension-${i + 1}") } }
        }
        session.show("Extensions: copying ${parts.size} of ${chosen.size}")
        val result = session.script.copy(parts.flatMap { it.second }, uid, files)
        session.checkCancelled()
        val failed = result.events.filter { it.code == "COPY" && it.status != "OK" }.mapTo(HashSet()) { it.itemId }
        session.diary.add(
            DiaryCode.PUSH, "category" to EXTENSIONS, "with_program" to parts.size, "of" to chosen.size,
            "items" to parts.sumOf { it.second.size }, "failed_items" to failed.size
        )
        return parts.filter { (_, items) -> items.none { it.label in failed } }.mapTo(LinkedHashSet()) { it.first }
    }

    private suspend fun copied(chosen: List<BrowserExtension>, ids: Set<String>) {
        val left = chosen.filter { it.id !in ids }
        session.show("Extensions: ${ids.size} moved, ${left.size} not")
        session.ledger.moved(EXTENSIONS, ids.size.toLong(), left.size.toLong())
        if (ids.isEmpty()) session.ledger.failed(EXTENSIONS, CoreMessageId.EXT_NOT_COPIED.name)
        if (left.isNotEmpty()) session.note(CoreMessageId.EXT_NOT_COPIED, left.joinToString { it.name })
    }

    // ---- To the other engine --------------------------------------------------------

    private suspend fun bridge(from: GeckoProfile, to: ChromiumProfile, chosen: List<BrowserExtension>) {
        val installed = reader.chromium(to)
        val root = reader.geckoRoot(from)?.first ?: return fromStore(chosen, installed)
        val uuids = GeckoAddons.uuids(PrefsJs.read(files.pullText("$root/prefs.js")))
        val stored = files.names("$root/$STORAGE")
        var ready = 0
        for (extension in chosen) {
            session.checkCancelled()
            val id = twins.twin(extension.id) ?: ExtensionPlan.find(extension, installed, twins)?.id ?: continue
            val values = settingsOf(root, extension.id, uuids[extension.id]?.let { GeckoAddonStorage.folders(stored, it) }.orEmpty())
            if (values.isNotEmpty() && addSettings(values, "${to.profileDir}/Local Extension Settings/$id")) ready++
        }
        session.diary.add(DiaryCode.MERGE, "category" to EXTENSIONS, "part" to "BRIDGE", "chosen" to chosen.size, "installed" to installed.size, "settings_written" to ready)
        if (ready > 0) session.note(CoreMessageId.EXT_SETTINGS_READY, ready, target.label)
        fromStore(chosen, installed)
    }

    /** storage.local of one add-on. The keys are the same in both engines, the files are not. */
    private suspend fun settingsOf(root: String, id: String, folders: List<String>): Map<String, String> {
        for (folder in folders) {
            val idb = "$root/$STORAGE/$folder/idb"
            for (name in files.names(idb).filter { it.endsWith(".sqlite") }) {
                val copy = files.pull("$idb/$name", "addon.sqlite") ?: continue
                val values = GeckoAddonStorage.local(copy) ?: continue
                if (values.isNotEmpty()) return asJson(values)
            }
        }
        return asJson(GeckoAddonStorage.legacy(files.pullText("$root/$OLD_DATA/$id/storage.js")))
    }

    private fun asJson(values: Map<String, Any?>): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for ((name, value) in values) {
            try {
                result[name] = GeckoAddonStorage.json(value)
            } catch (_: JSONException) {
                // Infinity and "not a number" exist in JavaScript, not in JSON.
                continue
            }
        }
        return result
    }

    private suspend fun addSettings(values: Map<String, String>, folder: String): Boolean {
        val uid = BrowserPaths.uid(owner) ?: return false
        val local = files.local("extension_settings")
        return try {
            local.deleteRecursively()
            local.mkdirs()
            files.pullAll(folder, files.names(folder), local.name)
            LevelDb.mergeSettings(local, values).added > 0 &&
                session.script.copy(listOf(CopyItem(local.absolutePath, folder, "extension-settings")), uid, files).ok
        } finally {
            local.deleteRecursively()
        }
    }

    private fun fromStore(chosen: List<BrowserExtension>, installed: List<BrowserExtension>) =
        StoreExtensions(session, twins, target).run(chosen, installed)

    private companion object {
        private const val STORAGE = "storage/default"
        private const val OLD_DATA = "browser-extension-data"
        private const val SWITCHES = "profile_ext_"
    }
}

/** Extensions that only the store can deliver. The user gets a list with links. */
internal class StoreExtensions(
    private val session: TransferSession,
    private val twins: ExtensionTwins,
    private val target: BrowserPlace
) {
    fun run(chosen: List<BrowserExtension>, installed: List<BrowserExtension>) {
        val missing = chosen.count { ExtensionPlan.find(it, installed, twins) == null }
        session.diary.add(DiaryCode.MERGE, "category" to EXTENSIONS, "chosen" to chosen.size, "installed" to installed.size, "from_store" to missing)
        if (missing == 0) return session.ledger.moved(EXTENSIONS, 0, there = chosen.size.toLong())
        session.ledger.skipped(EXTENSIONS, FROM_STORE)
        session.note(CoreMessageId.EXT_FROM_STORE, missing, target.label)
    }

    companion object {
        /** Note in the ledger: the work is done, and now it is the user's turn. */
        const val FROM_STORE = "STORE"
    }
}
