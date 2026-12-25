package com.omersusin.geckorium.core.engine

import android.content.Context
import com.omersusin.geckorium.core.BrowserPaths
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.CookieMover
import com.omersusin.geckorium.core.portable.CookieOutcome
import com.omersusin.geckorium.core.portable.LoginWriteResult
import com.omersusin.geckorium.core.portable.PasswordMover
import com.omersusin.geckorium.core.portable.PasswordOutcome
import com.omersusin.geckorium.core.portable.PlacesMover
import com.omersusin.geckorium.core.portable.PrefsXml
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.portable.SavedPlaces
import com.omersusin.geckorium.core.portable.TabMover
import com.omersusin.geckorium.core.portable.TabOutcome
import com.omersusin.geckorium.core.portable.sameEngine
import java.io.File

/**
 * The steps for data that every browser has: history, bookmarks, cookies,
 * passwords and open tabs.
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
        if (history && pages == null) fail(TransferCategory.HISTORY, CoreMessageId.HISTORY_UNREADABLE, from)
        if (bookmarks && tree == null) fail(TransferCategory.BOOKMARKS, CoreMessageId.BOOKMARKS_UNREADABLE, from)
        if (pages?.isEmpty() == true) nothing(TransferCategory.HISTORY, CoreMessageId.HISTORY_NONE)
        if (tree?.isEmpty == true) nothing(TransferCategory.BOOKMARKS, CoreMessageId.BOOKMARKS_NONE)
        session.checkCancelled()

        val job = SavedPlaces(pages?.takeIf { it.isNotEmpty() }, tree?.takeIf { !it.isEmpty })
        if (job.pages == null && job.bookmarks == null) return
        val outcome = PlacesMover(files).write(target, job, same, now)
        outcome.history?.let {
            session.show("History: ${it.pages} pages, ${it.visits} visits added")
            ledger.moved(TransferCategory.HISTORY, it.pages.toLong())
        }
        outcome.bookmarks?.let {
            session.show("Bookmarks: ${it.added} added, ${it.alreadyThere} were there")
            ledger.moved(TransferCategory.BOOKMARKS, it.added.toLong())
            if (it.alreadyThere > 0) session.note(CoreMessageId.BOOKMARKS_KNOWN, it.alreadyThere, to)
        }
        if (outcome.historyFailed) fail(TransferCategory.HISTORY, CoreMessageId.HISTORY_NOT_WRITTEN, to)
        if (outcome.bookmarksFailed) fail(TransferCategory.BOOKMARKS, CoreMessageId.BOOKMARKS_NOT_WRITTEN, to)
    }

    // ---- Cookies --------------------------------------------------------------

    suspend fun cookies() {
        val read = source.cookies()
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
                session.show(
                    "Cookies: ${done.added} added, ${done.updated} updated, ${done.keptNewer} newer in the target, " +
                        "${done.expired} expired, ${done.invalid} invalid, ${done.partitioned} partitioned, " +
                        "${outcome.unreadable} locked"
                )
                ledger.moved(TransferCategory.COOKIES, (done.added + done.updated).toLong(), outcome.unreadable.toLong())
                if (outcome.unreadable > 0) session.note(CoreMessageId.COOKIES_LOCKED, outcome.unreadable, from)
                if (done.invalid + done.partitioned + done.keptNewer > 0) {
                    session.note(
                        CoreMessageId.COOKIES_LEFT_OUT, done.expired, done.invalid, done.partitioned, done.keptNewer
                    )
                }
                if (outcome.googleSignIn > 0) session.note(CoreMessageId.COOKIES_GOOGLE, outcome.googleSignIn)
            }
        }
    }

    // ---- Passwords --------------------------------------------------------------

    suspend fun passwords() {
        val place = source.place ?: return
        val mover = PasswordMover(files, ::unseal)
        when (val outcome = mover.move(place, target, now)) {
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
                session.show("Passwords: ${outcome.logins.size} wait for a file")
                ledger.partial(TransferCategory.PASSWORDS, "FILE")
                session.note(CoreMessageId.PASSWORDS_IN_FILE, to, outcome.logins.size)
                lockedPasswords(outcome.unreadable)
            }
            is PasswordOutcome.Moved -> report(outcome.write, outcome.unreadable)
        }
    }

    private suspend fun report(done: LoginWriteResult, unreadable: Int) {
        session.show("Passwords: ${done.added} added, ${done.changed} changed, ${done.same} the same, ${done.keptNewer} kept")
        ledger.moved(TransferCategory.PASSWORDS, (done.added + done.changed).toLong(), unreadable.toLong())
        if (done.keptNewer > 0) session.note(CoreMessageId.PASSWORDS_KEPT, done.keptNewer, to)
        lockedPasswords(unreadable)
    }

    private fun lockedPasswords(count: Int) {
        if (count > 0) session.note(CoreMessageId.PASSWORDS_SOME_LOCKED, count, from)
    }

    /** Firefox Nightly seals its password key with Android Keystore. */
    private suspend fun unseal(packageName: String, sealedFile: String, name: String): String? {
        val sealed = PrefsXml.get(files.pullText(sealedFile), name) ?: return null
        val uid = BrowserPaths.uid(packageName) ?: return null
        val local = files.local("sealed")
        return try {
            local.writeText(sealed)
            session.script.unseal(File(local.absolutePath), uid, packageName, files, context.applicationInfo.sourceDir)
        } finally {
            local.delete()
        }
    }

    // ---- Open tabs --------------------------------------------------------------

    /** Comes last, because a browser whose tab storage is closed has to be opened for it. */
    suspend fun tabs() {
        val tabs = source.tabs()
        if (tabs.isEmpty()) return nothing(TransferCategory.OPEN_TABS, CoreMessageId.TABS_NONE)
        session.checkCancelled()
        when (val outcome = TabMover(files).write(target, tabs, now)) {
            is TabOutcome.Placed -> tabsPlaced(outcome.added, outcome.alreadyOpen)
            TabOutcome.WriteFailed -> fail(TransferCategory.OPEN_TABS, CoreMessageId.TABS_NOT_WRITTEN, to)
            TabOutcome.NeedsOpening -> {
                val opened = TabOpener(context, session, files).open(target, tabs)
                session.show("Open tabs: ${opened.opened} of ${opened.asked} opened one by one")
                val missing = opened.asked - opened.opened
                ledger.moved(TransferCategory.OPEN_TABS, opened.opened.toLong(), missing.toLong())
                if (missing > 0) session.note(CoreMessageId.TABS_NOT_OPENED, missing, to)
                if (opened.newDates) session.note(CoreMessageId.TABS_NEW_DATES, to)
            }
        }
    }

    private suspend fun tabsPlaced(added: Int, alreadyOpen: Int) {
        session.show("Open tabs: $added added, $alreadyOpen were open")
        ledger.moved(TransferCategory.OPEN_TABS, added.toLong())
        if (alreadyOpen > 0) session.note(CoreMessageId.TABS_ALREADY_OPEN, alreadyOpen, to)
    }

    // ---- Endings ------------------------------------------------------------------

    private suspend fun fail(category: TransferCategory, id: CoreMessageId, label: String) {
        session.show("[ERR] ${category.name}: ${id.name}")
        ledger.failed(category, id.name)
        session.note(id, label)
    }

    /** The source simply has none of it. That is a complete answer, not an error. */
    private suspend fun nothing(category: TransferCategory, id: CoreMessageId) {
        session.show("${category.name}: nothing to move")
        ledger.moved(category, 0)
        session.note(id, from)
    }
}
