package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecoveryPolicyTest {

    private fun journal(backup: String, withEnd: Boolean = false): TransferJournal.Snapshot {
        val lines = mutableListOf(
            TransferJournal.formatHeader("t", 2000L, "org.src", "org.mozilla.firefox", "GECKO"),
            TransferJournal.formatBackup(2001L, backup),
            TransferJournal.formatTargetChanged(2002L)
        )
        if (withEnd) lines.add(TransferJournal.formatEnd(2003L, 0))
        return TransferJournal.inspectText(lines.joinToString("\n") + "\n")
    }

    @Test
    fun offersPromptOnlyForRecoverableInterruptedJournalWithSafeBackup() {
        val backup = "/data/local/tmp/geckorium/backup_20261223_064421"
        val prompt = RecoveryPolicy.promptFor(journal(backup))
        assertEquals(backup, prompt?.backupPath)
        assertEquals("Firefox (org.mozilla.firefox)", prompt?.targetLabel)
        assertEquals("GECKO", prompt?.engine)
        assertEquals(2000L, prompt?.startedAt)
    }

    @Test
    fun completeUnsafeOrMissingJournalDoesNotOfferPrompt() {
        assertNull(RecoveryPolicy.promptFor(journal("/data/local/tmp/geckorium/backup_20261223_064421", withEnd = true)))
        assertNull(RecoveryPolicy.promptFor(journal("/tmp/backup_20261223_064421")))
        assertNull(RecoveryPolicy.promptFor(null))
        val unknown = TransferJournal.inspectText(
            listOf(
                TransferJournal.formatHeader("t", 2000L, "a", "not a valid package!", "GECKO"),
                TransferJournal.formatBackup(2001L, "/data/local/tmp/geckorium/backup_20261223_064421")
            ).joinToString("\n") + "\n"
        )
        assertEquals("UNKNOWN", RecoveryPolicy.promptFor(unknown)?.targetLabel)
    }
}
