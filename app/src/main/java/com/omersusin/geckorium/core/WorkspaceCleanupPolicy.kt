package com.omersusin.geckorium.core

/**
 * Hard boundary for Settings cleanup. Only Geckorium's own workspace logs,
 * reports and temporary directories are eligible. Every backup_* directory in
 * Geckorium and every path under the legacy /data/local/tmp/browser_relay
 * workspace are preserved.
 */
object WorkspaceCleanupPolicy {

    const val GECKORIUM_WORK_DIR = "/data/local/tmp/geckorium"
    const val LEGACY_WORK_DIR = "/data/local/tmp/browser_relay"

    private val TEMP_EXACT_FILES = listOf(
        "migration.log",
        "journal.tsv",
        "gecko_merge_pending.tsv",
        "extension_selection.tsv",
        "cancel_requested",
        ".protocol_error"
    )

    private val TEMP_PREFIXES = listOf(
        "journal_interrupted_",
        ".manifest_payload.",
        "open_tabs_",
        "extension_report_",
        "extension_bridge_",
        "extension_data_"
    )

    private val TEMP_DIRS = listOf("prechange_", "scripts")

    fun isPreservedBackupPath(path: String): Boolean =
        path.startsWith("$GECKORIUM_WORK_DIR/backup_") ||
            path.startsWith("$LEGACY_WORK_DIR/backup_")

    fun isLegacyWorkspacePath(path: String): Boolean =
        path == LEGACY_WORK_DIR || path.startsWith("$LEGACY_WORK_DIR/")

    fun isTempTarget(path: String): Boolean {
        if (isLegacyWorkspacePath(path) || isPreservedBackupPath(path)) return false
        if (!path.startsWith("$GECKORIUM_WORK_DIR/")) return false
        val name = path.substringAfterLast('/')
        if (name in TEMP_EXACT_FILES) return true
        if (TEMP_PREFIXES.any { name.startsWith(it) }) return true
        return TEMP_DIRS.any { name == it.trimEnd('_') || name.startsWith(it) }
    }

    /**
     * Shell command used by DataMover.clearLogsAndTemp. Refuses any workspace
     * other than Geckorium's own directory and never globs backup_* entries.
     */
    fun clearCommand(workDir: String = GECKORIUM_WORK_DIR): String {
        require(workDir == GECKORIUM_WORK_DIR) {
            "Cleanup is limited to Geckorium's own workspace"
        }
        val d = BrowserPaths.q(workDir)
        return buildString {
            append("d=$d; ")
            append("[ -d \"\$d\" ] || { echo __CLEAR_OK__; exit 0; }; ")
            append("for f in \"\$d\"/migration.log \"\$d\"/journal.tsv ")
            append("\"\$d\"/journal_interrupted_*.tsv \"\$d\"/gecko_merge_pending.tsv ")
            append("\"\$d\"/extension_selection.tsv \"\$d\"/cancel_requested ")
            append("\"\$d\"/.protocol_error \"\$d\"/.manifest_payload.* ")
            append("\"\$d\"/open_tabs_*.txt \"\$d\"/extension_report_* ")
            append("\"\$d\"/extension_bridge_* \"\$d\"/extension_data_*.tar.gz; do ")
            append("[ -e \"\$f\" ] && rm -rf \"\$f\" 2>/dev/null || true; done; ")
            append("for dir in \"\$d\"/prechange_* \"\$d\"/scripts; do ")
            append("[ -e \"\$dir\" ] && rm -rf \"\$dir\" 2>/dev/null || true; done; ")
            append("echo __CLEAR_OK__")
        }
    }
}
