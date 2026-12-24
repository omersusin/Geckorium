package com.omersusin.geckorium.core

data class ExtensionStoragePlan(
    val toImport: Map<String, Any?>,
    val existingPreserved: Int
)

/**
 * Pure import planner. When the target extension already has settings, source
 * keys that already exist in the target are preserved instead of overwritten;
 * only missing keys are imported.
 */
object ExtensionStorageMerge {

    fun plan(
        values: Map<String, Any?>,
        preserveExisting: Boolean,
        hasExistingKey: (String) -> Boolean
    ): ExtensionStoragePlan {
        val toImport = LinkedHashMap<String, Any?>()
        var preserved = 0
        for ((key, value) in values) {
            if (key.isBlank()) continue
            if (preserveExisting && hasExistingKey(key)) {
                preserved++
                continue
            }
            toImport[key] = value
        }
        return ExtensionStoragePlan(toImport, preserved)
    }
}
