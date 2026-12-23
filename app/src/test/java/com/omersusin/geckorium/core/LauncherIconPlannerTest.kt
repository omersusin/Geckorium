package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LauncherIconPlannerTest {

    private fun states(vararg enabled: LauncherIcon): Map<LauncherIcon, Boolean> =
        LauncherIcon.values().associateWith { it in enabled }

    @Test
    fun blankUnknownAndCaseVariantsNormalizeSafely() {
        assertEquals(LauncherIcon.MONOGRAM, LauncherIcon.normalize(null))
        assertEquals(LauncherIcon.MONOGRAM, LauncherIcon.normalize(""))
        assertEquals(LauncherIcon.MONOGRAM, LauncherIcon.normalize("unknown"))
        assertNull(LauncherIcon.fromId("unknown"))
        assertEquals(LauncherIcon.GECKOTAB, LauncherIcon.normalize("  GeckoTab "))
        assertEquals(LauncherIcon.DEFAULT, LauncherIcon.MONOGRAM)
    }

    @Test
    fun allIconsHaveDistinctStableIdsAndAliasNames() {
        val icons = LauncherIcon.values().toList()
        assertEquals(4, icons.size)
        assertEquals(4, icons.map { it.id }.toSet().size)
        assertEquals(4, icons.map { it.aliasComponent }.toSet().size)
        assertEquals(
            setOf(
                "com.omersusin.geckorium.IconAliasBridge",
                "com.omersusin.geckorium.IconAliasGeckoTab",
                "com.omersusin.geckorium.IconAliasDualTone",
                "com.omersusin.geckorium.IconAliasMonogram"
            ),
            icons.map { it.aliasComponent }.toSet()
        )
    }

    @Test
    fun emptyStateEnablesOnlyTheDefaultAlias() {
        val plan = LauncherIconPlanner.plan(emptyMap(), LauncherIcon.MONOGRAM)
        assertEquals(
            listOf(LauncherIconAction(LauncherIcon.MONOGRAM, true)),
            plan
        )
        assertFalse(LauncherIconPlanner.isReconciled(emptyMap(), LauncherIcon.MONOGRAM))
        assertTrue(
            LauncherIconPlanner.isReconciled(
                mapOf(LauncherIcon.MONOGRAM to true),
                LauncherIcon.MONOGRAM
            )
        )
    }

    @Test
    fun switchEnablesTargetBeforeDisablingPreviousAlias() {
        val plan = LauncherIconPlanner.plan(
            states(LauncherIcon.MONOGRAM),
            LauncherIcon.BRIDGE
        )
        assertEquals(
            listOf(
                LauncherIconAction(LauncherIcon.BRIDGE, true),
                LauncherIconAction(LauncherIcon.MONOGRAM, false)
            ),
            plan
        )
        assertEquals(true, plan.first().enabled)
        assertEquals(LauncherIcon.BRIDGE, plan.first().icon)
    }

    @Test
    fun alreadyReconciledStateHasNoActions() {
        assertTrue(
            LauncherIconPlanner.plan(
                states(LauncherIcon.GECKOTAB),
                LauncherIcon.GECKOTAB
            ).isEmpty()
        )
        assertTrue(
            LauncherIconPlanner.isReconciled(
                states(LauncherIcon.GECKOTAB),
                LauncherIcon.GECKOTAB
            )
        )
    }

    @Test
    fun multipleEnabledAliasesAreRepairedWithTargetStillEnabled() {
        val plan = LauncherIconPlanner.plan(
            states(LauncherIcon.BRIDGE, LauncherIcon.DUALTONE, LauncherIcon.MONOGRAM),
            LauncherIcon.GECKOTAB
        )
        assertEquals(LauncherIconAction(LauncherIcon.GECKOTAB, true), plan.first())
        assertEquals(
            setOf(LauncherIcon.BRIDGE, LauncherIcon.DUALTONE, LauncherIcon.MONOGRAM),
            plan.drop(1).filter { !it.enabled }.map { it.icon }.toSet()
        )
        assertTrue(plan.drop(1).all { !it.enabled })
        assertEquals(4, plan.size)
        assertFalse(
            LauncherIconPlanner.isReconciled(
                states(LauncherIcon.GECKOTAB, LauncherIcon.BRIDGE),
                LauncherIcon.GECKOTAB
            )
        )
    }

    @Test
    fun targetAlreadyEnabledStillDisablesLeftoverAlias() {
        val plan = LauncherIconPlanner.plan(
            states(LauncherIcon.DUALTONE, LauncherIcon.MONOGRAM),
            LauncherIcon.DUALTONE
        )
        assertEquals(
            listOf(LauncherIconAction(LauncherIcon.MONOGRAM, false)),
            plan
        )
    }

    @Test
    fun resetToDefaultDisablesSelectedCustomAlias() {
        val plan = LauncherIconPlanner.plan(
            states(LauncherIcon.GECKOTAB),
            LauncherIcon.DEFAULT
        )
        assertEquals(
            listOf(
                LauncherIconAction(LauncherIcon.MONOGRAM, true),
                LauncherIconAction(LauncherIcon.GECKOTAB, false)
            ),
            plan
        )
    }
}
