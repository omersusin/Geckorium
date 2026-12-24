package com.omersusin.geckorium.core.portable

/** One open tab in a form that no browser owns. */
class PortableTab(
    val url: String,
    val title: String,
    /** When the user last looked at it, 0 when the source does not say. */
    val lastAccessMillis: Long,
    /**
     * Back/forward list and page state in Chromium's own format. Only another
     * Chromium browser can use it.
     */
    val chromiumState: ByteArray? = null,
    /** The same for Gecko: the text that GeckoView calls GECKO_STATE. */
    val geckoState: String? = null
) {
    override fun toString() = "PortableTab(***)"
}

/** Start pages and settings pages are not worth moving. */
internal fun isMovableUrl(url: String): Boolean =
    url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
