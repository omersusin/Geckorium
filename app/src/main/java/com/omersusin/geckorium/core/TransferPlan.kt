package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.capability.TransferCategory.BOOKMARKS
import com.omersusin.geckorium.core.capability.TransferCategory.COOKIES
import com.omersusin.geckorium.core.capability.TransferCategory.EXTENSIONS
import com.omersusin.geckorium.core.capability.TransferCategory.FIREFOX_ACCOUNT
import com.omersusin.geckorium.core.capability.TransferCategory.HISTORY
import com.omersusin.geckorium.core.capability.TransferCategory.OPEN_TABS
import com.omersusin.geckorium.core.capability.TransferCategory.PASSWORDS

/**
 * The order in which the engines really work. The map on the Run screen draws
 * its stations in this order, so the gecko never has to walk back.
 *
 * Changed the order of the work in an engine? Change it here too.
 */
object TransferPlan {

    private val GECKO = listOf(
        OPEN_TABS, EXTENSIONS, FIREFOX_ACCOUNT, HISTORY, BOOKMARKS, COOKIES, PASSWORDS
    )
    private val CHROMIUM = listOf(
        HISTORY, BOOKMARKS, COOKIES, OPEN_TABS, EXTENSIONS, PASSWORDS, FIREFOX_ACCOUNT
    )
    private val CONVERT = listOf(
        HISTORY, BOOKMARKS, COOKIES, PASSWORDS, EXTENSIONS, OPEN_TABS, FIREFOX_ACCOUNT
    )

    fun order(source: EngineKind, target: EngineKind): List<TransferCategory> = when {
        source == EngineKind.GECKO && target == EngineKind.GECKO -> GECKO
        source == EngineKind.CHROMIUM && target == EngineKind.CHROMIUM -> CHROMIUM
        else -> CONVERT
    }

    /** Sorts the user's selection into working order. */
    fun sort(
        categories: Collection<TransferCategory>,
        source: EngineKind,
        target: EngineKind
    ): List<TransferCategory> = order(source, target).filter { it in categories }
}
