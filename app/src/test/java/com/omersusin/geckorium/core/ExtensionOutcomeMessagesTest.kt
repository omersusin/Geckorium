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
    fun unmatchedStoreWarningUsesTargetNameAndHonestSearchMessage() {
        val warning = ExtensionOutcomeMessages.unmatchedWarning("Bare Browser")
        assertTrue(warning.contains("Bare Browser"))
        assertTrue(warning.contains("store search page will open"))
        assertFalse(warning.contains("Chrome"))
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
