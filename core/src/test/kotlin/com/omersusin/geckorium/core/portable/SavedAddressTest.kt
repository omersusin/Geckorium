package com.omersusin.geckorium.core.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedAddressTest {

    private val home = SavedAddress(
        name = "Ada Lovelace", street = "Sample St 1\nFloor 2", city = "Izmir", postalCode = "35000", country = "TR",
        phone = "+90 555 123 45 67", email = "ada@example.org"
    )

    @Test
    fun anAddressThatSaysNothingNewStaysBehind() {
        val less = home.copy(phone = "", email = "")
        val otherSpelling = home.copy(name = " ada  LOVELACE ", phone = "0555 123 45 67")
        assertTrue(SavedAddress.missing(listOf(less, otherSpelling), listOf(home)).isEmpty())
    }

    @Test
    fun anAddressWithMoreInItMoves() {
        val less = home.copy(phone = "")
        assertEquals(listOf(home), SavedAddress.missing(listOf(home), listOf(less)))
    }

    @Test
    fun theSourceItselfIsCleanedOfRepeats() {
        assertEquals(1, SavedAddress.missing(listOf(home, home.copy(timesUsed = 9)), emptyList()).size)
        assertTrue(SavedAddress.missing(listOf(SavedAddress(timesUsed = 3)), emptyList()).isEmpty())
    }

    @Test
    fun anotherStreetIsAnotherAddress() {
        assertFalse(home.isPartOf(home.copy(street = "Sample St 2")))
    }
}
