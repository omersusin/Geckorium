package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.TransferCategory

/**
 * The order in which the engine works. The map on the Run screen draws its
 * stations in this order, so the gecko never has to walk back.
 *
 * Changed the steps in TransferEngine.move? Change it here too. A unit test
 * checks that no category is missing.
 */
object TransferPlan {

    val ORDER = listOf(
        TransferCategory.HISTORY,
        TransferCategory.BOOKMARKS,
        TransferCategory.COOKIES,
        TransferCategory.PASSWORDS,
        TransferCategory.ADDRESSES,
        TransferCategory.EXTENSIONS,
        TransferCategory.SETTINGS,
        TransferCategory.FIREFOX_ACCOUNT,
        // Some browsers have to be opened for their tabs. After that nothing may be written any more.
        TransferCategory.OPEN_TABS
    )

    /** Sorts the user's selection into working order. */
    fun sort(categories: Collection<TransferCategory>): List<TransferCategory> = ORDER.filter { it in categories }
}
