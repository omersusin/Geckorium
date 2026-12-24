package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionStorageMergeTest {

    @Test
    fun existingTargetKeysArePreservedAndOnlyMissingKeysAreImported() {
        val existing = setOf("filter-lists", "whitelist")
        val plan = ExtensionStorageMerge.plan(
            values = linkedMapOf(
                "filter-lists" to "source filters",
                "whitelist" to "source whitelist",
                "new-option" to true,
                " " to "ignored"
            ),
            preserveExisting = true
        ) { key -> key in existing }

        assertEquals(2, plan.existingPreserved)
        assertEquals(mapOf("new-option" to true), plan.toImport)
        assertFalse(plan.toImport.containsKey("filter-lists"))
        assertFalse(plan.toImport.containsKey("whitelist"))
        assertTrue(plan.toImport.containsKey("new-option"))
    }

    @Test
    fun noExistingKeysImportsAllSourceKeys() {
        val plan = ExtensionStorageMerge.plan(
            values = mapOf("a" to 1, "b" to "two"),
            preserveExisting = true
        ) { false }

        assertEquals(0, plan.existingPreserved)
        assertEquals(mapOf("a" to 1, "b" to "two"), plan.toImport)
    }

    @Test
    fun preserveExistingFalseAllowsExplicitOverwrite() {
        val plan = ExtensionStorageMerge.plan(
            values = mapOf("a" to "source"),
            preserveExisting = false
        ) { true }

        assertEquals(0, plan.existingPreserved)
        assertEquals(mapOf("a" to "source"), plan.toImport)
    }
}
