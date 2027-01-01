package com.omersusin.geckorium.core.extensions

import com.omersusin.geckorium.core.capability.EngineKind

/** An extension that the user installed in a browser. Parts of the browser are never in here. */
data class BrowserExtension(
    val id: String,
    val name: String,
    val version: String = "",
    val enabled: Boolean = true
) {
    /** For extensions that are in no list: two stores, two ids, but often one name. */
    val plainName: String get() = name.lowercase().filter { it.isLetterOrDigit() }

    companion object {
        /** Names come from files of other people. Only one line of normal length gets to the screen. */
        fun cleanName(raw: String, fallback: String): String = raw
            .map { if (it.isISOControl()) ' ' else it }.joinToString("")
            .replace(Regex("\\s+"), " ").trim().take(160)
            .ifEmpty { fallback }
    }
}

/** What a transfer does with one extension. History stores these names, so do not rename them. */
enum class ExtensionAction {
    /** Program, settings and registration move. */
    COPY,

    /** The settings move, the program has to come from the store. */
    BRIDGE,

    /** Nothing moves. The user gets a link. */
    STORE_LINKS_ONLY,

    /** The target cannot run extensions. */
    UNAVAILABLE;

    /** True when a switch makes sense. */
    val moves: Boolean get() = this == COPY || this == BRIDGE

    /** True when the user has something to install after the transfer. */
    val needsStore: Boolean get() = this == BRIDGE || this == STORE_LINKS_ONLY
}

/** [inTarget] is the same extension in the target, when it is installed there. */
data class ExtensionDecision(
    val extension: BrowserExtension,
    val action: ExtensionAction,
    val inTarget: BrowserExtension? = null
)

/** The extensions of the source and what happens to each of them. No Android, only rules. */
data class ExtensionPlan(val decisions: List<ExtensionDecision>) {

    /** Extensions for which the transfer or the user can do something. */
    val ids: Set<String>
        get() = decisions.filter { it.action != ExtensionAction.UNAVAILABLE }.mapTo(LinkedHashSet()) { it.extension.id }

    companion object {
        fun of(
            source: EngineKind,
            target: EngineKind,
            inSource: List<BrowserExtension>,
            inTarget: List<BrowserExtension>,
            targetRunsExtensions: Boolean,
            twins: ExtensionTwins
        ): ExtensionPlan {
            val action = when {
                !targetRunsExtensions -> ExtensionAction.UNAVAILABLE
                source == target -> ExtensionAction.COPY
                source == EngineKind.GECKO && target == EngineKind.CHROMIUM -> ExtensionAction.BRIDGE
                else -> ExtensionAction.STORE_LINKS_ONLY
            }
            return ExtensionPlan(
                inSource.sortedBy { it.name.lowercase() }.map { ExtensionDecision(it, action, find(it, inTarget, twins)) }
            )
        }

        /** The same extension in another browser: by id, by the list of pairs, and only then by name. */
        fun find(extension: BrowserExtension, others: List<BrowserExtension>, twins: ExtensionTwins): BrowserExtension? {
            val twin = twins.twin(extension.id)
            return others.firstOrNull { it.id == extension.id }
                ?: others.firstOrNull { it.id == twin }
                ?: others.firstOrNull { it.plainName.isNotEmpty() && it.plainName == extension.plainName }
        }
    }
}
