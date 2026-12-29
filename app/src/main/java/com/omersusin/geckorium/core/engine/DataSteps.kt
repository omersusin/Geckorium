package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.diary.DiaryCode
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.ChromiumAddressStore
import com.omersusin.geckorium.core.portable.CookieMover
import com.omersusin.geckorium.core.portable.CookieOutcome
import com.omersusin.geckorium.core.portable.FormEntries
import com.omersusin.geckorium.core.portable.GeckoAddressStore
import com.omersusin.geckorium.core.portable.LoginWriteResult
import com.omersusin.geckorium.core.portable.PasswordMover
import com.omersusin.geckorium.core.portable.PasswordOutcome
import com.omersusin.geckorium.core.portable.PlacesMover
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.portable.SavedPlaces
import com.omersusin.geckorium.core.portable.TabMover
import com.omersusin.geckorium.core.portable.TabOutcome
import com.omersusin.geckorium.core.portable.sameEngine

/**
 * The steps for data that every browser has: history, bookmarks, cookies,
 * passwords, addresses and open tabs.
 *
 * Each step does the same three things: read, write, and say in numbers and
 * notes what happened. The numbers go to the ledger. A note is only written
 * when the user should know or do something.
 */
internal class DataSteps(
    private val context: Context,
    private val session: TransferSession,
    private val files: RootFiles,
    private val source: SourceReader,
    private val target: BrowserPlace,
    private val sealed: SealedValue,
    private val passwordsForFile: (List<SavedLogin>) -> Unit
) {
    private val ledger get() = session.ledger
    private val from get() = source.label
    private val to get() = target.label
    private val now = System.currentTimeMillis()

    /** Details that only one browser family understands survive a transfer inside this family. */
    private val same = source.place?.let { sameEngine(it, target) } ?: false

    // ---- History and bookmarks ----------------------------------------------

    suspend fun places(history: Boolean, bookmarks: Boolean) {
        val read = source.places(history, bookmarks)
        val pages = read.pages
        val tree = read.bookmarks
        if (history) noteRead(TransferCategory.HISTORY, pages?.size)
        if (bookmarks) noteRead(TransferCategory.BOOKMARKS, tree?.bookmarkCount)
        if (history && pages == null) fail(TransferCategory.HISTORY, CoreMessageId.HISTORY_UNREADABLE, from)
        if (bookmarks && tree == null) fail(TransferCategory.BOOKMARKS, CoreMessageId.BOOKMARKS_UNREADABLE, from)
        if (pages?.isEmpty() == true) nothing(TransferCategory.HISTORY, CoreMessageId.HISTORY_NONE)
        if (tree?.isEmpty == true) nothing(TransferCategory.BOOKMARKS, CoreMessageId.BOOKMARKS_NONE)
        session.checkCancelled()

        val job = SavedPlaces(pages?.takeIf { it.isNotEmpty() }, tree?.takeIf { !it.isEmpty })
        if (job.pages == null && job.bookmarks == null) return
        val outcome = PlacesMover(files).write(target, job, same, now)
        outcome.history?.let {
            noteWrite(TransferCategory.HISTORY, "pages" to it.pages, "visits" to it.visits, "same_engine" to same)
            ledger.moved(TransferCategory.HISTORY, it.pages.toLong(), there = pages.orEmpty().size - it.pages.toLong())
        }
        outcome.bookmarks?.let {
            noteWrite(TransferCategory.BOOKMARKS, "added" to it.added, "same" to it.alreadyThere)
            ledger.moved(TransferCategory.BOOKMARKS, it.added.toLong(), there = it.alreadyThere.toLong())
            if (it.alreadyThere > 0) session.note(CoreMessageId.BOOKMARKS_KNOWN, it.alreadyThere, to)
        }
        if (outcome.historyFailed) fail(TransferCategory.HISTORY, CoreMessageId.HISTORY_NOT_WRITTEN, to)
        if (outcome.bookmarksFailed) fail(TransferCategory.BOOKMARKS, CoreMessageId.BOOKMARKS_NOT_WRITTEN, to)
        if (history) formEntries()
    }

    /** Text that was typed into forms is a part of the history. */
    private suspend fun formEntries() {
        val from = source.place?.let(::formFile) ?: return
        val to = formFile(target) ?: return
        val old = files.pull(from, "forms_source.db") ?: return
        val new = files.pull(to, "forms_target.db") ?: return
        val added = FormEntries.merge(new, FormEntries.read(old))
        if (added > 0) check(files.push(new, to, target.packageName)) { "Form entries were not written" }
        noteWrite(TransferCategory.HISTORY, "form_entries" to added)
    }

    private fun formFile(place: BrowserPlace): String? = when (place) {
        is BrowserPlace.Gecko -> place.profile.profileDir?.let { "$it/${FormEntries.GECKO_FILE}" }
        is BrowserPlace.Chromium -> "${place.profile.profileDir}/${ChromiumAddressStore.FILE}"
    }

    // ---- Cookies --------------------------------------------------------------

    suspend fun cookies() {
        val read = source.cookies()
        noteRead(TransferCategory.COOKIES, read?.cookies?.size, read?.unreadable)
        when {
            read == null || (read.cookies.isEmpty() && read.unreadable == 0) ->
                return nothing(TransferCategory.COOKIES, CoreMessageId.COOKIES_NONE)
            read.cookies.isEmpty() -> return fail(TransferCategory.COOKIES, CoreMessageId.COOKIES_UNREADABLE, from)
        }
        session.checkCancelled()
        when (val outcome = CookieMover(files).write(target, read!!, same, now)) {
            CookieOutcome.TargetHasNoStore -> fail(TransferCategory.COOKIES, CoreMessageId.COOKIES_NO_STORE, to)
            CookieOutcome.WriteFailed -> fail(TransferCategory.COOKIES, CoreMessageId.COOKIES_NOT_WRITTEN, to)
            is CookieOutcome.Moved -> {
                val done = outcome.write
                noteWrite(
                    TransferCategory.COOKIES, "added" to done.added, "updated" to done.updated, "newer" to done.keptNewer,
                    "expired" to done.expired, "invalid" to done.invalid, "partitioned" to done.partitioned,
                    "unreadable" to outcome.unreadable, "google" to outcome.googleSignIn
                )
                ledger.moved(TransferCategory.COOKIES, (done.added + done.updated).toLong(), outcome.unreadable.toLong(), done.keptNewer.toLong())
                if (outcome.unreadable > 0) session.note(CoreMessageId.COOKIES_LOCKED, outcome.unreadable, from)
                if (done.invalid + done.partitioned + done.keptNewer > 0) {
                    session.note(
                        CoreMessageId.COOKIES_LEFT_OUT, done.expired, done.invalid, done.partitioned, done.keptNewer
                    )
                }
                if (outcome.googleSignIn > 0) session.note(CoreMessageId.COOKIES_GOOGLE, outcome.googleSignIn)
                siteData()
            }
        }
    }

    private suspend fun siteData() {
        val place = source.place ?: return
        if (SiteDataStep(session, files, place, target).run()) return
        ledger.partial(TransferCategory.COOKIES, CoreMessageId.SITE_DATA_FAILED.name)
        session.note(CoreMessageId.SITE_DATA_FAILED)
    }

    // ---- Passwords --------------------------------------------------------------

    suspend fun passwords() {
        val mover = PasswordMover(files, sealed::open)
        val place = source.place
        val fromFile = source.passwords
        val outcome = when {
            fromFile != null -> mover.write(target, fromFile.logins, fromFile.unreadable, now)
            place != null -> mover.move(place, target, now)
            else -> return
        }
        session.diary.add(DiaryCode.READ, "category" to TransferCategory.PASSWORDS, "result" to outcome.javaClass.simpleName)
        when (outcome) {
            PasswordOutcome.Empty -> nothing(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_NONE)
            PasswordOutcome.SourceHasNoStore ->
                // Chrome moved its passwords into Google's app. Other browsers just have none.
                if (place is BrowserPlace.Chromium) {
                    fail(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_AT_GOOGLE, from)
                } else {
                    nothing(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_NONE)
                }
            PasswordOutcome.SourceLocked ->
                fail(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_SOURCE_LOCKED, from)
            PasswordOutcome.TargetLocked ->
                fail(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_TARGET_LOCKED, to)
            PasswordOutcome.WriteFailed ->
                fail(TransferCategory.PASSWORDS, CoreMessageId.PASSWORDS_NOT_WRITTEN, to)
            is PasswordOutcome.NeedsFile -> {
                passwordsForFile(outcome.logins)
                noteWrite(TransferCategory.PASSWORDS, "for_file" to outcome.logins.size, "unreadable" to outcome.unreadable)
                ledger.partial(TransferCategory.PASSWORDS, "FILE")
                session.note(CoreMessageId.PASSWORDS_IN_FILE, to, outcome.logins.size)
                lockedPasswords(outcome.unreadable)
            }
            is PasswordOutcome.Moved -> report(outcome.write, outcome.unreadable)
        }
    }

    private suspend fun report(done: LoginWriteResult, unreadable: Int) {
        noteWrite(
            TransferCategory.PASSWORDS, "added" to done.added, "updated" to done.changed, "same" to done.same,
            "newer" to done.keptNewer, "unsupported" to done.unsupported, "unreadable" to unreadable
        )
        ledger.moved(TransferCategory.PASSWORDS, (done.added + done.changed).toLong(), unreadable.toLong(), (done.same + done.keptNewer).toLong())
        if (done.keptNewer > 0) session.note(CoreMessageId.PASSWORDS_KEPT, done.keptNewer, to)
        lockedPasswords(unreadable)
    }

    private fun lockedPasswords(count: Int) {
        if (count == 0) return
        if (source.passwords != null) session.note(CoreMessageId.PASSWORDS_FILE_ROWS, count)
        else session.note(CoreMessageId.PASSWORDS_SOME_LOCKED, count, from)
    }

    // ---- Addresses for forms ------------------------------------------------------

    suspend fun addresses() {
        val place = source.place ?: return
        // Neither browser creates the file before the first address or form was saved.
        val found = files.pull(addressFile(place), "addresses_source.db")?.let {
            if (place is BrowserPlace.Gecko) GeckoAddressStore.read(it) else ChromiumAddressStore.read(it)
        }.orEmpty().filter { !it.isEmpty }
        noteRead(TransferCategory.ADDRESSES, found.size)
        if (found.isEmpty()) return nothing(TransferCategory.ADDRESSES, CoreMessageId.ADDRESSES_NONE)
        val path = addressFile(target)
        val file = files.pull(path, "addresses_target.db")
            ?: return fail(TransferCategory.ADDRESSES, CoreMessageId.ADDRESSES_NO_STORE, to)
        val added = if (target is BrowserPlace.Gecko) GeckoAddressStore.merge(file, found, now)
        else ChromiumAddressStore.merge(file, found, now)
        if (added == null || (added > 0 && !files.push(file, path, target.packageName))) {
            return fail(TransferCategory.ADDRESSES, CoreMessageId.ADDRESSES_NOT_WRITTEN, to)
        }
        noteWrite(TransferCategory.ADDRESSES, "added" to added, "same" to found.size - added)
        ledger.moved(TransferCategory.ADDRESSES, added.toLong(), there = (found.size - added).toLong())
        if (found.size > added) session.note(CoreMessageId.ADDRESSES_KNOWN, found.size - added, to)
    }

    private fun addressFile(place: BrowserPlace) = when (place) {
        is BrowserPlace.Gecko -> "${place.profile.dataDir}/databases/${GeckoAddressStore.FILE}"
        is BrowserPlace.Chromium -> "${place.profile.profileDir}/${ChromiumAddressStore.FILE}"
    }

    // ---- Open tabs --------------------------------------------------------------

    /** Comes last, because a browser whose tab storage is closed has to be opened for it. */
    suspend fun tabs() {
        val tabs = source.tabs()
        noteRead(TransferCategory.OPEN_TABS, tabs.size)
        if (tabs.isEmpty()) return nothing(TransferCategory.OPEN_TABS, CoreMessageId.TABS_NONE)
        session.checkCancelled()
        when (val outcome = TabMover(files).write(target, tabs, now)) {
            is TabOutcome.Placed -> tabsPlaced(outcome.added, outcome.alreadyOpen)
            TabOutcome.WriteFailed -> fail(TransferCategory.OPEN_TABS, CoreMessageId.TABS_NOT_WRITTEN, to)
            TabOutcome.NeedsOpening -> {
                val opened = TabOpener(context, session, files).open(target, tabs)
                noteWrite(TransferCategory.OPEN_TABS, "opened" to opened.opened, "asked" to opened.asked, "new_dates" to opened.newDates)
                val missing = opened.asked - opened.opened
                ledger.moved(TransferCategory.OPEN_TABS, opened.opened.toLong(), missing.toLong())
                if (missing > 0) session.note(CoreMessageId.TABS_NOT_OPENED, missing, to)
                if (opened.newDates) session.note(CoreMessageId.TABS_NEW_DATES, to)
            }
        }
    }

    private suspend fun tabsPlaced(added: Int, alreadyOpen: Int) {
        noteWrite(TransferCategory.OPEN_TABS, "added" to added, "same" to alreadyOpen)
        ledger.moved(TransferCategory.OPEN_TABS, added.toLong(), there = alreadyOpen.toLong())
        if (alreadyOpen > 0) session.note(CoreMessageId.TABS_ALREADY_OPEN, alreadyOpen, to)
    }

    // ---- For the log ----------------------------------------------------------------

    private fun noteRead(category: TransferCategory, items: Int?, unreadable: Int? = 0) =
        session.diary.add(DiaryCode.READ, "category" to category, "items" to items, "unreadable" to unreadable)

    private fun noteWrite(category: TransferCategory, vararg facts: Pair<String, Any?>) =
        session.diary.add(DiaryCode.MERGE, "category" to category, *facts)

    // ---- Endings ------------------------------------------------------------------

    private suspend fun fail(category: TransferCategory, id: CoreMessageId, label: String) {
        session.diary.add(DiaryCode.ERROR, "where" to category, "type" to "FAILED", "id" to id)
        ledger.failed(category, id.name)
        session.note(id, label)
    }

    /** The source simply has none of it. That is a complete answer, not an error. */
    private suspend fun nothing(category: TransferCategory, id: CoreMessageId) {
        ledger.moved(category, 0)
        session.note(id, from)
    }
}
