package com.omersusin.geckorium.core.storage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * In-memory settings snapshot loaded on Dispatchers.IO. UI reads never touch
 * SQLite on the main thread; writes update memory first and persist on an
 * application-lifetime IO scope so an Activity recreation cannot cancel a save.
 */
class SettingsCache(private val repository: SettingsRepository) {
    private val values = ConcurrentHashMap<String, Any>()
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun load() {
        for (spec in SettingsSchema.all) {
            val value = runCatching { repository.get(spec) }.getOrNull() ?: continue
            values[spec.key] = value
        }
    }

    @Suppress("UNCHECKED_CAST")
    fun <T> get(spec: SettingSpec<T>): T =
        (values[spec.key] as? T) ?: spec.defaultValue

    fun <T> put(spec: SettingSpec<T>, value: T) {
        val normalized = spec.normalize(value) ?: return
        if (normalized == null) return
        values[spec.key] = normalized as Any
        writeScope.launch {
            runCatching { repository.put(spec, normalized) }
        }
    }
}
