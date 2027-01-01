package com.omersusin.geckorium.core.capability

import com.omersusin.geckorium.core.source.SourceAdapterId

/**
 * What kind of browser an app is.
 *
 * GECKO and CHROMIUM browsers can be sources and targets. WEBVIEW is an app
 * that shows websites with Android's WebView. Geckorium reads such an app but
 * never writes into it.
 */
enum class EngineKind { GECKO, CHROMIUM, WEBVIEW, UNKNOWN }

/**
 * Kinds of data that can move. The order is the order on the Transfer screen.
 *
 * Adding one? Add it here and build. The compiler lists every place that has to
 * know it. Then add a step in TransferEngine and a line in TransferPlan.
 */
enum class TransferCategory {
    HISTORY,
    BOOKMARKS,
    OPEN_TABS,
    COOKIES,
    PASSWORDS,
    ADDRESSES,
    EXTENSIONS,
    SETTINGS,
    FIREFOX_ACCOUNT
}

enum class CategorySupport {
    /** Moves completely. */
    SUPPORTED,

    /** Moves, and the reason names what the user may have to do. */
    LIMITED,

    /** Only links to a store. Nothing is copied. */
    CATALOG_ONLY,

    /** Does not move for this pair. */
    UNAVAILABLE
}

enum class CapabilityReason {
    NONE,
    SAME_ENGINE_COPY,
    CROSS_ENGINE_CONVERSION,
    MAY_NEED_FILE,
    STORE_LINKS_ONLY,
    SAME_ENGINE_ONLY,
    GECKO_ONLY,
    TARGET_HAS_NO_EXTENSION_UI,
    NOT_AVAILABLE_IN_SOURCE,
    WEBVIEW_SOURCE_LIMIT,
    UNSUPPORTED_ROLE,
    SAME_PACKAGE,
    UNKNOWN_ENGINE
}

data class CategoryCapability(
    val category: TransferCategory,
    val support: CategorySupport,
    val reason: CapabilityReason = CapabilityReason.NONE
) {
    /** True when choosing the category moves data. */
    val copiesData: Boolean
        get() = support == CategorySupport.SUPPORTED || support == CategorySupport.LIMITED
}

/**
 * The one place that knows what each pair of browsers can exchange. Screens,
 * checks and the engine all ask here, so they can never promise different things.
 */
object TransferCapabilities {

    /**
     * Browsers that come without extensions. Only asked while nobody has looked
     * into the profile: the profile itself is better evidence.
     */
    private val WITHOUT_EXTENSIONS = listOf("com.android.chrome", "com.chrome.", "org.mozilla.focus", "org.mozilla.klar")

    /** Browsers that may hand their passwords to Google Password Manager instead of keeping them in the profile. */
    private val WITH_GOOGLE_PASSWORDS = listOf("com.android.chrome", "com.chrome.")

    private val READABLE_IN_APPS = mapOf(
        SourceAdapterId.MAGLEV to setOf(
            TransferCategory.HISTORY, TransferCategory.BOOKMARKS, TransferCategory.OPEN_TABS, TransferCategory.COOKIES
        ),
        SourceAdapterId.ONE_DM_PLUS to setOf(
            TransferCategory.HISTORY, TransferCategory.OPEN_TABS, TransferCategory.COOKIES
        ),
        SourceAdapterId.GENERIC to setOf(TransferCategory.COOKIES)
    )

    fun canBeSource(kind: EngineKind): Boolean = kind != EngineKind.UNKNOWN

    fun canBeTarget(kind: EngineKind): Boolean = kind == EngineKind.GECKO || kind == EngineKind.CHROMIUM

    /** [seen] is what the profile says, null while nobody has looked. */
    fun runsExtensions(kind: EngineKind, packageName: String?, seen: Boolean? = null): Boolean =
        canBeTarget(kind) && (seen ?: WITHOUT_EXTENSIONS.none { packageName.orEmpty().startsWith(it) })

    fun forPair(
        source: EngineKind,
        target: EngineKind,
        targetPackage: String? = null,
        sourceAdapterId: String? = null,
        targetRunsExtensions: Boolean? = null
    ): List<CategoryCapability> = TransferCategory.entries.map {
        of(source, target, it, targetPackage, sourceAdapterId, targetRunsExtensions)
    }

