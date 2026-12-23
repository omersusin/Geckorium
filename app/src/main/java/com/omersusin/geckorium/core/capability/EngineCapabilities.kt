package com.omersusin.geckorium.core.capability

import com.omersusin.geckorium.core.source.SourceAdapterId
import com.omersusin.geckorium.model.BrowserType

/**
 * App-facing engine classification.
 *
 * GECKO and CHROMIUM browsers can be sources and targets. WEBVIEW covers
 * apps that embed a WebView and expose data through an explicit read-only
 * source adapter (Maglev, 1DM+ or the opt-in generic WebView probe). They
 * are never migration targets.
 */
enum class EngineKind { GECKO, CHROMIUM, WEBVIEW, UNKNOWN }

/** Data categories that can be selected for a transfer. */
enum class TransferCategory {
    HISTORY,
    BOOKMARKS,
    OPEN_TABS,
    COOKIES,
    PASSWORDS,
    EXTENSIONS,
    FIREFOX_ACCOUNT
}

enum class CategorySupport {
    /** Verified native copy or cross-engine conversion. */
    SUPPORTED,

    /** Verified, but with a known limitation described by the reason. */
    LIMITED,

    /** Only store/catalog links are provided; no data or binaries are copied. */
    CATALOG_ONLY,

    /** The category is not transferred for this pair. */
    UNAVAILABLE
}

enum class CapabilityReason {
    NONE,
    SAME_ENGINE_COPY,
    CROSS_ENGINE_CONVERSION,
    PLAINTEXT_ONLY,
    SAME_ENGINE_ONLY,
    STORE_LINKS_ONLY,
    TARGET_HAS_NO_EXTENSION_UI,
    HMAC_PROTECTED_PREFERENCES,
    GECKO_ONLY,
    ENCRYPTED_IN_SOURCE,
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
    /** Whether the user may select the category for transfer. */
    val isSelectable: Boolean
        get() = support == CategorySupport.SUPPORTED || support == CategorySupport.LIMITED

    /** Whether choosing the category moves user data or binaries. */
    val copiesData: Boolean
        get() = support == CategorySupport.SUPPORTED || support == CategorySupport.LIMITED

    /** Whether the category is informational (store/catalog links). */
    val isCatalogOnly: Boolean
        get() = support == CategorySupport.CATALOG_ONLY
}

/** Role capabilities of one engine kind. */
data class EngineCapabilities(
    val kind: EngineKind,
    val canBeSource: Boolean,
    val canBeTarget: Boolean
)

/**
 * Single source of truth for what each engine pair can do. UI chips, preflight
 * state and the migration router all read from this matrix instead of
 * asserting capabilities from raw engine names.
 */
object TransferCapabilities {

    private val CHROMIUM_WITHOUT_EXTENSION_UI = setOf(
        "com.android.chrome",
        "com.chrome.beta",
        "com.chrome.dev",
        "com.chrome.canary"
    )

    private val GECKO_WITHOUT_EXTENSION_UI = setOf(
        "org.mozilla.focus",
        "org.mozilla.klar"
    )

    fun engine(kind: EngineKind): EngineCapabilities = when (kind) {
        EngineKind.GECKO -> EngineCapabilities(kind, canBeSource = true, canBeTarget = true)
        EngineKind.CHROMIUM -> EngineCapabilities(kind, canBeSource = true, canBeTarget = true)
        EngineKind.WEBVIEW -> EngineCapabilities(kind, canBeSource = true, canBeTarget = false)
        EngineKind.UNKNOWN -> EngineCapabilities(kind, canBeSource = false, canBeTarget = false)
    }

    fun canBeSource(kind: EngineKind): Boolean = engine(kind).canBeSource

    fun canBeTarget(kind: EngineKind): Boolean = engine(kind).canBeTarget

    /** Maps a binary browser engine to the legacy transfer family. */
    fun toBrowserType(kind: EngineKind): BrowserType? = when (kind) {
        EngineKind.GECKO -> BrowserType.GECKO
        EngineKind.CHROMIUM -> BrowserType.CHROMIUM
        EngineKind.WEBVIEW, EngineKind.UNKNOWN -> null
    }

    fun fromBrowserType(type: BrowserType): EngineKind = when (type) {
        BrowserType.GECKO -> EngineKind.GECKO
        BrowserType.CHROMIUM -> EngineKind.CHROMIUM
        BrowserType.UNKNOWN -> EngineKind.UNKNOWN
    }

    fun chromiumExtensionUiAvailable(pkg: String): Boolean =
        pkg !in CHROMIUM_WITHOUT_EXTENSION_UI

    fun geckoExtensionUiAvailable(pkg: String): Boolean =
        pkg !in GECKO_WITHOUT_EXTENSION_UI

