package com.omersusin.geckorium.transfer

import com.omersusin.geckorium.AppGraph
import com.omersusin.geckorium.core.capability.TransferCategory
import com.omersusin.geckorium.core.storage.SettingsSchema
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The switches of the Transfer screen. Categories are remembered between
 * launches. Passwords are not: they need a fresh "yes" for every pair.
 */
class SelectionStore(private val graph: AppGraph) {
    private val _state = MutableStateFlow(Selection())
    val state: StateFlow<Selection> = _state.asStateFlow()

    init {
        graph.scope.launch {
            graph.ready.await()
            _state.update { it.copy(off = decode(graph.settings.get(SettingsSchema.CATEGORIES_OFF))) }
        }
    }

    fun set(category: TransferCategory, on: Boolean) {
        require(category != TransferCategory.PASSWORDS) { "Use allowPasswords" }
        save { if (on) it - category else it + category }
    }

    fun allowPasswords(pair: String) = _state.update { it.copy(passwordsFor = pair) }

    fun forbidPasswords() = _state.update { it.copy(passwordsFor = "") }

    /** [all] are the ids of every extension that could move for this pair. */
    fun setExtensions(pair: String, all: Set<String>, chosen: Set<String>) {
        _state.update { it.copy(extensionsFor = pair, leftOut = if (chosen.isEmpty()) emptySet() else all - chosen) }
        save {
            if (chosen.isEmpty()) it + TransferCategory.EXTENSIONS else it - TransferCategory.EXTENSIONS
        }
    }

    /** Ids that will move, taking the category switch into account. */
    fun chosenExtensions(pair: String, all: Set<String>): Set<String> {
        val now = _state.value
        if (TransferCategory.EXTENSIONS in now.off) return emptySet()
        return if (now.extensionsFor == pair) all - now.leftOut else all
    }

    private fun save(change: (Set<TransferCategory>) -> Set<TransferCategory>) {
        _state.update { it.copy(off = change(it.off)) }
        graph.settings.put(SettingsSchema.CATEGORIES_OFF, encode(_state.value.off))
    }

    internal companion object {
        fun encode(off: Set<TransferCategory>): String = off.sorted().joinToString(",") { it.name }

        /** Unknown names come from another version and are ignored. */
        fun decode(raw: String): Set<TransferCategory> = raw.split(',').mapNotNullTo(LinkedHashSet()) { name ->
            TransferCategory.entries.firstOrNull { it.name == name.trim() && it != TransferCategory.PASSWORDS }
        }
    }
}
