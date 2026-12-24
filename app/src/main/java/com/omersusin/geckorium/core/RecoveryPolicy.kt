package com.omersusin.geckorium.core

/**
 * Decides whether an interrupted-transfer recovery sheet should be offered.
 * Only an interrupted/corrupt journal carrying a verified safe backup path
 * from the transfer workspace qualifies.
 */
internal object RecoveryPolicy {

    data class Prompt(
        val backupPath: String,
        val targetLabel: String,
        val engine: String,
        val startedAt: Long
    )

    fun promptFor(snapshot: TransferJournal.Snapshot?): Prompt? {
        if (snapshot == null || !snapshot.needsRecovery) return null
        val backup = snapshot.rollbackBackupPath ?: return null
        val catalog = BrowserCatalog.catalogEntry(snapshot.targetPackage)
        val targetLabel = when {
            catalog != null -> "${catalog.label} (${catalog.packageName})"
            PackageValidator.isValid(snapshot.targetPackage) -> snapshot.targetPackage
            else -> "UNKNOWN"
        }
        return Prompt(
            backupPath = backup,
            targetLabel = targetLabel,
            engine = DiagnosticSummary.safeEngine(snapshot.engine),
            startedAt = snapshot.startedAt
        )
    }
}
