package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.root.RootHelper
import com.omersusin.geckorium.root.ShizukuShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Privileged access as the UI sees it. [mode] is null while it is checked. */
data class AccessState(val mode: RootHelper.AccessMode? = null, val shizukuInstalled: Boolean = false) {
    val checking: Boolean get() = mode == null
    val ready: Boolean
        get() = mode == RootHelper.AccessMode.SU_ROOT || mode == RootHelper.AccessMode.SHIZUKU_ROOT
}

/**
 * One shared answer to "can we read other apps' profiles?". Screens observe
 * [state]; only [refresh] and [request] touch root or Shizuku.
 */
class AccessStore(private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(AccessState())
    val state: StateFlow<AccessState> = _state.asStateFlow()
    private var job: Job? = null

    fun refresh(force: Boolean = false) {
        if (job?.isActive == true && !force) return
        job?.cancel()
        job = scope.launch { check(force) }
    }

    /** Shows the Shizuku or root prompt, then re-checks. */
    fun request(onDenied: () -> Unit = {}) {
        if (ShizukuShell.installed() && !ShizukuShell.hasPermission()) {
            ShizukuShell.requestPermission { granted ->
                scope.launch {
                    if (!granted) onDenied()
                    check(force = true)
                }
            }
        } else {
            _state.value = _state.value.copy(mode = null)
            scope.launch { if (!check(force = true).ready) onDenied() }
        }
    }

    private suspend fun check(force: Boolean): AccessState {
        if (force) RootHelper.invalidateRootCache()
        val next = withContext(Dispatchers.IO) {
            AccessState(RootHelper.accessMode(), ShizukuShell.installed())
        }
        _state.value = next
        return next
    }
}
