package com.omersusin.geckorium.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TextsTest {
    private val place = Regex("\\{\\d}")

    @Test
    fun `every language has the same keys and the same places`() {
        val english = Texts.load("en")
        for (language in Texts.LANGUAGES - "en") {
            val other = Texts.load(language)
            assertEquals(english.stringPropertyNames(), other.stringPropertyNames())
            for (key in english.stringPropertyNames()) {
                fun places(text: String) = place.findAll(text).map { it.value }.toSortedSet()
                assertEquals("$language $key", places(english.getProperty(key)), places(other.getProperty(key)))
            }
        }
    }

    @Test
    fun `every notice and every ending has a sentence`() {
        val keys = Texts.load("en").stringPropertyNames()
        NoticeId.entries.forEach { assertTrue(it.name, "notice.${it.name}" in keys) }
        PcStopped.Reason.entries.forEach { assertTrue(it.name, "stopped.${it.name}" in keys) }
        com.omersusin.geckorium.core.parcel.ParcelException.Reason.entries.forEach { assertTrue(it.name, "parcel.${it.name}" in keys) }
        com.omersusin.geckorium.core.link.LinkException.Reason.entries.forEach { assertTrue(it.name, "link.${it.name}" in keys) }
    }
}
