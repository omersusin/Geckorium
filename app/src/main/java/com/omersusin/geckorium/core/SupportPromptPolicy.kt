package com.omersusin.geckorium.core

data class SupportPromptData(
    val installFirstSeenAt: Long = 0L,
    val appLaunchCount: Int = 0,
    val successfulTransferCount: Int = 0,
    val lastShownAt: Long = 0L,
    val lastShownVersion: String = "",
    val snoozedUntil: Long = 0L,
    val dontShow: Boolean = false,
    val lastCountedTransferId: String = ""
)

/**
 * Pure policy for the post-transfer support prompt.
 *
 * Version upgrades never reset snooze or permanent dismissal. Callers only
 * increment successfulTransferCount for MigrationResult.Success and never for
 * Partial, Failure, cancellation or restore.
 */
object SupportPromptPolicy {
    const val SNOOZE_MILLIS = 30L * 24L * 60L * 60L * 1000L
    const val REQUIRED_SUCCESSES = 3
    const val REQUIRED_LAUNCHES = 2

    fun recordLaunch(data: SupportPromptData, nowMillis: Long): SupportPromptData =
        data.copy(
            installFirstSeenAt = if (data.installFirstSeenAt > 0L) {
                data.installFirstSeenAt
            } else {
                nowMillis
            },
            appLaunchCount = data.appLaunchCount + 1
        )

    fun recordSuccessfulTransfer(
        data: SupportPromptData,
        transferId: String? = null
    ): SupportPromptData {
        if (!transferId.isNullOrBlank() && data.lastCountedTransferId == transferId) {
            return data
        }
        return data.copy(
            successfulTransferCount = data.successfulTransferCount + 1,
            lastCountedTransferId = transferId?.takeIf { it.isNotBlank() }
                ?: data.lastCountedTransferId
        )
    }

    fun recordShown(
        data: SupportPromptData,
        nowMillis: Long,
        versionName: String
    ): SupportPromptData = data.copy(
        lastShownAt = nowMillis,
        lastShownVersion = versionName
    )

    fun recordSnooze(data: SupportPromptData, nowMillis: Long): SupportPromptData =
        data.copy(
            snoozedUntil = maxOf(data.snoozedUntil, nowMillis + SNOOZE_MILLIS)
        )

    fun recordDontShowAgain(data: SupportPromptData, nowMillis: Long): SupportPromptData =
        data.copy(
            dontShow = true,
            lastShownAt = if (data.lastShownAt > 0L) data.lastShownAt else nowMillis
        )

    fun shouldShow(
        data: SupportPromptData,
        nowMillis: Long,
        isSuccessResult: Boolean,
        isMigrating: Boolean,
        isRestoring: Boolean
    ): Boolean {
        if (!isSuccessResult) return false
        if (isMigrating || isRestoring) return false
        if (data.appLaunchCount < REQUIRED_LAUNCHES) return false
        if (data.successfulTransferCount < REQUIRED_SUCCESSES) return false
        if (data.dontShow) return false
        if (data.snoozedUntil > nowMillis) return false
        return true
    }
}
