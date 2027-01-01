package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.CategoryTally
import com.omersusin.geckorium.core.InstalledBrowser
import com.omersusin.geckorium.core.MigrationOptions
import com.omersusin.geckorium.core.TransferPlan
import com.omersusin.geckorium.core.capability.EngineKind
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.HistoryExtensionDecision
import com.omersusin.geckorium.model.MigrationResult

/** Icon-free identity of a browser. Safe to keep in long-lived state. */
data class BrowserRef(
    val packageName: String,
    val label: String,
    val engine: EngineKind,
    val sourceAdapterId: String? = null
)

fun InstalledBrowser.toRef() = BrowserRef(packageName, label, engine, sourceAdapterId)

data class TransferRequest(
    val source: BrowserRef,
    val target: BrowserRef,
    val options: MigrationOptions,
    /** What was decided for every extension before the start, for History. */
    val extensionDecisions: List<HistoryExtensionDecision> = emptyList(),
    /** What the source had before the start. Only for the screen, never saved. */
    val counts: Map<TransferCategory, Long> = emptyMap()
) {
    /** The source is a file with passwords, see [PasswordFiles]. */
    val fromFile: Boolean get() = source.packageName == PasswordFiles.SOURCE

    /** The source is another device, see [ReceiveStore]. */
    val fromDevice: Boolean get() = source.packageName == ReceiveStore.SOURCE

    /** What the user switched on, in the order in which it moves. */
    val categories: List<TransferCategory> = TransferPlan.sort(options.categories)
}

enum class Outcome { COMPLETE, PARTIAL, FAILED, CANCELLED }

/**
 * The only long-running work the app can do. There is one state, so a transfer
 * and a restore can never run together.
 */
sealed interface WorkState {

    data object Idle : WorkState

    /** Something is writing to a browser profile right now. */
    sealed interface Active : WorkState {
        val startedAt: Long
        val percent: Int
        val line: String
    }

    data class Transferring(
        val request: TransferRequest,
        override val startedAt: Long,
        val phase: Int = 0,
        val phaseName: String = "",
        override val line: String = "",
        override val percent: Int = 0,
        val tallies: List<CategoryTally> = emptyList(),
        val cancelling: Boolean = false
    ) : Active

    data class Transferred(
        val request: TransferRequest,
        val startedAt: Long,
        val finishedAt: Long,
        val outcome: Outcome,
        val result: MigrationResult,
        val tallies: List<CategoryTally>,
        val backupPath: String,
        val historyId: Long
    ) : WorkState {
        val duration: Long get() = (finishedAt - startedAt).coerceAtLeast(0)
    }

    data class Restoring(
        val backupPath: String,
        val targetPackage: String,
        val targetLabel: String,
        override val startedAt: Long,
        override val line: String = "",
        override val percent: Int = -1
    ) : Active

    data class Restored(
        val backupPath: String,
        val targetPackage: String,
        val targetLabel: String,
        val finishedAt: Long,
        val ok: Boolean
    ) : WorkState
}
