package com.omersusin.geckorium.core

/**
 * Machine-readable event protocol shared by the migration scripts and the
 * Android client.
 *
 * Stdout of a script carries only lines shaped as
 * `EV<TAB>seq<TAB>phase<TAB>code<TAB>itemType<TAB>itemId<TAB>status<TAB>bytes`.
 * Human-readable log lines stay on stderr and in the root-private log file.
 * Exit codes describe the final outcome deterministically.
 */
object ScriptProtocol {

    const val PREFIX = "EV"
    const val FIELD_COUNT = 8

    const val EXIT_COMPLETE = 0
    const val EXIT_PARTIAL = 10
    const val EXIT_VALIDATION_FAILED = 20
    const val EXIT_FAILED_ROLLED_BACK = 21
    const val EXIT_FAILED_ROLLBACK_INCOMPLETE = 22
    const val EXIT_CANCELLED_ROLLED_BACK = 30
    const val EXIT_CANCELLED_ROLLBACK_INCOMPLETE = 31

    enum class ExitState {
        COMPLETE,
        PARTIAL,
        VALIDATION_FAILED,
        FAILED_ROLLED_BACK,
        FAILED_ROLLBACK_INCOMPLETE,
        CANCELLED_ROLLED_BACK,
        CANCELLED_ROLLBACK_INCOMPLETE,
        UNKNOWN
    }

    data class Event(
        val seq: Int,
        val phase: Int,
        val code: String,
        val itemType: String,
        val itemId: String,
        val status: String,
        val bytes: Long
    )

    /** Map an exit code to the outcome it represents. */
    fun exitState(code: Int): ExitState = when (code) {
        EXIT_COMPLETE -> ExitState.COMPLETE
        EXIT_PARTIAL -> ExitState.PARTIAL
        EXIT_VALIDATION_FAILED -> ExitState.VALIDATION_FAILED
        EXIT_FAILED_ROLLED_BACK -> ExitState.FAILED_ROLLED_BACK
        EXIT_FAILED_ROLLBACK_INCOMPLETE -> ExitState.FAILED_ROLLBACK_INCOMPLETE
        EXIT_CANCELLED_ROLLED_BACK -> ExitState.CANCELLED_ROLLED_BACK
        EXIT_CANCELLED_ROLLBACK_INCOMPLETE -> ExitState.CANCELLED_ROLLBACK_INCOMPLETE
        else -> ExitState.UNKNOWN
    }

    /** True when a failed/cancelled run left the target restored from backup. */
    fun rolledBackCleanly(code: Int): Boolean = when (code) {
        EXIT_COMPLETE, EXIT_PARTIAL, EXIT_VALIDATION_FAILED -> true
        EXIT_FAILED_ROLLED_BACK, EXIT_CANCELLED_ROLLED_BACK -> true
        else -> false
    }

    fun isSuccess(code: Int): Boolean =
        code == EXIT_COMPLETE || code == EXIT_PARTIAL

    fun isTerminalFailure(code: Int): Boolean = when (code) {
        EXIT_VALIDATION_FAILED,
        EXIT_FAILED_ROLLED_BACK,
        EXIT_FAILED_ROLLBACK_INCOMPLETE,
        EXIT_CANCELLED_ROLLED_BACK,
        EXIT_CANCELLED_ROLLBACK_INCOMPLETE -> true
        else -> false
    }

    /** Format one event for stdout. Rejects fields that would corrupt TSV. */
    fun format(event: Event): String {
        require(event.seq >= 0) { "negative seq" }
        require(event.phase >= 0) { "negative phase" }
        require(event.bytes >= 0) { "negative bytes" }
        require(safeField(event.code)) { "invalid code" }
        require(safeField(event.itemType)) { "invalid itemType" }
        require(safeField(event.itemId)) { "invalid itemId" }
        require(safeField(event.status)) { "invalid status" }
        return listOf(
            PREFIX,
            event.seq.toString(),
            event.phase.toString(),
            event.code,
            event.itemType,
            event.itemId,
            event.status,
            event.bytes.toString()
        ).joinToString("\t")
    }

    /**
     * Parse one stdout line. Returns null for human log lines or malformed
     * protocol lines so logs can never be mistaken for events.
     */
    fun parse(line: String): Event? {
        val raw = line.trimEnd('\r', '\n')
        if (!raw.startsWith("$PREFIX\t")) return null
        val parts = raw.split('\t')
        if (parts.size != FIELD_COUNT) return null
        val seq = parts[1].toIntOrNull() ?: return null
        val phase = parts[2].toIntOrNull() ?: return null
        val bytes = parts[7].toLongOrNull() ?: return null
        if (seq < 0 || phase < 0 || bytes < 0) return null
        if (!safeField(parts[3]) || !safeField(parts[4]) ||
            !safeField(parts[5]) || !safeField(parts[6])
        ) {
            return null
        }
        return Event(
            seq = seq,
            phase = phase,
            code = parts[3],
            itemType = parts[4],
            itemId = parts[5],
            status = parts[6],
            bytes = bytes
        )
    }

    fun parseAll(lines: Iterable<String>): List<Event> =
        lines.mapNotNull { parse(it) }

    /** Strict field validation: single token, visible ASCII, no controls. */
    private fun safeField(value: String): Boolean {
        if (value.isEmpty() || value.length > 256) return false
        return value.all { c -> c.code in 0x20..0x7E }
    }
}
