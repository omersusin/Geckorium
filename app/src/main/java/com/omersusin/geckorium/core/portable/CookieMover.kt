package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.BrowserPaths

sealed interface CookieOutcome {
    /** The source never stored a cookie. */
    object SourceHasNone : CookieOutcome

    /** The target was never used, so it has no cookie database yet. */
    object TargetHasNoStore : CookieOutcome
    object SourceUnreadable : CookieOutcome
    object WriteFailed : CookieOutcome
    data class Moved(val write: CookieWriteResult, val unreadable: Int, val googleSignIn: Int) : CookieOutcome
}

/** Copies website cookies, and with them the sign-ins, between any two browsers. */
class CookieMover(private val files: RootFiles) {

    suspend fun move(source: BrowserPlace, target: BrowserPlace, nowMillis: Long): CookieOutcome {
        val path = pathOf(source) ?: return CookieOutcome.SourceHasNone
        val file = files.pull(path, "source_cookies.db") ?: return CookieOutcome.SourceUnreadable
        val read = when (source) {
            is BrowserPlace.Chromium -> ChromiumCookieStore.read(file)
            is BrowserPlace.Gecko -> GeckoCookieStore.read(file)
        }
        if (read.cookies.isEmpty()) {
            return if (read.unreadable > 0) CookieOutcome.SourceUnreadable else CookieOutcome.SourceHasNone
        }
        return write(target, read, sameEngine(source, target), nowMillis)
    }

    /** Also used for cookies of WebView apps. */
    suspend fun write(target: BrowserPlace, read: CookieReadResult, sameEngine: Boolean, nowMillis: Long): CookieOutcome {
        val path = pathOf(target) ?: return CookieOutcome.TargetHasNoStore
        val file = files.pull(path, "target_cookies.db") ?: return CookieOutcome.WriteFailed
        val result = when (target) {
            is BrowserPlace.Chromium -> ChromiumCookieStore.merge(file, read.cookies, sameEngine, nowMillis)
            is BrowserPlace.Gecko -> GeckoCookieStore.merge(file, read.cookies, sameEngine, nowMillis)
        }
        if (result.added + result.updated > 0 && !files.push(file, path, target.packageName)) {
            return CookieOutcome.WriteFailed
        }
        return CookieOutcome.Moved(result, read.unreadable, GoogleSignIn.count(read.cookies))
    }

    private suspend fun pathOf(place: BrowserPlace): String? = when (place) {
        is BrowserPlace.Chromium -> BrowserPaths.chromiumCookies(place.profile)
        is BrowserPlace.Gecko -> BrowserPaths.geckoCookies(place.profile)
    }
}