    fun of(
        source: EngineKind,
        target: EngineKind,
        category: TransferCategory,
        targetPackage: String? = null,
        sourceAdapterId: String? = null,
        targetRunsExtensions: Boolean? = null
    ): CategoryCapability {
        if (!canBeSource(source) || !canBeTarget(target)) {
            return unavailable(category, CapabilityReason.UNSUPPORTED_ROLE)
        }
        if (source == EngineKind.WEBVIEW) return fromApp(category, SourceAdapterId.fromId(sourceAdapterId))
        val same = source == target
        val moved = CategoryCapability(
            category, CategorySupport.SUPPORTED,
            if (same) CapabilityReason.SAME_ENGINE_COPY else CapabilityReason.CROSS_ENGINE_CONVERSION
        )
        return when (category) {
            TransferCategory.HISTORY,
            TransferCategory.BOOKMARKS,
            TransferCategory.OPEN_TABS,
            TransferCategory.COOKIES,
            TransferCategory.ADDRESSES -> moved

            TransferCategory.PASSWORDS ->
                if (WITH_GOOGLE_PASSWORDS.none { targetPackage.orEmpty().startsWith(it) }) moved
                else CategoryCapability(category, CategorySupport.LIMITED, CapabilityReason.MAY_NEED_FILE)

            TransferCategory.EXTENSIONS -> when {
                !runsExtensions(target, targetPackage, targetRunsExtensions) ->
                    unavailable(category, CapabilityReason.TARGET_HAS_NO_EXTENSION_UI)
                same -> moved
                else -> CategoryCapability(category, CategorySupport.CATALOG_ONLY, CapabilityReason.STORE_LINKS_ONLY)
            }

            TransferCategory.SETTINGS -> if (same) moved else unavailable(category, CapabilityReason.SAME_ENGINE_ONLY)

            TransferCategory.FIREFOX_ACCOUNT ->
                if (same && source == EngineKind.GECKO) moved else unavailable(category, CapabilityReason.GECKO_ONLY)
        }
    }

    private fun fromApp(category: TransferCategory, adapter: SourceAdapterId?): CategoryCapability = when {
        category in READABLE_IN_APPS[adapter].orEmpty() ->
            CategoryCapability(category, CategorySupport.SUPPORTED, CapabilityReason.CROSS_ENGINE_CONVERSION)
        adapter == SourceAdapterId.ONE_DM_PLUS && category == TransferCategory.BOOKMARKS ->
            unavailable(category, CapabilityReason.NOT_AVAILABLE_IN_SOURCE)
        else -> unavailable(category, CapabilityReason.WEBVIEW_SOURCE_LIMIT)
    }

    private fun unavailable(category: TransferCategory, reason: CapabilityReason) =
        CategoryCapability(category, CategorySupport.UNAVAILABLE, reason)
}

/** How a pair of browsers exchanges data. History stores the names, so do not rename them. */
enum class TransferRoute { SAME_ENGINE, CROSS_ENGINE, WEBVIEW_SOURCE, UNSUPPORTED }

data class TransferRouteDecision(val route: TransferRoute, val reason: CapabilityReason) {
    val canStart: Boolean get() = route != TransferRoute.UNSUPPORTED
}

object TransferRouter {

    fun route(
        source: EngineKind,
        target: EngineKind,
        samePackage: Boolean = false,
        sourceAdapterId: String? = null
    ): TransferRouteDecision {
        fun no(reason: CapabilityReason) = TransferRouteDecision(TransferRoute.UNSUPPORTED, reason)
        return when {
            samePackage -> no(CapabilityReason.SAME_PACKAGE)
            source == EngineKind.UNKNOWN || target == EngineKind.UNKNOWN -> no(CapabilityReason.UNKNOWN_ENGINE)
            !TransferCapabilities.canBeTarget(target) -> no(CapabilityReason.UNSUPPORTED_ROLE)
            source == EngineKind.WEBVIEW ->
                if (SourceAdapterId.fromId(sourceAdapterId) == null) no(CapabilityReason.WEBVIEW_SOURCE_LIMIT)
                else TransferRouteDecision(TransferRoute.WEBVIEW_SOURCE, CapabilityReason.CROSS_ENGINE_CONVERSION)
            source == target -> TransferRouteDecision(TransferRoute.SAME_ENGINE, CapabilityReason.SAME_ENGINE_COPY)
            else -> TransferRouteDecision(TransferRoute.CROSS_ENGINE, CapabilityReason.CROSS_ENGINE_CONVERSION)
        }
    }
}
