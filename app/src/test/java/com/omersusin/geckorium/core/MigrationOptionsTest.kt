package com.omersusin.geckorium.core

import com.omersusin.geckorium.core.capability.TransferCategory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MigrationOptionsTest {

    @Test
    fun onlyChosenCategoriesAreIn() {
        val options = MigrationOptions(setOf(TransferCategory.HISTORY, TransferCategory.COOKIES))
        assertTrue(TransferCategory.HISTORY in options)
        assertFalse("nobody asked for passwords", TransferCategory.PASSWORDS in options)
        assertFalse(options.fullBackupHash)
    }

    @Test
    fun extensionsAreInUnlessSwitchedOff() {
        val options = MigrationOptions(setOf(TransferCategory.EXTENSIONS), excludedExtensionIds = setOf("b"))
        assertTrue(options.isExtensionSelected("a"))
        assertFalse(options.isExtensionSelected("b"))
    }
}
