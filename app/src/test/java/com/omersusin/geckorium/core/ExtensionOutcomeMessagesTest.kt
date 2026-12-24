package com.omersusin.geckorium.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionOutcomeMessagesTest {

    @Test
    fun installedWithNoDataDoesNotClaimSettingsWereImported() {
        val warning = ExtensionOutcomeMessages.installedWarning(
            imported = 0,
            noData = true,
            failed = false,
            warning = null
        )
        assertTrue(warning.contains("already installed"))
        assertTrue(warning.contains("no transferable settings data"))
        assertFalse(warning.contains("imported in place"))
    }

    @Test
    fun installedWithConvertedSettingsReportsImport() {
        val warning = ExtensionOutcomeMessages.installedWarning(
            imported = 12,
            noData = false,
            failed = false,
            warning = null
        )
        assertTrue(warning.contains("settings imported in place"))
    }

    @Test
    fun installedReadFailureDoesNotPretendThereWasNoData() {
        val warning = ExtensionOutcomeMessages.installedWarning(
            imported = 0,
            noData = false,
            failed = true,
            warning = "storage read failed"
        )
        assertTrue(warning.contains("could not be imported"))
        assertFalse(warning.contains("no transferable settings data"))
    }

    @Test
    fun installedWithRealDataPreservesExistingTargetSettings() {
        val warning = ExtensionOutcomeMessages.installedWarning(
            imported = 5,
            noData = false,
            failed = false,
            warning = null,
            existingPreserved = 10
        )
        assertTrue(warning.contains("imported 5 new setting(s)"))
        assertTrue(warning.contains("preserved 10 existing target setting(s)"))
        assertFalse(warning.contains("settings imported in place"))
    }

    @Test
    fun installedWithAllKeysExistingPreservesTargetWithoutWriting() {
        val warning = ExtensionOutcomeMessages.installedWarning(
            imported = 0,
            noData = false,
            failed = false,
            warning = "existing target settings preserved; no new keys to import",
            existingPreserved = 42
        )
        assertTrue(warning.contains("existing settings preserved"))
        assertTrue(warning.contains("no new settings imported"))
        assertFalse(warning.contains("could not be imported"))
    }

    @Test
    fun unmatchedStoreWarningUsesTargetNameAndHonestSearchMessage() {
        val warning = ExtensionOutcomeMessages.unmatchedWarning("Bare Browser")
        assertTrue(warning.contains("Bare Browser"))
        assertTrue(warning.contains("store search page will open"))
        assertFalse(warning.contains("Chrome"))
    }

    @Test
    fun blockedStoreLookupWarningIsHonestAndUsesTargetName() {
        val warning = ExtensionOutcomeMessages.lookupBlockedWarning("Bare Browser")
        assertTrue(warning.contains("store lookup was blocked for Bare Browser"))
        assertTrue(warning.contains("manual search"))
        assertFalse(warning.contains("no exact"))
    }

    @Test
    fun bridgeSummarySeparatesConvertedInstalledAndNoDataCounts() {
        val summary = ExtensionOutcomeMessages.bridgeSummary(
            targetLabel = "Bare Browser",
            converted = 0,
            installed = 1,
            installedNoData = 1,
            crxCount = 0
        )
        assertTrue(summary.contains("0 extension(s) had settings converted"))
        assertTrue(summary.contains("1 were already installed in Bare Browser"))
        assertTrue(summary.contains("(1 with no transferable settings)"))
        assertTrue(summary.contains("Add to Bare Browser"))
    }
}
