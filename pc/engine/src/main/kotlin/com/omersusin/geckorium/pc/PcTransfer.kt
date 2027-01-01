package com.omersusin.geckorium.pc

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile
import com.omersusin.geckorium.core.StepState
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.Diary
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.extensions.ExtensionTwins
import com.omersusin.geckorium.core.parcel.Parcel
import com.omersusin.geckorium.core.parcel.ParcelSource
import com.omersusin.geckorium.core.portable.BookmarkTree
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumAddressStore
import com.omersusin.geckorium.core.portable.ChromiumExtensions
import com.omersusin.geckorium.core.portable.ChromiumSession
import com.omersusin.geckorium.core.portable.CookieMover
import com.omersusin.geckorium.core.portable.CookieOutcome
import com.omersusin.geckorium.core.portable.CookieReadResult
import com.omersusin.geckorium.core.portable.FenixLoginStore
import com.omersusin.geckorium.core.portable.FirefoxAddressStore
import com.omersusin.geckorium.core.portable.FirefoxKeys
import com.omersusin.geckorium.core.portable.FirefoxLoginStore
import com.omersusin.geckorium.core.portable.FirefoxSession
import com.omersusin.geckorium.core.portable.GeckoAddons
import com.omersusin.geckorium.core.portable.LoginReadResult
import com.omersusin.geckorium.core.portable.LoginWriteResult
import com.omersusin.geckorium.core.portable.PasswordMover
import com.omersusin.geckorium.core.portable.PasswordOutcome
import com.omersusin.geckorium.core.portable.PlacesMover
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.PrefsJs
import com.omersusin.geckorium.core.portable.SavedAddress
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.portable.SavedPlaces
import com.omersusin.geckorium.core.portable.isMovableUrl
import java.io.File

/** A sentence for the user. The texts are in resources/geckorium/pc_*.properties under the same name. */
enum class NoticeId {
    /** Count, browser. The values are bound to the browser itself (Chrome's "app-bound" encryption). */
    PASSWORDS_APP_BOUND,
    COOKIES_APP_BOUND,
    /** Count, browser. */
    PASSWORDS_LOCKED,
    COOKIES_LOCKED,
    /** Browser. Firefox has a primary password and it was not given or is wrong. */
    PRIMARY_PASSWORD,
    /** Browser. It never saved a password, so it has no key yet. */
    TARGET_HAS_NO_KEY,
    /** Count, browser */
    PASSWORDS_KEPT,
    /** Count */
    COOKIES_EXPIRED,
    /** Count, browser */
    COOKIES_REFUSED,
    COOKIES_GOOGLE,
    /** Browser. It was never used. */
    TARGET_NOT_USED_YET,
    /** Count, browser */
    TABS_TO_OPEN,
    /** Browser */
    TABS_AT_NEXT_START,
    /** Count, browser */
    EXTENSIONS_FROM_STORE,
    /** Count, browser */
    EXTENSIONS_THERE,
    /** Browser. The files are damaged or have a new format. */
    UNREADABLE,
    NOT_WRITTEN,
    /** Browser. It has none of it. */
    NOTHING_THERE
}

class Notice(val id: NoticeId, val category: TransferCategory, vararg val args: Any)

class StoreLink(val name: String, val url: String)

class CategoryResult(
    val category: TransferCategory, val state: StepState, val moved: Int, val notices: List<Notice>,
    /** The target had the same item, or a newer one, before. Together with [moved] this is what the user finds there. */
    val there: Int = 0
)

class PcResult(
    val categories: List<CategoryResult>,
    /** Null when nothing was changed. */
    val backup: PcBackup?,
    /** Pages that the target has to open itself, see [Launcher]. */
    val tabsToOpen: List<String>,
    val storeLinks: List<StoreLink>
) {
    val complete: Boolean get() = categories.none { it.state == StepState.FAILED || it.state == StepState.PARTIAL }
}

class PcRead(val parcel: Parcel, val notices: List<Notice>)

