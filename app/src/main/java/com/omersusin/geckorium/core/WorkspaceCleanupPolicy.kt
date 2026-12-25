package com.omersusin.geckorium.core

/**
 * What "Clear log and temporary files" may delete. The list names files, so
 * backups and the folder of the old app can never be part of it.
 */
object WorkspaceCleanupPolicy {

    const val GECKORIUM_WORK_DIR = "/data/local/tmp/geckorium"
    const val LEGACY_WORK_DIR = "/data/local/tmp/browser_relay"

    private val FILES = listOf(
        "migration.log",
        "cancel_requested",
        ".protocol_error",
        "scripts",
        // Written by earlier versions.
        "gecko_merge_pending.tsv",
        "extension_selection.tsv"
    )

    private val PREFIXES = listOf(
        "journal_interrupted_",
        ".manifest_payload.",
        ".manifest_hashes.",
        ".verify_payload.",
        ".verify_hashes.",
        // Written by earlier versions.
        "open_tabs_",
        "extension_report_",
        "extension_bridge_",
        "extension_data_",
        "prechange_"
    )

    fun isPreservedBackupPath(path: String): Boolean =
        path.startsWith("$GECKORIUM_WORK_DIR/backup_") || path.startsWith("$LEGACY_WORK_DIR/backup_")

    fun isLegacyWorkspacePath(path: String): Boolean =
        path == LEGACY_WORK_DIR || path.startsWith("$LEGACY_WORK_DIR/")

    fun isTempTarget(path: String): Boolean {
        if (isLegacyWorkspacePath(path) || isPreservedBackupPath(path)) return false
        if (!path.startsWith("$GECKORIUM_WORK_DIR/")) return false
        val name = path.removePrefix("$GECKORIUM_WORK_DIR/")
        return name in FILES || PREFIXES.any { name.startsWith(it) }
    }

    /**
     * The journal of a finished transfer goes too. One without an END line is
     * the only trace of a transfer that was killed, and recovery needs it.
     */
    fun clearCommand(workDir: String = GECKORIUM_WORK_DIR): String {
        require(workDir == GECKORIUM_WORK_DIR) { "Cleanup is limited to Geckorium's own workspace" }
        val journal = TransferJournal.FILE_NAME
        val names = FILES.joinToString(" ") + " " + PREFIXES.joinToString(" ") { "$it*" }
        return "cd ${BrowserPaths.q(workDir)} 2>/dev/null || { echo $CLEARED; exit 0; }; " +
            "rm -rf -- $names; " +
            "if [ -f $journal ] && grep -q '^END' $journal; then rm -f $journal; fi; " +
            "echo $CLEARED"
    }

    const val CLEARED = "__CLEAR_OK__"
}
