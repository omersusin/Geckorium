package com.omersusin.geckorium.core.storage

import com.omersusin.geckorium.core.capability.EngineKind

enum class HistoryStatus {
    COMPLETE,
    PARTIAL,
    FAILED,
    CANCELLED,
    UNKNOWN;

    companion object {
        fun fromStored(raw: String?): HistoryStatus =
            entries.firstOrNull { it.name == raw } ?: UNKNOWN
    }
}

enum class TransferMode {
    SAME_ENGINE,
    CROSS_ENGINE,
    WEBVIEW_SOURCE,
    UNKNOWN;

    companion object {
        fun forEngines(source: EngineKind, target: EngineKind): TransferMode = when {
            source == EngineKind.WEBVIEW -> WEBVIEW_SOURCE
            source == EngineKind.GECKO && target == EngineKind.GECKO -> SAME_ENGINE
            source == EngineKind.CHROMIUM && target == EngineKind.CHROMIUM -> SAME_ENGINE
            source != EngineKind.UNKNOWN && target != EngineKind.UNKNOWN -> CROSS_ENGINE
            else -> UNKNOWN
        }
    }
}

/** Per-extension outcome kept so a history row explains what was skipped. */
data class HistoryExtensionDecision(
    val extensionId: String,
    val name: String = "",
    val decision: String,
    val reason: String = ""
)

/** Final counters of one category. -1 means the engine reported no number. */
data class HistoryTally(
    val category: String,
    val state: String,
    val moved: Long = -1,
    val skipped: Long = -1,
    /** Items that the target already had. -1 in rows of older versions. */
    val there: Long = -1
)

data class HistoryRecord(
    val id: Long = 0,
    val createdAt: Long,
    val sourcePackage: String = "",
    val sourceLabel: String = "",
    val sourceEngine: String = EngineKind.UNKNOWN.name,
    val targetPackage: String = "",
    val targetLabel: String = "",
    val targetEngine: String = EngineKind.UNKNOWN.name,
    val route: String = "UNKNOWN",
    val mode: String = TransferMode.UNKNOWN.name,
    val selectedCategories: List<String> = emptyList(),
    val extensionDecisions: List<HistoryExtensionDecision> = emptyList(),
    val status: HistoryStatus = HistoryStatus.UNKNOWN,
    val errorCode: String = "",
    val summary: String = "",
    val safeLog: String = "",
    val legacyStamp: String = "",
    val rawLegacy: String? = null,
    val durationMs: Long = 0,
    val backupPath: String = "",
    val tallies: List<HistoryTally> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    /** Rows imported from Trestle carry no engine or category detail. */
    val isLegacy: Boolean
        get() = rawLegacy != null || errorCode == "LEGACY" || route == "LEGACY"
}
