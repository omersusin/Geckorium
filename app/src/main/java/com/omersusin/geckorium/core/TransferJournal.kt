package com.omersusin.geckorium.core

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Append-only transaction journal written beside each transfer.
 *
 * The shell scripts append structured events and lifecycle markers while they
 * run. If the process dies before the END line, the next app start can detect
 * the interrupted transfer, restore the recorded backup through the normal
 * verified rollback path, and archive the journal for audit without deleting
 * its original contents.
 */
object TransferJournal {

    const val FILE_NAME = "journal.tsv"
    const val HEADER = "GECKORIUM_JOURNAL_V1"

    /** Legacy Trestle journals are read so interrupted old runs remain inspectable. */
    val LEGACY_HEADERS = setOf("TRESTLE_JOURNAL_V1")

    enum class State {
        NONE,
        COMPLETE,
        INTERRUPTED,
        CORRUPT
    }

    data class Snapshot(
        val state: State,
        val transferId: String = "",
        val startedAt: Long = 0L,
        val sourcePackage: String = "",
        val targetPackage: String = "",
        val engine: String = "",
        val backupPath: String = "",
        val targetChanged: Boolean = false,
        val exitCode: Int? = null,
        val events: List<ScriptProtocol.Event> = emptyList(),
        val malformedLines: Int = 0
    ) {
        val needsRecovery: Boolean
            get() = state == State.INTERRUPTED || state == State.CORRUPT
        val rollbackBackupPath: String?
            get() = backupPath.takeIf {
                needsRecovery && it.isNotBlank() && isSafeBackupPath(it)
            }
    }

    internal fun isSafeBackupPath(path: String): Boolean =
        Regex(
            """^/data/local/tmp/(?:geckorium|browser_relay)/backup_\d{8}_\d{6}(_safety)?$"""
        ).matches(path)

    fun formatHeader(
        transferId: String,
        startedAt: Long,
        sourcePackage: String,
        targetPackage: String,
        engine: String
    ): String = listOf(
        HEADER,
        transferId,
        startedAt.toString(),
        sourcePackage,
        targetPackage,
        engine
    ).joinToString("\t")

    fun formatEvent(event: ScriptProtocol.Event, epochSeconds: Long): String =
        buildString {
            append("EV\t")
            append(epochSeconds)
            append('\t')
            append(ScriptProtocol.format(event))
        }

    fun formatBackup(epochSeconds: Long, path: String): String =
        "BACKUP\t$epochSeconds\t$path"

    fun formatTargetChanged(epochSeconds: Long): String =
        "STATE\t$epochSeconds\tTARGET_CHANGED"

    fun formatEnd(epochSeconds: Long, exitCode: Int): String =
        "END\t$epochSeconds\t$exitCode"

    /** Append one raw journal line, keeping the file root-private. */
    fun append(file: File, line: String) {
        file.parentFile?.mkdirs()
        file.appendText(line.replace("\r", "").replace("\n", "") + "\n")
        runCatching { file.setReadable(false, false) }
        runCatching { file.setReadable(true, true) }
        runCatching { file.setWritable(false, false) }
        runCatching { file.setWritable(true, true) }
    }

    fun inspect(file: File): Snapshot {
        if (!file.isFile) return Snapshot(State.NONE)
        val text = try { file.readText() } catch (_: Exception) {
            return Snapshot(State.CORRUPT)
        }
        return inspectText(text)
    }

    fun inspectText(text: String): Snapshot {
        val lines = text.split('\n').map { it.trimEnd('\r') }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return Snapshot(State.CORRUPT)
        val header = lines.first().split('\t')
        if (header.size != 6 ||
            (header[0] != HEADER && header[0] !in LEGACY_HEADERS)
        ) {
            return Snapshot(State.CORRUPT, malformedLines = lines.size)
        }
        val startedAt = header[2].toLongOrNull()
            ?: return Snapshot(State.CORRUPT, malformedLines = lines.size)

        var state = State.INTERRUPTED
        var exitCode: Int? = null
        var backupPath = ""
        var targetChanged = false
        var malformed = 0
        val events = mutableListOf<ScriptProtocol.Event>()

        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            when (parts.firstOrNull()) {
                "EV" -> {
                    if (parts.size < 3) {
                        malformed++
                        continue
                    }
                    val parsed = ScriptProtocol.parse(parts.drop(2).joinToString("\t"))
                    if (parsed == null) {
                        malformed++
                    } else {
                        events.add(parsed)
                    }
                }
                "BACKUP" -> {
                    if (parts.size >= 3) backupPath = parts[2]
                    else malformed++
                }
                "STATE" -> {
                    if (parts.size >= 3 && parts[2] == "TARGET_CHANGED") {
                        targetChanged = true
                    } else {
                        malformed++
                    }
                }
                "END" -> {
                    val parsed = parts.getOrNull(2)?.toIntOrNull()
                    if (parsed == null || state == State.COMPLETE) {
                        malformed++
                    } else {
                        state = State.COMPLETE
                        exitCode = parsed
                    }
                }
                else -> malformed++
            }
        }

        if (malformed > 0 && state != State.COMPLETE) state = State.CORRUPT
        return Snapshot(
            state = state,
            transferId = header[1],
            startedAt = startedAt,
            sourcePackage = header[3],
            targetPackage = header[4],
            engine = header[5],
            backupPath = backupPath,
            targetChanged = targetChanged,
            exitCode = exitCode,
            events = events,
            malformedLines = malformed
        )
    }

    /**
     * Preserve the interrupted journal under a timestamped name. The next
     * transfer starts a fresh append-only journal.
     */
    fun archiveInterrupted(file: File, nowMillis: Long): File? {
        if (!file.isFile) return null
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(nowMillis))
        var dest = File(file.parentFile, "journal_interrupted_${stamp}.tsv")
        var suffix = 1
        while (dest.exists()) {
            dest = File(file.parentFile, "journal_interrupted_${stamp}_${suffix++}.tsv")
        }
        return if (file.renameTo(dest)) dest else null
    }
}
