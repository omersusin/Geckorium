package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TransferJournalTest {

    @Test
    fun inspectsCompleteJournalWithEventsBackupAndTargetState() {
        val event = ScriptProtocol.Event(1, 0, "START", "TRANSFER", "src", "RUNNING", 0)
        val text = listOf(
            TransferJournal.formatHeader(
                "transfer_20261223_064420_1", 1000L, "org.src", "org.dst", "GECKO"
            ),
            TransferJournal.formatEvent(event, 1001L),
            TransferJournal.formatBackup(
                1002L, "/data/local/tmp/geckorium/backup_20261223_064420"
            ),
            TransferJournal.formatTargetChanged(1003L),
            TransferJournal.formatEnd(1004L, 0)
        ).joinToString("\n") + "\n"

        val snapshot = TransferJournal.inspectText(text)
        assertEquals(TransferJournal.State.COMPLETE, snapshot.state)
        assertEquals("transfer_20261223_064420_1", snapshot.transferId)
        assertEquals(1000L, snapshot.startedAt)
        assertEquals("org.src", snapshot.sourcePackage)
        assertEquals("org.dst", snapshot.targetPackage)
        assertEquals("GECKO", snapshot.engine)
        assertEquals("/data/local/tmp/geckorium/backup_20261223_064420", snapshot.backupPath)
        assertTrue(snapshot.targetChanged)
        assertEquals(0, snapshot.exitCode)
        assertEquals(1, snapshot.events.size)
        assertEquals(event, snapshot.events[0])
        assertEquals(0, snapshot.malformedLines)
        assertFalse(snapshot.needsRecovery)
        assertNull(snapshot.rollbackBackupPath)
    }

    @Test
    fun missingEndIsInterruptedAndExposesSafeRollbackPath() {
        val backup = "/data/local/tmp/geckorium/backup_20261223_064421"
        val text = listOf(
            TransferJournal.formatHeader("transfer_x", 2000L, "org.src", "org.dst", "CHROMIUM"),
            TransferJournal.formatBackup(2001L, backup),
            TransferJournal.formatTargetChanged(2002L)
        ).joinToString("\n") + "\n"
        val snapshot = TransferJournal.inspectText(text)
        assertEquals(TransferJournal.State.INTERRUPTED, snapshot.state)
        assertTrue(snapshot.needsRecovery)
        assertTrue(snapshot.targetChanged)
        assertEquals(backup, snapshot.rollbackBackupPath)
        assertNull(snapshot.exitCode)
    }

    @Test
    fun unsafeBackupPathIsNotOfferedForRollback() {
        for (bad in listOf(
            "/data/local/tmp/geckorium/backup_../../etc",
            "/data/local/tmp/geckorium/backup_20261223_064421;rm",
            "/data/user/0/org.example/files",
            ""
        )) {
            val text = TransferJournal.formatHeader("t", 1L, "a", "b", "GECKO") + "\n" +
                TransferJournal.formatBackup(2L, bad) + "\n" +
                TransferJournal.formatTargetChanged(3L) + "\n"
            val snapshot = TransferJournal.inspectText(text)
            assertEquals(TransferJournal.State.INTERRUPTED, snapshot.state)
            assertNull("unsafe path was offered: $bad", snapshot.rollbackBackupPath)
        }
        assertTrue(
            TransferJournal.isSafeBackupPath(
                "/data/local/tmp/geckorium/backup_20261223_064421_safety"
            )
        )
        assertFalse(TransferJournal.isSafeBackupPath("/tmp/backup_20261223_064421"))
    }

    @Test
    fun acceptsLegacyTrestleJournalHeaderAndBackupPath() {
        val legacyPath = "/data/local/tmp/browser_relay/backup_20261223_064421"
        val text = listOf(
            "TRESTLE_JOURNAL_V1\tt\t1\ta\tb\tGECKO",
            "BACKUP\t2\t$legacyPath",
            "STATE\t3\tTARGET_CHANGED",
            "END\t4\t0"
        ).joinToString("\n") + "\n"
        val snapshot = TransferJournal.inspectText(text)
        assertEquals(TransferJournal.State.COMPLETE, snapshot.state)
        assertEquals(legacyPath, snapshot.backupPath)
        assertTrue(TransferJournal.isSafeBackupPath("$legacyPath" + "_safety"))
        assertTrue(
            TransferJournal.isSafeBackupPath("/data/local/tmp/geckorium/backup_20261223_064421")
        )
    }

    @Test
    fun emptyOrMalformedHeaderIsCorrupt() {
        assertEquals(TransferJournal.State.CORRUPT, TransferJournal.inspectText("").state)
        assertEquals(
            TransferJournal.State.CORRUPT,
            TransferJournal.inspectText("not a journal\n").state
        )
        assertEquals(
            TransferJournal.State.CORRUPT,
            TransferJournal.inspectText("GECKORIUM_JOURNAL_V1\tt\tx\ta\tb\tGECKO\n").state
        )
        assertFalse(TransferJournal.inspect(File("/nonexistent/journal.tsv")).needsRecovery)
        assertEquals(
            TransferJournal.State.NONE,
            TransferJournal.inspect(File("/nonexistent/journal.tsv")).state
        )
    }

    @Test
    fun archivesInterruptedJournalWithoutOverwritingEarlierArchive() {
        val dir = Files.createTempDirectory("geckorium-journal-test").toFile()
        try {
            val journal = File(dir, TransferJournal.FILE_NAME)
            journal.writeText("GECKORIUM_JOURNAL_V1\tt\t1\ta\tb\tGECKO\n")
            val first = TransferJournal.archiveInterrupted(journal, 1_798_000_000_000L)
            assertNotNull(first)
            assertTrue(journal.exists().not())
            assertTrue(first!!.isFile)
            assertTrue(first.readText().contains("GECKORIUM_JOURNAL_V1"))

            journal.writeText("GECKORIUM_JOURNAL_V1\tt2\t2\ta\tb\tGECKO\n")
            val second = TransferJournal.archiveInterrupted(journal, 1_798_000_000_000L)
            assertNotNull(second)
            assertFalse(second!!.name == first.name)
            assertTrue(second.readText().contains("t2"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
