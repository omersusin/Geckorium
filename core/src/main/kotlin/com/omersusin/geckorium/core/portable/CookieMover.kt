package com.omersusin.geckorium.core.portable

sealed interface CookieOutcome {
    /** The target was never used, so it has no cookie database yet. */
    object TargetHasNoStore : CookieOutcome
    object WriteFailed : CookieOutcome
    data class Moved(val write: CookieWriteResult, val unreadable: Int, val googleSignIn: Int) : CookieOutcome
}

/** Copies website cookies, and with them the sign-ins, between any two browsers. */
class CookieMover(private val files: BrowserFiles) {

    /** Null when the browser never stored a cookie. */
    suspend fun read(source: BrowserPlace): CookieReadResult? {
        val path = pathOf(source) ?: return null
        val file = files.pull(path, "source_cookies.db") ?: return CookieReadResult(emptyList(), unreadable = 1)
        return when (source) {
            is BrowserPlace.Chromium -> ChromiumCookieStore.read(file, source.cipher)
            is BrowserPlace.Gecko -> GeckoCookieStore.read(file)
        }
    }

    suspend fun write(target: BrowserPlace, read: CookieReadResult, sameEngine: Boolean, nowMillis: Long): CookieOutcome {
        val path = pathOf(target) ?: return CookieOutcome.TargetHasNoStore
        val file = files.pull(path, "target_cookies.db") ?: return CookieOutcome.WriteFailed
        val result = when (target) {
            is BrowserPlace.Chromium -> ChromiumCookieStore.merge(
                file,
                read.cookies,
                sameEngine,
                nowMillis,
                bindEveryCookieToOwnSite =
                    ChromiumCookieStore.partitionsAllCookiesByDefault(target.packageName),
                cipher = target.cipher
            )
            is BrowserPlace.Gecko -> GeckoCookieStore.merge(file, read.cookies, sameEngine, nowMillis)
        }
        if (result.added + result.updated > 0 && !files.push(file, path, target.packageName)) {
            return CookieOutcome.WriteFailed
        }
        return CookieOutcome.Moved(result, read.unreadable, GoogleSignIn.count(read.cookies))
    }

    private suspend fun pathOf(place: BrowserPlace): String? = when (place) {
        is BrowserPlace.Chromium -> files.cookieFile(place.profile)
        is BrowserPlace.Gecko -> files.cookieFile(place.profile)
    }
}
