package com.omersusin.geckorium.core.portable

import com.omersusin.geckorium.core.ChromiumProfile
import com.omersusin.geckorium.core.GeckoProfile

/** One side of a transfer: a browser and the profile Geckorium works on. */
sealed interface BrowserPlace {
    val packageName: String

    /** The name people know, for messages. */
    val label: String

    class Chromium(
        override val packageName: String,
        override val label: String,
        val profile: ChromiumProfile,
        val cipher: ChromiumCipher = ChromiumCrypto
    ) : BrowserPlace

    class Gecko(
        override val packageName: String,
        override val label: String,
        val profile: GeckoProfile
    ) : BrowserPlace
}

/** Two browsers of one family can exchange details that the other family has no word for. */
fun sameEngine(a: BrowserPlace, b: BrowserPlace): Boolean =
    (a is BrowserPlace.Chromium) == (b is BrowserPlace.Chromium)
