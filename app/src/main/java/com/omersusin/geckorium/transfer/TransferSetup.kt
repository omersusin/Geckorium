package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.TransferPlan
import com.omersusin.geckorium.core.capability.CapabilityReason
import com.omersusin.geckorium.core.capability.CategoryCapability
import com.omersusin.geckorium.core.capability.CategorySupport
import com.omersusin.geckorium.core.capability.TransferCapabilities
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision

/** What the user switched. Everything not mentioned here is on. */
data class Selection(
    val off: Set<TransferCategory> = emptySet(),
    /** Pair key the user allowed passwords for. Never saved to disk. */
    val passwordsFor: String = "",
    /** [leftOut] belongs to this pair key only. */
    val extensionsFor: String = "",
    val leftOut: Set<String> = emptySet()
)

/** One line under "What moves". */
data class SetupItem(
    val capability: CategoryCapability,
    val on: Boolean,
    /** False when there is nothing to move, for example no signed-in account. */
    val available: Boolean,
    /** Number of items in the source, or -1 while unknown. */
    val count: Long = -1,
    /** Only for extensions: how many of [count] are selected. */
    val selected: Int = -1
) {
    val category: TransferCategory get() = capability.category
    val moves: Boolean get() = on && available
}

/** The first reason why Start is not possible. */
enum class StartBlock { BUSY, PAIR, ACCESS, CHECKING, SOURCE_EMPTY, SPACE, ITEMS }

/**
 * Everything the Transfer screen shows, computed from state. No Android
 * classes, no side effects: all rules of the screen are covered by unit tests.
 */
internal data class TransferSetup(
    val pair: String,
    val items: List<SetupItem>,
    /** Categories this pair cannot move, with the reason. */
    val impossible: List<CategoryCapability>,
    val block: StartBlock?
) {
    companion object {

        fun pairKey(source: String, target: String) = "$source>$target"

        fun of(
            source: BrowserRef?,
            target: BrowserRef?,
            selection: Selection,
            preflight: Preflight,
            accessReady: Boolean,
            busy: Boolean
        ): TransferSetup {
            if (source == null || target == null || source.packageName == target.packageName) {
                return TransferSetup("", emptyList(), emptyList(), if (busy) StartBlock.BUSY else StartBlock.PAIR)
            }
            val pair = pairKey(source.packageName, target.packageName)
            val known = preflight.takeIf { it.key == pair } ?: Preflight()
            val (possible, impossible) = TransferCapabilities
                .forPair(source.engine, target.engine, target.packageName, source.sourceAdapterId)
                .partition(::isPossible)
            val items = possible.map { item(it, pair, selection, known) }
            val block = when {
                busy -> StartBlock.BUSY
                !accessReady -> StartBlock.ACCESS
                known.key.isEmpty() || (known.loading && known.sourceReady == null) -> StartBlock.CHECKING
                known.sourceReady == false -> StartBlock.SOURCE_EMPTY
                known.spaceTooLow -> StartBlock.SPACE
                items.none { it.moves } -> StartBlock.ITEMS
                else -> null
            }
            return TransferSetup(pair, items, impossible, block)
        }

        /** A target that cannot run extensions gains nothing from copied files. */
        private fun isPossible(it: CategoryCapability) =
            it.support != CategorySupport.UNAVAILABLE && it.reason != CapabilityReason.TARGET_HAS_NO_EXTENSION_UI

        private fun item(
            capability: CategoryCapability,
            pair: String,
            selection: Selection,
            known: Preflight
        ): SetupItem {
            val category = capability.category
            val on = category !in selection.off
            return when (category) {
                TransferCategory.PASSWORDS -> {
                    val count = known.counts[category] ?: -1
                    SetupItem(capability, selection.passwordsFor == pair, count != 0L, count)
                }
                TransferCategory.EXTENSIONS -> {
                    val ids = known.extensionIds
                    val left = if (selection.extensionsFor == pair) selection.leftOut else emptySet()
                    val selected = if (!on) 0 else ids.count { it !in left }
                    val loaded = known.extensionsLoaded
                    SetupItem(
                        capability,
                        on = on && (!loaded || selected > 0),
                        available = !loaded || ids.isNotEmpty(),
                        count = if (loaded) ids.size.toLong() else -1,
                        selected = if (loaded) selected else -1
                    )
                }
                TransferCategory.FIREFOX_ACCOUNT ->
                    SetupItem(capability, on, available = known.account?.canTransfer == true)
                else -> {
                    val count = known.counts[category] ?: -1
                    SetupItem(capability, on, count != 0L, count)
                }
            }
        }

        /** Builds what the engine needs. Call it only when [block] is null. */
        fun request(
            source: BrowserRef,
            target: BrowserRef,
            setup: TransferSetup,
            selection: Selection,
            preflight: Preflight
        ): TransferRequest {
            val chosen = setup.items.filter { it.moves }.mapTo(HashSet()) { it.category }
            val left = if (selection.extensionsFor == setup.pair) selection.leftOut else emptySet()
            val withExtensions = TransferCategory.EXTENSIONS in chosen
            val options = MigrationOptions(
                copyFirefoxAccount = TransferCategory.FIREFOX_ACCOUNT in chosen,
                includeHistory = TransferCategory.HISTORY in chosen,
                includeBookmarks = TransferCategory.BOOKMARKS in chosen,
                includeCookies = TransferCategory.COOKIES in chosen,
                includePasswords = TransferCategory.PASSWORDS in chosen,
                includeExtensions = withExtensions,
                includeOpenTabs = TransferCategory.OPEN_TABS in chosen,
                excludedExtensionIds = if (withExtensions) left else emptySet()
            )
            return TransferRequest(
                source = source,
                target = target,
                options = options,
                categories = TransferPlan.sort(chosen, source.engine, target.engine),
                extensionDecisions = if (withExtensions) decisions(preflight, left) else emptyList()
            )
        }

        private fun decisions(preflight: Preflight, left: Set<String>): List<HistoryExtensionDecision> =
            preflight.extensions?.decisions.orEmpty().map {
                HistoryExtensionDecision(
                    extensionId = it.extension.id,
                    name = it.extension.name,
                    decision = if (it.extension.id in left) LEFT_OUT else it.action.name,
                    reason = it.reason
                )
            }

        /** Decision name in History for an extension the user switched off. */
        const val LEFT_OUT = "LEFT_OUT"
    }
}
