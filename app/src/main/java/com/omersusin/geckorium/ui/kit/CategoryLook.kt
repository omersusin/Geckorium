package com.omersusin.geckorium.ui.kit

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.capability.TransferCategory

/**
 * The face of a data category: icon + shape + tone + name. Every screen, chart,
 * notification and illustration takes it from here, so "Cookies" always looks
 * like Cookies.
 *
 * Adding a category? Add one line here. The compiler points to the rest.
 */
data class CategoryLook(
    @StringRes val label: Int,
    @StringRes val hint: Int,
    @DrawableRes val icon: Int,
    val shape: KitShape,
    val tone: Tone,
    /** "%s cookies". 0 for things that are not counted. */
    @PluralsRes val plural: Int = 0
) {
    /** "2,812 cookies", or just the number when there is no word for it. */
    fun count(context: Context, value: Long): String {
        val number = context.formatCount(value)
        if (plural == 0) return number
        return context.resources.getQuantityString(plural, value.coerceIn(0, 1_000_000).toInt(), number)
    }

    companion object {
        fun of(category: TransferCategory): CategoryLook = when (category) {
            TransferCategory.HISTORY -> CategoryLook(
                R.string.cat_history, R.string.cat_history_hint,
                R.drawable.sym_history, KitShape.COOKIE_9, Tone.MALACHITE, R.plurals.n_history
            )
            TransferCategory.BOOKMARKS -> CategoryLook(
                R.string.cat_bookmarks, R.string.cat_bookmarks_hint,
                R.drawable.sym_bookmark, KitShape.CLOVER_4, Tone.RHODONITE, R.plurals.n_bookmarks
            )
            TransferCategory.OPEN_TABS -> CategoryLook(
                R.string.cat_tabs, R.string.cat_tabs_hint,
                R.drawable.sym_tab_group, KitShape.SLANTED, Tone.AZURITE, R.plurals.n_tabs
            )
            TransferCategory.COOKIES -> CategoryLook(
                R.string.cat_cookies, R.string.cat_cookies_hint,
                R.drawable.sym_cookie, KitShape.COOKIE_7, Tone.CITRINE, R.plurals.n_cookies
            )
            TransferCategory.PASSWORDS -> CategoryLook(
                R.string.cat_passwords, R.string.cat_passwords_hint,
                R.drawable.sym_key, KitShape.GEM, Tone.AMETHYST, R.plurals.n_passwords
            )
            TransferCategory.ADDRESSES -> CategoryLook(
                R.string.cat_addresses, R.string.cat_addresses_hint,
                R.drawable.sym_contact_page, KitShape.ARCH, Tone.MALACHITE, R.plurals.n_addresses
            )
            TransferCategory.EXTENSIONS -> CategoryLook(
                R.string.cat_extensions, R.string.cat_extensions_hint,
                R.drawable.sym_extension, KitShape.PUFFY, Tone.AQUAMARINE, R.plurals.n_extensions
            )
            TransferCategory.SETTINGS -> CategoryLook(
                R.string.cat_settings, R.string.cat_settings_hint,
                R.drawable.sym_tune, KitShape.COOKIE_12, Tone.CITRINE, R.plurals.n_settings
            )
            TransferCategory.FIREFOX_ACCOUNT -> CategoryLook(
                R.string.cat_account, R.string.cat_account_hint,
                R.drawable.sym_account, KitShape.SUNNY, Tone.RHODONITE
            )
        }

        /** Null for names that an older or newer version wrote to History. */
        fun of(name: String): CategoryLook? =
            TransferCategory.entries.firstOrNull { it.name == name }?.let(::of)
    }
}
