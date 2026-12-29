package com.omersusin.geckorium.core.parcel

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.extensions.BrowserExtension
import com.omersusin.geckorium.core.portable.BookmarkTree
import com.omersusin.geckorium.core.portable.PortableTab
import com.omersusin.geckorium.core.portable.SavedAddress
import com.omersusin.geckorium.core.portable.SavedCookie
import com.omersusin.geckorium.core.portable.SavedLogin
import com.omersusin.geckorium.core.portable.SavedPage

/**
 * The data of one browser in a form that no browser owns.
 *
 * This is what travels between two devices. A phone fills it from its browser,
 * a PC writes it into another one, or the other way round. Null means that the
 * category was not chosen or could not be read. An empty list means that the
 * browser has none.
 */
class Parcel(
    val source: ParcelSource,
    val pages: List<SavedPage>? = null,
    val bookmarks: BookmarkTree? = null,
    val cookies: List<SavedCookie>? = null,
    val logins: List<SavedLogin>? = null,
    val addresses: List<SavedAddress>? = null,
    val tabs: List<PortableTab>? = null,
    val extensions: List<BrowserExtension>? = null
) {
    /** How many items of each category are inside. This may be shown and logged. */
    val counts: Map<TransferCategory, Int>
        get() = listOfNotNull(
            pages?.let { TransferCategory.HISTORY to it.size },
            bookmarks?.let { TransferCategory.BOOKMARKS to it.bookmarkCount },
            tabs?.let { TransferCategory.OPEN_TABS to it.size },
            cookies?.let { TransferCategory.COOKIES to it.size },
            logins?.let { TransferCategory.PASSWORDS to it.size },
            addresses?.let { TransferCategory.ADDRESSES to it.size },
            extensions?.let { TransferCategory.EXTENSIONS to it.size }
        ).toMap()

    /** A copy with only these categories. */
    fun only(categories: Set<TransferCategory>) = Parcel(
        source,
        pages.takeIf { TransferCategory.HISTORY in categories },
        bookmarks.takeIf { TransferCategory.BOOKMARKS in categories },
        cookies.takeIf { TransferCategory.COOKIES in categories },
        logins.takeIf { TransferCategory.PASSWORDS in categories },
        addresses.takeIf { TransferCategory.ADDRESSES in categories },
        tabs.takeIf { TransferCategory.OPEN_TABS in categories },
        extensions.takeIf { TransferCategory.EXTENSIONS in categories }
    )

    override fun toString() = "Parcel($counts)"
}

class ParcelSource(
    /** The name of the browser that people know. */
    val label: String,
    val engine: EngineKind,
    /** "Android", "Windows", "macOS" or "Linux" */
    val system: String,
    val createdMillis: Long
)