/** The transfer cannot start or was undone. The target is as it was before. */
class PcStopped(val reason: Reason, val browser: String) : Exception(reason.name) {
    enum class Reason { SOURCE_RUNNING, TARGET_RUNNING, SAME_PROFILE, NO_SPACE, CANCELLED, FAILED, RESTORE_INCOMPLETE, BACKUP_BROWSER_GONE }
}

/** Categories that exist on a PC. Settings and accounts stay with the phone version for now. */
val PC_CATEGORIES = listOf(
    TransferCategory.HISTORY, TransferCategory.BOOKMARKS, TransferCategory.OPEN_TABS, TransferCategory.COOKIES,
    TransferCategory.PASSWORDS, TransferCategory.ADDRESSES, TransferCategory.EXTENSIONS
)

/**
 * Moves data on a PC, always in two halves: [read] makes a [Parcel] from a
 * browser, [write] merges a parcel into a browser. The parcel can also come from
 * a file or from a phone, and [write] does not notice the difference.
 */
class PcTransfer(
    private val machine: Machine,
    val diary: Diary,
    private val cancelled: () -> Boolean = { false },
    private val onStep: (TransferCategory, Boolean) -> Unit = { _, _ -> }
) {
    private fun check() {
        if (cancelled()) throw PcStopped(PcStopped.Reason.CANCELLED, "")
    }

    // ---- Reading ------------------------------------------------------------

    suspend fun read(profile: PcProfile, categories: Set<TransferCategory>, primaryPassword: String = ""): PcRead {
        if (RunningCheck.isRunning(profile, machine.os)) throw PcStopped(PcStopped.Reason.SOURCE_RUNNING, profile.browser.label)
        diary.browser("SOURCE", profile)
        val notices = ArrayList<Notice>()
        return PcFiles(machine, diary).use { files ->
            val place = place(profile, files)
            var places = SavedPlaces(null, null)
            val wantHistory = TransferCategory.HISTORY in categories
            val wantBookmarks = TransferCategory.BOOKMARKS in categories
            if (wantHistory || wantBookmarks) {
                step(TransferCategory.HISTORY)
                attempt("read places") { places = PlacesMover(files).read(place, wantHistory, wantBookmarks) }
                if (wantHistory) said(TransferCategory.HISTORY, places.pages?.size, 0, profile, notices)
                if (wantBookmarks) said(TransferCategory.BOOKMARKS, places.bookmarks?.bookmarkCount, 0, profile, notices)
            }
            val tabs = reading(TransferCategory.OPEN_TABS, categories, profile, notices) { tabs(profile, files) }
            val cookies = reading(TransferCategory.COOKIES, categories, profile, notices) {
                val before = (place as? BrowserPlace.Chromium)?.cipher.appBound()
                val result = CookieMover(files).read(place) ?: CookieReadResult(emptyList())
                locked(TransferCategory.COOKIES, result.unreadable, (place as? BrowserPlace.Chromium)?.cipher.appBound() - before, profile, notices)
                result.cookies
            }
            val logins = reading(TransferCategory.PASSWORDS, categories, profile, notices) {
                logins(profile, place, files, primaryPassword, notices)?.logins
            }
            val addresses = reading(TransferCategory.ADDRESSES, categories, profile, notices) { addresses(profile, files) }
            val extensions = reading(TransferCategory.EXTENSIONS, categories, profile, notices) { extensions(profile, files) }
            PcRead(
                Parcel(
                    ParcelSource(profile.browser.label, profile.browser.engine, machine.os.label, System.currentTimeMillis()),
                    places.pages, places.bookmarks, cookies, logins, addresses, tabs, extensions
                ), notices
            )
        }
    }

    private inline fun <T : Any> reading(
        category: TransferCategory, wanted: Set<TransferCategory>, profile: PcProfile, notices: MutableList<Notice>, work: () -> List<T>?
    ): List<T>? {
        if (category !in wanted) return null
        step(category)
        var list: List<T>? = null
        val known = notices.size
        attempt("read ${category.name}") { list = work() }
        if (notices.size == known) said(category, list?.size, 0, profile, notices)
        else diary.add(DiaryCode.READ, "category" to category, "items" to list?.size)
        return list
    }

    private fun said(category: TransferCategory, items: Int?, unreadable: Int, profile: PcProfile, notices: MutableList<Notice>) {
        diary.add(DiaryCode.READ, "category" to category, "items" to items, "unreadable" to unreadable)
        if (items == null) notices.add(Notice(NoticeId.UNREADABLE, category, profile.browser.label))
        else if (items == 0) notices.add(Notice(NoticeId.NOTHING_THERE, category, profile.browser.label))
    }

    private fun locked(category: TransferCategory, all: Int, appBound: Int, profile: PcProfile, notices: MutableList<Notice>) {
        if (all == 0) return
        diary.add(DiaryCode.READ, "category" to category, "unreadable" to all, "app_bound" to appBound)
        val passwords = category == TransferCategory.PASSWORDS
        val id = when {
            appBound > 0 -> if (passwords) NoticeId.PASSWORDS_APP_BOUND else NoticeId.COOKIES_APP_BOUND
            else -> if (passwords) NoticeId.PASSWORDS_LOCKED else NoticeId.COOKIES_LOCKED
        }
        notices.add(Notice(id, category, all, profile.browser.label))
    }

    private suspend fun tabs(profile: PcProfile, files: PcFiles): List<PortableTab>? {
        val folder = profile.folder.path
        if (profile.browser.engine == EngineKind.GECKO) {
            var found = false
            for (name in FirefoxSession.READ_ORDER) {
                val bytes = files.pullBytes("$folder/$name") ?: continue
                found = true
                FirefoxSession.read(bytes)?.let { return it }
            }
            return if (found) null else emptyList()
        }
        val names = ChromiumSession.newestFirst(files.names("$folder/Sessions"))
        for (name in names) {
            val tabs = files.pullBytes("$folder/Sessions/$name")?.let(ChromiumSession::read) ?: continue
            // A browser that was only opened and closed leaves an empty newest file.
            if (tabs.isNotEmpty()) return tabs
        }
        return emptyList()
    }

    private suspend fun logins(
        profile: PcProfile, place: BrowserPlace, files: PcFiles, primaryPassword: String, notices: MutableList<Notice>
    ): LoginReadResult? {
        if (place is BrowserPlace.Chromium) {
            val before = place.cipher.appBound()
            val result = PasswordMover(files).read(place) ?: LoginReadResult(emptyList())
            locked(TransferCategory.PASSWORDS, result.unreadable, place.cipher.appBound() - before, profile, notices)
            return result
        }
        val store = firefoxLogins(profile, files, primaryPassword) { notices.add(Notice(NoticeId.PRIMARY_PASSWORD, TransferCategory.PASSWORDS, profile.browser.label)) }
            ?: return LoginReadResult(emptyList())
        val result = store.read()
        locked(TransferCategory.PASSWORDS, result.unreadable, 0, profile, notices)
        return result
    }

    private suspend fun addresses(profile: PcProfile, files: PcFiles): List<SavedAddress>? =
        if (profile.browser.engine == EngineKind.GECKO) FirefoxAddressStore.read(files.pullText("${profile.folder.path}/${FirefoxAddressStore.FILE}"))
        else files.pull("${profile.folder.path}/${ChromiumAddressStore.FILE}", "addresses.db")?.let(ChromiumAddressStore::read).orEmpty().filter { !it.isEmpty }

    private suspend fun extensions(profile: PcProfile, files: PcFiles): List<BrowserExtension> {
        val folder = profile.folder.path
        if (profile.browser.engine == EngineKind.GECKO) return GeckoAddons.list(files.pullText("$folder/${GeckoAddons.FILE}"))
            .map { BrowserExtension(it.id, BrowserExtension.cleanName(it.name, it.id), it.version, it.active) }
        // Windows and macOS keep the list in the protected file, Linux in the other one.
        return listOf("Secure Preferences", "Preferences").flatMap { ChromiumExtensions.list(files.pullText("$folder/$it")) }
            .distinctBy { it.id }.map { BrowserExtension(it.id, BrowserExtension.cleanName(it.name, it.id), it.version, it.enabled) }
    }

    // ---- Writing --------------------------------------------------------------

    /**
     * Merges [parcel] into [profile]. Nothing in the target is lost: what is newer
     * there stays. When something unexpected happens or the user stops, the old
     * files are put back.
     */
    suspend fun write(parcel: Parcel, profile: PcProfile, primaryPassword: String = ""): PcResult {
        if (RunningCheck.isRunning(profile, machine.os)) throw PcStopped(PcStopped.Reason.TARGET_RUNNING, profile.browser.label)
        diary.browser("TARGET", profile)
        // A changed copy exists beside the old file for a moment, and the backup holds the old one.
        val changing = listOf("places.sqlite", "cookies.sqlite", "logins.db", "History", "Network/Cookies", "Cookies", "Login Data", "Web Data", "Bookmarks")
            .sumOf { File(profile.folder, it).length() }
        val free = profile.folder.usableSpace
        if (free < changing * 4 + 50_000_000) throw PcStopped(PcStopped.Reason.NO_SPACE, profile.browser.label)

        val now = System.currentTimeMillis()
        val backup = PcBackup.begin(machine, profile, now)
        diary.add(DiaryCode.BACKUP, "ready" to true, "free_mb" to free / 1_000_000)
        try {
            val result = PcFiles(machine, diary, backup).use { files -> Writer(parcel, profile, files, backup, now, primaryPassword).run() }
            if (backup.fileCount == 0) backup.delete()
            diary.add(DiaryCode.END, "status" to if (result.complete) "COMPLETE" else "PARTIAL", "changed_files" to backup.fileCount)
            return result
        } catch (e: Throwable) {
            val stopped = e as? PcStopped
            if (stopped == null) diary.error("write", e)
            val clean = backup.restore()
            diary.add(DiaryCode.RESTORE, "ok" to clean, "files" to backup.fileCount)
            diary.add(DiaryCode.END, "status" to if (stopped != null) "CANCELLED" else "FAILED")
            if (!clean) throw PcStopped(PcStopped.Reason.RESTORE_INCOMPLETE, profile.browser.label)
            backup.delete()
            throw stopped ?: PcStopped(PcStopped.Reason.FAILED, profile.browser.label)
        }
    }

    private inner class Writer(
        private val parcel: Parcel,
        private val profile: PcProfile,
        private val files: PcFiles,
        private val backup: PcBackup,
        private val now: Long,
        private val primaryPassword: String
    ) {
        private val label = profile.browser.label
        private val gecko = profile.browser.engine == EngineKind.GECKO
        private val same = parcel.source.engine == profile.browser.engine
        private val place = place(profile, files)
        private val results = ArrayList<CategoryResult>()
        private var tabsToOpen: List<String> = emptyList()
        private var links: List<StoreLink> = emptyList()

        suspend fun run(): PcResult {
            places()
            parcel.cookies?.let { category(TransferCategory.COOKIES, it.isEmpty()) { cookies() } }
            parcel.logins?.let { category(TransferCategory.PASSWORDS, it.isEmpty()) { passwords(it) } }
            parcel.addresses?.let { category(TransferCategory.ADDRESSES, it.isEmpty()) { addresses(it) } }
            parcel.tabs?.let { category(TransferCategory.OPEN_TABS, it.isEmpty()) { tabs(it) } }
            parcel.extensions?.let { category(TransferCategory.EXTENSIONS, it.isEmpty()) { extensions(it) } }
            check()
            return PcResult(results, backup.takeIf { it.fileCount > 0 }, tabsToOpen, links)
        }

        private fun done(category: TransferCategory, moved: Int, vararg notices: Notice?, there: Int = 0) =
            CategoryResult(category, StepState.DONE, moved, notices.filterNotNull(), there)

        private fun partly(category: TransferCategory, moved: Int, vararg notices: Notice?) =
            CategoryResult(category, StepState.PARTIAL, moved, notices.filterNotNull())

        private fun failed(category: TransferCategory, id: NoticeId = NoticeId.NOT_WRITTEN) =
            CategoryResult(category, StepState.FAILED, 0, listOf(Notice(id, category, label)))

        /** An error costs one category. Its old file is still in place. */
        private suspend fun category(category: TransferCategory, empty: Boolean, work: suspend () -> CategoryResult) {
            check()
            step(category)
            results.add(
                if (empty) done(category, 0) else try {
                    work()
                } catch (e: Exception) {
                    if (e is PcStopped || e is kotlinx.coroutines.CancellationException) throw e
                    diary.error(category.name, e)
                    failed(category)
                }
            )
            onStep(category, true)
        }

        private suspend fun places() {
            val pages = parcel.pages
            val tree = parcel.bookmarks
            if (pages == null && tree == null) return
            check()
            step(TransferCategory.HISTORY)
            val outcome = try {
                PlacesMover(files).write(place, SavedPlaces(pages?.takeIf { it.isNotEmpty() }, tree?.takeIf { !it.isEmpty }), same, now)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                diary.error("places", e)
                null
            }
            if (pages != null) results.add(
                if (outcome == null || outcome.historyFailed) failed(TransferCategory.HISTORY)
                else done(TransferCategory.HISTORY, outcome.history?.pages ?: 0, there = (pages.size - (outcome.history?.pages ?: 0)).coerceAtLeast(0)).also {
                    diary.add(DiaryCode.MERGE, "category" to TransferCategory.HISTORY, "pages" to outcome.history?.pages, "visits" to outcome.history?.visits, "same_engine" to same)
                }
            )
            if (tree != null) results.add(
                if (outcome == null || outcome.bookmarksFailed) failed(TransferCategory.BOOKMARKS)
                else done(TransferCategory.BOOKMARKS, outcome.bookmarks?.added ?: 0, there = outcome.bookmarks?.alreadyThere ?: 0).also {
                    diary.add(DiaryCode.MERGE, "category" to TransferCategory.BOOKMARKS, "added" to outcome.bookmarks?.added, "same" to outcome.bookmarks?.alreadyThere)
                }
            )
            onStep(TransferCategory.HISTORY, true)
        }

        private suspend fun cookies(): CategoryResult {
            val category = TransferCategory.COOKIES
            if ((place as? BrowserPlace.Chromium)?.cipher?.let { it is PcCipher && !it.canWrite } == true) return failed(category)
            return when (val outcome = CookieMover(files).write(place, CookieReadResult(parcel.cookies.orEmpty()), same, now)) {
                CookieOutcome.TargetHasNoStore -> failed(category, NoticeId.TARGET_NOT_USED_YET)
                CookieOutcome.WriteFailed -> failed(category)
                is CookieOutcome.Moved -> {
                    val it = outcome.write
                    diary.add(
                        DiaryCode.MERGE, "category" to category, "added" to it.added, "updated" to it.updated, "newer" to it.keptNewer,
                        "expired" to it.expired, "invalid" to it.invalid, "partitioned" to it.partitioned, "same_engine" to same
                    )
                    done(
                        category, it.added + it.updated,
                        if (it.expired == 0) null else Notice(NoticeId.COOKIES_EXPIRED, category, it.expired),
                        if (it.invalid + it.partitioned == 0) null else Notice(NoticeId.COOKIES_REFUSED, category, it.invalid + it.partitioned, label),
                        if (outcome.googleSignIn == 0) null else Notice(NoticeId.COOKIES_GOOGLE, category),
                        there = it.keptNewer
                    )
                }
            }
        }

        private suspend fun passwords(logins: List<SavedLogin>): CategoryResult {
            val category = TransferCategory.PASSWORDS
            if (!gecko) return when (val outcome = PasswordMover(files).write(place, logins, 0, now)) {
                is PasswordOutcome.Moved -> passwordsMoved(outcome.write)
                is PasswordOutcome.NeedsFile -> failed(category, NoticeId.TARGET_NOT_USED_YET)
                else -> failed(category)
            }
            var wrong = false
            val store = firefoxLogins(profile, files, primaryPassword) { wrong = true }
                ?: return failed(category, if (wrong) NoticeId.PRIMARY_PASSWORD else NoticeId.TARGET_HAS_NO_KEY)
            return store.merge(logins, now)?.let(::passwordsMoved) ?: failed(category)
        }

        private fun passwordsMoved(it: LoginWriteResult): CategoryResult {
            diary.add(
                DiaryCode.MERGE, "category" to TransferCategory.PASSWORDS, "added" to it.added, "updated" to it.changed,
                "same" to it.same, "newer" to it.keptNewer, "invalid" to it.unsupported
            )
            return done(
                TransferCategory.PASSWORDS, it.added + it.changed,
                if (it.keptNewer == 0) null else Notice(NoticeId.PASSWORDS_KEPT, TransferCategory.PASSWORDS, it.keptNewer, label),
                there = it.same + it.keptNewer
            )
        }

        private suspend fun addresses(list: List<SavedAddress>): CategoryResult {
            val category = TransferCategory.ADDRESSES
            val added = if (gecko) {
                val path = "${profile.folder.path}/${FirefoxAddressStore.FILE}"
                val merged = FirefoxAddressStore.merge(files.pullText(path), list, now) ?: return failed(category)
                if (merged.added > 0 && !files.pushText(merged.json, path, "")) return failed(category)
                merged.added
            } else {
                val path = "${profile.folder.path}/${ChromiumAddressStore.FILE}"
                val file = files.pull(path, "addresses-target.db") ?: return failed(category, NoticeId.TARGET_NOT_USED_YET)
                val count = ChromiumAddressStore.merge(file, list, now) ?: return failed(category)
                if (count > 0 && !files.push(file, path, "")) return failed(category)
                count
            }
            diary.add(DiaryCode.MERGE, "category" to category, "added" to added, "same" to list.size - added)
            return done(category, added, there = list.size - added)
        }

        private suspend fun tabs(tabs: List<PortableTab>): CategoryResult {
            val category = TransferCategory.OPEN_TABS
            val usable = tabs.filter { isMovableUrl(it.url) }
            if (!gecko) {
                // The session file of Chromium is private and signed in new versions. Its own command line is not.
                tabsToOpen = usable.map { it.url }.distinct()
                diary.add(DiaryCode.MERGE, "category" to category, "to_open" to tabsToOpen.size)
                return partly(category, 0, Notice(NoticeId.TABS_TO_OPEN, category, tabsToOpen.size, label))
            }
            val folder = profile.folder.path
            val path = "$folder/${FirefoxSession.FILE}"
            // After a crash the only list is in the folder with the older ones.
            val old = files.pullBytes(path) ?: FirefoxSession.READ_ORDER.drop(1).firstNotNullOfOrNull { files.pullBytes("$folder/$it") }
            val next = FirefoxSession.append(old, usable, now) ?: return failed(category)
            if (next.added > 0) {
                val prefs = "$folder/prefs.js"
                // Firefox opens this session at the next start, also when the user has chosen a start page.
                val changed = PrefsJs.merge(files.pullText(prefs), mapOf("browser.sessionstore.resume_session_once" to "true"))
                if (!files.pushBytes(next.bytes, path) || !files.pushText(changed, prefs, "")) return failed(category)
            }
            diary.add(DiaryCode.MERGE, "category" to category, "added" to next.added, "same" to next.alreadyOpen)
            return done(category, next.added, if (next.added == 0) null else Notice(NoticeId.TABS_AT_NEXT_START, category, label), there = next.alreadyOpen)
        }

        /** Browsers accept extensions only from their store. So the user gets the right pages. */
        private suspend fun extensions(list: List<BrowserExtension>): CategoryResult {
            val category = TransferCategory.EXTENSIONS
            val twins = ExtensionTwins.load()
            val there = extensions(profile, files).mapTo(HashSet()) { it.id }
            val missing = list.filter { it.id !in there && twins.twin(it.id) !in there }
            links = missing.map { StoreLink(it.name, twins.storeUrl(it.id, it.name, profile.browser.engine, phone = false)) }
            diary.add(DiaryCode.MERGE, "category" to category, "links" to links.size, "same" to list.size - missing.size)
            if (missing.isEmpty()) return done(category, 0, Notice(NoticeId.EXTENSIONS_THERE, category, list.size, label), there = list.size)
            return partly(category, 0, Notice(NoticeId.EXTENSIONS_FROM_STORE, category, missing.size, label))
        }
    }

    // ---- Shared ------------------------------------------------------------------

    private fun step(category: TransferCategory) {
        diary.add(DiaryCode.STEP, "category" to category)
        onStep(category, false)
        check()
    }

    private inline fun attempt(where: String, work: () -> Unit) = try {
        work()
    } catch (e: Exception) {
        if (e is kotlinx.coroutines.CancellationException || e is PcStopped) throw e
        diary.error(where, e)
    }

    private fun place(profile: PcProfile, files: PcFiles): BrowserPlace {
        val folder = profile.folder.path
        val label = profile.browser.label
        return if (profile.browser.engine == EngineKind.GECKO) {
            BrowserPlace.Gecko(profile.browser.id, label, GeckoProfile(folder, folder, folder, "$folder/places.sqlite"))
        } else {
            val root = profile.browser.root.path
            BrowserPlace.Chromium(profile.browser.id, label, ChromiumProfile(root, root, folder), PcCipher.open(profile.browser, machine.os, diary))
        }
    }

    private fun com.omersusin.geckorium.core.portable.ChromiumCipher?.appBound(): Int = (this as? PcCipher)?.appBound ?: 0

    /** Firefox has two password stores, an old and a new one. Both look the same from here. */
    private class FirefoxLogins(val read: suspend () -> LoginReadResult, val merge: suspend (List<SavedLogin>, Long) -> LoginWriteResult?)

    private suspend fun firefoxLogins(profile: PcProfile, files: PcFiles, primaryPassword: String, onWrongPassword: () -> Unit): FirefoxLogins? {
        val folder = profile.folder.path
        val file = files.pull("$folder/${FirefoxKeys.FILE}", "key4.db") ?: return null
        val opened = FirefoxKeys.open(file, primaryPassword)
        val moved = PrefsJs.read(files.pullText("$folder/prefs.js"))[FirefoxLoginStore.MOVED] == "true"
        diary.add(DiaryCode.READ, "category" to "KEY", "result" to opened.javaClass.simpleName, "moved" to moved)
        val keys = when (opened) {
            is FirefoxKeys.Opened.Ready -> opened.keys
            FirefoxKeys.Opened.WrongPassword -> {
                onWrongPassword()
                return null
            }
            else -> return null
        }
        val key = keys.loginsDbKey
        if (moved && key != null) {
            val path = "$folder/${FirefoxLoginStore.DB_FILE}"
            val db = files.pull(path, "logins.db") ?: return null
            return FirefoxLogins({ FenixLoginStore.read(db, key) }) { logins, now ->
                val (rows, readable) = FenixLoginStore.countReadable(db, key)
                if (rows > 0 && readable == 0) null
                else FenixLoginStore.merge(db, key, logins, now).takeIf { it.added + it.changed == 0 || files.push(db, path, "") }
            }
        }
        if (moved || !keys.canUseJson) return null
        val path = "$folder/${FirefoxLoginStore.FILE}"
        val json = files.pullText(path)
        return FirefoxLogins({ FirefoxLoginStore.read(json, keys) }) { logins, now ->
            FirefoxLoginStore.merge(json, keys, logins, now)
                ?.takeIf { it.result.added + it.result.changed == 0 || files.pushText(it.json, path, "") }?.result
        }
    }
}
