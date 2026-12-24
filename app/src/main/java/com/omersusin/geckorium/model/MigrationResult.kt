package com.omersusin.geckorium.model

sealed class MigrationResult {

    data class Success(
        val summary: String,
        val warnings: List<String> = emptyList(),
        val logPath: String = ""
    ) : MigrationResult()

    data class Partial(
        val message: String,
        val successItems: List<String>,
        val failedItems: List<String>,
        val warnings: List<String> = emptyList(),
        val logPath: String = ""
    ) : MigrationResult()

    data class Failure(
        val error: String,
        val technicalDetail: String = "",
        val logPath: String = "",
        /** What the failure left behind. Drives the wording and the next step. */
        val aftermath: Aftermath = Aftermath.UNKNOWN
    ) : MigrationResult()

    /** State of the target browser after a transfer that did not finish. */
    enum class Aftermath {
        /** The target was never written to. */
        UNTOUCHED,

        /** The target was changed and then restored from its backup. */
        ROLLED_BACK,

        /** The restore did not finish. The user must restore by hand. */
        ROLLBACK_INCOMPLETE,

        /** The user cancelled; the target is as it was before. */
        CANCELLED,

        /** The user cancelled and the restore did not finish. */
        CANCELLED_INCOMPLETE,

        UNKNOWN;

        val needsRestore: Boolean
            get() = this == ROLLBACK_INCOMPLETE || this == CANCELLED_INCOMPLETE
        val isCancelled: Boolean
            get() = this == CANCELLED || this == CANCELLED_INCOMPLETE
    }

    data class Progress(
        val phase: Int,
        val phaseName: String,
        val detail: String,
        val progressPercent: Int
    ) : MigrationResult()
}
