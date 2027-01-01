package com.omersusin.geckorium.core.engine

import com.omersusin.geckorium.core.diary.DiaryCode
import android.content.Context
import com.omersusin.geckorium.core.portable.BrowserPlace
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.RootFiles
import com.omersusin.geckorium.core.portable.TabVisits
import com.omersusin.geckorium.core.portable.isMovableUrl
import kotlinx.coroutines.delay

/**
 * Opens tabs one after another. Only for browsers whose tab storage nobody but
 * the browser itself can write. Slow, but it works everywhere.
 *
 * Every opened page becomes a visit of today. When the source knows the real
 * time, the visit gets it back afterwards.
 */
internal class TabOpener(
    private val context: Context,
    private val session: TransferSession,
    private val files: RootFiles
) {
    /** [newDates]: some pages stay in the history with today's date. */
    class Result(val asked: Int, val opened: Int, val newDates: Boolean)

    suspend fun open(target: BrowserPlace, tabs: List<PortableTab>): Result {
        val pages = tabs.filter { isMovableUrl(it.url) }.distinctBy { it.url }
        val screen = ScreenPilot(context)
        val startedAt = System.currentTimeMillis()
        var opened = 0
        try {
            pages.chunked(PAGES_PER_CALL).forEachIndexed { i, part ->
                session.checkCancelled()
                opened += screen.openPages(target.packageName, part.map { it.url }, first = i == 0)
                session.show("Open tabs: $opened of ${pages.size}")
            }
            // The browser writes its history and its tab list a moment later.
            if (opened > 0) delay(SETTLE_MILLIS)
        } finally {
            screen.comeBack()
        }
        session.diary.add(
            DiaryCode.MERGE, "category" to "OPEN_TABS", "way" to "INTENTS", "tabs" to tabs.size, "pages" to pages.size, "opened" to opened
        )
        if (opened == 0) return Result(pages.size, 0, newDates = false)
        session.script.stop(listOf(target.packageName))
        return Result(pages.size, opened, newDates = !restoreDates(target, pages, startedAt))
    }

    private suspend fun restoreDates(target: BrowserPlace, tabs: List<PortableTab>, startedAt: Long): Boolean {
        if (tabs.any { it.lastAccessMillis <= 0 }) return false
        val path = when (target) {
            is BrowserPlace.Chromium -> target.profile.history
            is BrowserPlace.Gecko -> target.profile.placesDb
        }
        val file = files.pull(path, "opened_history.db") ?: return false
        val changed = when (target) {
            is BrowserPlace.Chromium -> TabVisits.repairChromium(file, tabs, startedAt)
            is BrowserPlace.Gecko -> TabVisits.repairFirefox(file, tabs, startedAt)
        }
        session.diary.add(DiaryCode.MERGE, "category" to "OPEN_TABS", "dates_restored" to changed)
        return changed == 0 || files.push(file, path, target.packageName)
    }

    private companion object {
        const val PAGES_PER_CALL = 20
        const val SETTLE_MILLIS = 4_000L
    }
}