    fun targetSupportsExtensions(target: EngineKind, targetPackage: String?): Boolean = when (target) {
        EngineKind.CHROMIUM -> targetPackage == null || chromiumExtensionUiAvailable(targetPackage)
        EngineKind.GECKO -> targetPackage == null || geckoExtensionUiAvailable(targetPackage)
        else -> false
    }

    fun forPair(
        source: EngineKind,
        target: EngineKind,
        targetPackage: String? = null,
        sourceAdapterId: String? = null
    ): List<CategoryCapability> = TransferCategory.entries.map { category ->
        of(source, target, category, targetPackage, sourceAdapterId)
    }

    fun of(
        source: EngineKind,
        target: EngineKind,
        category: TransferCategory,
        targetPackage: String? = null,
        sourceAdapterId: String? = null
    ): CategoryCapability {
        if (!canBeSource(source) || !canBeTarget(target)) {
            return CategoryCapability(category, CategorySupport.UNAVAILABLE, CapabilityReason.UNSUPPORTED_ROLE)
        }
        if (source == target) {
            return sameEngine(source, category, targetPackage)
        }
        if (source == EngineKind.WEBVIEW) {
            return webViewToTarget(sourceAdapterId, category)
        }
        return crossEngine(category)
    }

    fun supports(
        source: EngineKind,
        target: EngineKind,
        category: TransferCategory,
        targetPackage: String? = null,
        sourceAdapterId: String? = null
    ): Boolean = of(source, target, category, targetPackage, sourceAdapterId).isSelectable

    private fun sameEngine(
        engine: EngineKind,
        category: TransferCategory,
        targetPackage: String?
    ): CategoryCapability {
        val hasExtensionUi = targetSupportsExtensions(engine, targetPackage)
        return when (engine) {
            EngineKind.GECKO -> when (category) {
                TransferCategory.HISTORY,
                TransferCategory.BOOKMARKS,
                TransferCategory.OPEN_TABS,
                TransferCategory.COOKIES,
                TransferCategory.PASSWORDS,
                TransferCategory.FIREFOX_ACCOUNT -> supported(category, CapabilityReason.SAME_ENGINE_COPY)

                TransferCategory.EXTENSIONS -> if (hasExtensionUi) {
                    supported(category, CapabilityReason.SAME_ENGINE_COPY)
                } else {
                    CategoryCapability(
                        category, CategorySupport.LIMITED,
                        CapabilityReason.TARGET_HAS_NO_EXTENSION_UI
                    )
                }
            }

            EngineKind.CHROMIUM -> when (category) {
                TransferCategory.HISTORY,
                TransferCategory.BOOKMARKS,
                TransferCategory.OPEN_TABS,
                TransferCategory.COOKIES -> supported(category, CapabilityReason.SAME_ENGINE_COPY)

                TransferCategory.PASSWORDS -> unavailable(
                    category, CapabilityReason.ENCRYPTED_IN_SOURCE
                )

                TransferCategory.EXTENSIONS -> when {
                    !hasExtensionUi -> CategoryCapability(
                        category, CategorySupport.LIMITED,
                        CapabilityReason.TARGET_HAS_NO_EXTENSION_UI
                    )
                    // Extension files and data can be copied same-engine, but
                    // Chromium's Secure Preferences HMAC is left untouched, so
                    // target registrations stay valid instead of being forged.
                    else -> CategoryCapability(
                        category, CategorySupport.LIMITED,
                        CapabilityReason.HMAC_PROTECTED_PREFERENCES
                    )
                }

                TransferCategory.FIREFOX_ACCOUNT -> unavailable(
                    category, CapabilityReason.GECKO_ONLY
                )
            }

            else -> unavailable(category, CapabilityReason.UNSUPPORTED_ROLE)
        }
    }

    private fun crossEngine(category: TransferCategory): CategoryCapability = when (category) {
        TransferCategory.HISTORY,
        TransferCategory.BOOKMARKS,
        TransferCategory.OPEN_TABS -> supported(category, CapabilityReason.CROSS_ENGINE_CONVERSION)

        TransferCategory.COOKIES -> CategoryCapability(
            category, CategorySupport.LIMITED, CapabilityReason.PLAINTEXT_ONLY
        )

        TransferCategory.PASSWORDS -> unavailable(category, CapabilityReason.SAME_ENGINE_ONLY)

        TransferCategory.EXTENSIONS -> CategoryCapability(
            category, CategorySupport.CATALOG_ONLY, CapabilityReason.STORE_LINKS_ONLY
        )

        TransferCategory.FIREFOX_ACCOUNT -> unavailable(category, CapabilityReason.GECKO_ONLY)
    }

