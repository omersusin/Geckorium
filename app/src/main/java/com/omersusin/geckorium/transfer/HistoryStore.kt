package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.storage.HistoryRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Past transfers, newest first. The value is null until they were read once. */
class HistoryStore(private val graph: AppGraph) {
    private val _state = MutableStateFlow<List<HistoryRecord>?>(null)
    val state: StateFlow<List<HistoryRecord>?> = _state.asStateFlow()
    private var job: Job? = null

    init {
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = graph.scope.launch {
            graph.ready.await()
            load()
        }
    }

    suspend fun delete(id: Long): Boolean {
        val ok = withContext(Dispatchers.IO) { runCatching { graph.history.delete(id) }.getOrDefault(false) }
        load()
        return ok
    }

    private suspend fun load() {
        _state.value = withContext(Dispatchers.IO) {
            runCatching { graph.history.list() }.getOrDefault(emptyList())
        }
    }
}
