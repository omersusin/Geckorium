package com.omersusin.geckorium.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceCleanupPolicyTest {

    @Test
    fun clearCommandTargetsOnlyGeckoriumWorkspaceAndNeverLegacyOrBackups() {
        val command = WorkspaceCleanupPolicy.clearCommand()

        assertTrue(command.contains("/data/local/tmp/geckorium"))
        assertFalse(command.contains("browser_relay"))
        assertFalse(command.contains("backup_"))
        assertTrue(command.contains("migration.log"))
        assertTrue(command.contains("extension_report_"))
    }

    @Test
    fun theTraceOfAKilledTransferSurvives() {
        assertTrue(WorkspaceCleanupPolicy.clearCommand().contains("grep -q '^END' journal.tsv; then rm -f journal.tsv"))
        assertFalse(WorkspaceCleanupPolicy.isTempTarget("/data/local/tmp/geckorium/journal.tsv"))
    }

    @Test
    fun legacyWorkspaceBackupsAreAlwaysPreserved() {
        val geckoriumBackup = "/data/local/tmp/geckorium/backup_20261224_183815"
        val legacyBackup = "/data/local/tmp/browser_relay/backup_20261223_120000"
        val legacyLog = "/data/local/tmp/browser_relay/migration.log"

        assertTrue(WorkspaceCleanupPolicy.isPreservedBackupPath(geckoriumBackup))
        assertTrue(WorkspaceCleanupPolicy.isPreservedBackupPath(legacyBackup))
        assertFalse(WorkspaceCleanupPolicy.isTempTarget(geckoriumBackup))
        assertFalse(WorkspaceCleanupPolicy.isTempTarget(legacyBackup))
        assertTrue(WorkspaceCleanupPolicy.isLegacyWorkspacePath(legacyBackup))
        assertTrue(WorkspaceCleanupPolicy.isLegacyWorkspacePath(legacyLog))
        assertFalse(WorkspaceCleanupPolicy.isTempTarget(legacyLog))
        assertTrue(WorkspaceCleanupPolicy.isTempTarget("/data/local/tmp/geckorium/migration.log"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun refusesToCleanAnyOtherWorkspace() {
        WorkspaceCleanupPolicy.clearCommand(WorkspaceCleanupPolicy.LEGACY_WORK_DIR)
    }
}