    private fun webViewToTarget(
        sourceAdapterId: String?,
        category: TransferCategory
    ): CategoryCapability {
        val adapter = SourceAdapterId.fromId(sourceAdapterId)
        if (category == TransferCategory.COOKIES) {
            return if (adapter != null) {
                CategoryCapability(
                    category, CategorySupport.LIMITED, CapabilityReason.PLAINTEXT_ONLY
                )
            } else {
                unavailable(category, CapabilityReason.WEBVIEW_SOURCE_LIMIT)
            }
        }
        return when (adapter) {
            SourceAdapterId.MAGLEV -> when (category) {
                TransferCategory.HISTORY,
                TransferCategory.OPEN_TABS,
                TransferCategory.BOOKMARKS -> supported(
                    category, CapabilityReason.CROSS_ENGINE_CONVERSION
                )
                TransferCategory.PASSWORDS,
                TransferCategory.EXTENSIONS,
                TransferCategory.FIREFOX_ACCOUNT -> unavailable(
                    category, CapabilityReason.WEBVIEW_SOURCE_LIMIT
                )
                TransferCategory.COOKIES -> CategoryCapability(
                    category, CategorySupport.LIMITED, CapabilityReason.PLAINTEXT_ONLY
                )
            }

            SourceAdapterId.ONE_DM_PLUS -> when (category) {
                TransferCategory.HISTORY,
                TransferCategory.OPEN_TABS -> supported(
                    category, CapabilityReason.CROSS_ENGINE_CONVERSION
                )
                TransferCategory.BOOKMARKS -> unavailable(
                    category, CapabilityReason.NOT_AVAILABLE_IN_SOURCE
                )
                TransferCategory.COOKIES -> CategoryCapability(
                    category, CategorySupport.LIMITED, CapabilityReason.PLAINTEXT_ONLY
                )
                TransferCategory.PASSWORDS,
                TransferCategory.EXTENSIONS,
                TransferCategory.FIREFOX_ACCOUNT -> unavailable(
                    category, CapabilityReason.WEBVIEW_SOURCE_LIMIT
                )
            }

            SourceAdapterId.GENERIC, null -> unavailable(
                category, CapabilityReason.WEBVIEW_SOURCE_LIMIT
            )
        }
    }

    private fun supported(category: TransferCategory, reason: CapabilityReason) =
        CategoryCapability(category, CategorySupport.SUPPORTED, reason)

    private fun unavailable(category: TransferCategory, reason: CapabilityReason) =
        CategoryCapability(category, CategorySupport.UNAVAILABLE, reason)
}

/** High-level transfer route chosen for an engine pair. */
enum class TransferRoute { SAME_ENGINE, CROSS_ENGINE, WEBVIEW_SOURCE, UNSUPPORTED }

data class TransferRouteDecision(
    val route: TransferRoute,
    val source: EngineKind,
    val target: EngineKind,
    val canStart: Boolean,
    val reason: CapabilityReason
)

object TransferRouter {

    fun route(
        source: EngineKind,
        target: EngineKind,
        samePackage: Boolean = false,
        sourceAdapterId: String? = null
    ): TransferRouteDecision {
        if (samePackage) {
            return TransferRouteDecision(
                TransferRoute.UNSUPPORTED, source, target, false, CapabilityReason.SAME_PACKAGE
            )
        }
        if (source == EngineKind.UNKNOWN || target == EngineKind.UNKNOWN) {
            return TransferRouteDecision(
                TransferRoute.UNSUPPORTED, source, target, false, CapabilityReason.UNKNOWN_ENGINE
            )
        }
        if (!TransferCapabilities.canBeSource(source) || !TransferCapabilities.canBeTarget(target)) {
            return TransferRouteDecision(
                TransferRoute.UNSUPPORTED, source, target, false, CapabilityReason.UNSUPPORTED_ROLE
            )
        }
        if (source == EngineKind.WEBVIEW) {
            return if (SourceAdapterId.fromId(sourceAdapterId) != null) {
                TransferRouteDecision(
                    TransferRoute.WEBVIEW_SOURCE,
                    source,
                    target,
                    true,
                    CapabilityReason.CROSS_ENGINE_CONVERSION
                )
            } else {
                TransferRouteDecision(
                    TransferRoute.UNSUPPORTED,
                    source,
                    target,
                    false,
                    CapabilityReason.WEBVIEW_SOURCE_LIMIT
                )
            }
        }
        return if (source == target) {
            TransferRouteDecision(
                TransferRoute.SAME_ENGINE, source, target, true, CapabilityReason.SAME_ENGINE_COPY
            )
        } else {
            TransferRouteDecision(
                TransferRoute.CROSS_ENGINE, source, target, true, CapabilityReason.CROSS_ENGINE_CONVERSION
            )
        }
    }
}
