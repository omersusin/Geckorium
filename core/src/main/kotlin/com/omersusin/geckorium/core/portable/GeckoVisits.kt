package com.omersusin.geckorium.core.portable

/** Visit types of every Gecko browser (nsINavHistoryService.idl). */
object GeckoVisits {
    private const val LINK = 1
    private const val TYPED = 2
    private const val BOOKMARK = 3

    /** Frames, redirects and downloads: Firefox never lists them. */
    private val HIDDEN = setOf(0, 4, 5, 6, 7, 8)

    /** EXCLUDED_VISIT_TYPES: these do not count as a visit. */
    val NOT_COUNTED = setOf(0, 4, 7, 8, 9)

    fun kindOf(type: Int): VisitKind = when (type) {
        in HIDDEN -> VisitKind.HIDDEN
        TYPED -> VisitKind.TYPED
        BOOKMARK -> VisitKind.BOOKMARK
        else -> VisitKind.LINK
    }

    fun typeOf(visit: SavedVisit, sameEngine: Boolean): Int = when {
        sameEngine -> visit.raw
        visit.kind == VisitKind.TYPED -> TYPED
        visit.kind == VisitKind.BOOKMARK -> BOOKMARK
        else -> LINK
    }
}
