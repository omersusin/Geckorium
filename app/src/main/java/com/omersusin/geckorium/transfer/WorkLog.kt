package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.SafeLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Ring buffer for redacted log lines.
 *
 * Old code copied the whole list for every new line, which is O(n²) for a long
 * transfer. Here a line costs O(1); the UI watches [version] and copies the
 * buffer only when it draws.
 */
class WorkLog(private val capacity: Int = 6_000) {
    private val lines = ArrayDeque<String>(capacity)
    private val _version = MutableStateFlow(0L)
    val version: StateFlow<Long> = _version.asStateFlow()

    fun clear() {
        synchronized(lines) { lines.clear() }
        _version.value++
    }

    fun add(raw: String): String {
        val safe = SafeLog.redactLine(raw.trim(), MAX_LINE)
        if (safe.isNotEmpty()) put(safe)
        return safe
    }

    /** A line of the diary. It is clean already, and redaction would only damage its numbers. */
    fun put(safe: String) {
        synchronized(lines) {
            if (lines.size == capacity) lines.removeFirst()
            lines.addLast(safe)
        }
        _version.value++
    }

    fun snapshot(): List<String> = synchronized(lines) { lines.toList() }

    private companion object {
        const val MAX_LINE = 600
    }
}
