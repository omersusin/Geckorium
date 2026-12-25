package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.core.portable.PasswordCsv
import com.omersusin.geckorium.core.portable.SavedLogin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.OutputStream

/**
 * Passwords for a browser that takes them only from a file.
 *
 * They wait in memory and never touch the disk until the user picks a place
 * for the file. They are forgotten when the file is written, when the user
 * says so, after [KEEP_MILLIS], and of course when the app ends.
 */
class PasswordOutbox(private val scope: CoroutineScope) {

    data class Waiting(val targetPackage: String, val targetLabel: String, val count: Int)

    private val _state = MutableStateFlow<Waiting?>(null)
    val state: StateFlow<Waiting?> = _state.asStateFlow()

    private var logins: List<SavedLogin> = emptyList()
    private var timer: Job? = null

    @Synchronized
    fun put(targetPackage: String, targetLabel: String, logins: List<SavedLogin>) {
        this.logins = logins
        _state.value = Waiting(targetPackage, targetLabel, logins.size).takeIf { logins.isNotEmpty() }
        timer?.cancel()
        timer = scope.launch {
            delay(KEEP_MILLIS)
            clear()
        }
    }

    /** Writes the file that Chrome and most other browsers import. */
    fun writeTo(out: OutputStream) {
        val copy = synchronized(this) { logins }
        out.bufferedWriter().use { it.write(PasswordCsv.write(copy)) }
    }

    @Synchronized
    fun clear() {
        logins = emptyList()
        _state.value = null
        timer?.cancel()
        timer = null
    }

    private companion object {
        const val KEEP_MILLIS = 30 * 60 * 1_000L
    }
}
