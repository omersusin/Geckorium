package com.omersusin.geckorium.core.portable

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsFilesTest {

    private val xml = """<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="a">one &amp; two</string>
    <boolean name="b" value="true" />
    <set name="c">
        <string>x</string>
        <string>y</string>
    </set>
    <int name="d" value="7" />
</map>
"""

    @Test
    fun anEntryIsReplacedInPlaceAndTheRestStays() {
        val changed = PrefsXml.merge(xml, mapOf("b" to PrefsXml.boolean("b", false), "e" to PrefsXml.string("e", "<new>")))
        assertTrue(changed.contains("""<boolean name="b" value="false" />"""))
        assertFalse(changed.contains("""name="b" value="true""""))
        assertEquals("<new>", PrefsXml.get(changed, "e"))
        assertEquals("one & two", PrefsXml.get(changed, "a"))
        assertTrue(changed.contains("<string>y</string>"))
        assertTrue(changed.trimEnd().endsWith("</map>"))
        assertEquals(listOf("a", "b", "c", "d", "e"), PrefsXml.entries(changed).keys.toList())
    }

    @Test
    fun stringsInsideASetAreNotEntries() {
        assertEquals(4, PrefsXml.entries(xml).size)
        assertNull(PrefsXml.get(xml, "c"))
    }

    @Test
    fun missingAndEmptyFilesBecomeValidOnes() {
        for (start in listOf(null, "", "<?xml version='1.0' ?>\n<map />\n")) {
            val made = PrefsXml.put(start, "k", "line 1\nline \"2\"")
            assertEquals("line 1\nline \"2\"", PrefsXml.get(made, "k"))
            assertTrue(made.trimEnd().endsWith("</map>"))
        }
    }

    @Test
    fun entriesCanBeRemovedByName() {
        val less = PrefsXml.remove(xml) { it == "c" || it == "d" }
        assertEquals(listOf("a", "b"), PrefsXml.entries(less).keys.toList())
    }

    // ---- prefs.js ------------------------------------------------------------

    private val js = """// Mozilla User Preferences
user_pref("browser.search.region", "TR");
user_pref("font.size.inflation.minTwips", 120);
user_pref("privacy.trackingprotection.enabled", true);
user_pref("toolkit.telemetry.cachedClientID", "c0ffee");
user_pref("intl.accept_languages", "tr, en \"x\"");
"""

    @Test
    fun valuesAreReadAsTheyAreWritten() {
        val prefs = PrefsJs.read(js)
        assertEquals("true", prefs["privacy.trackingprotection.enabled"])
        assertEquals("120", prefs["font.size.inflation.minTwips"])
        assertEquals("tr, en \"x\"", PrefsJs.text(prefs["intl.accept_languages"]))
        assertNull(PrefsJs.text("120"))
        assertNull(PrefsJs.text(null))
    }

    @Test
    fun aMergedNameAppearsOnce() {
        val merged = PrefsJs.merge(js, mapOf("privacy.trackingprotection.enabled" to "false", "new.one" to PrefsJs.quote("a\\b")))
        assertEquals(1, Regex("privacy.trackingprotection.enabled").findAll(merged).count())
        assertEquals("false", PrefsJs.read(merged)["privacy.trackingprotection.enabled"])
        assertEquals("a\\b", PrefsJs.text(PrefsJs.read(merged)["new.one"]))
        assertTrue(merged.startsWith("// Mozilla User Preferences"))
        assertTrue(PrefsJs.merge(null, mapOf("x" to "1")).contains("user_pref(\"x\", 1);"))
    }

    @Test
    fun onlyChoicesOfAPersonAreSettings() {
        assertEquals(
            setOf("font.size.inflation.minTwips", "privacy.trackingprotection.enabled", "intl.accept_languages"),
            PrefsJs.settings(js).keys
        )
    }

    @Test
    fun escapesOfFirefoxAreUnderstood() {
        assertEquals("a\nb é", PrefsJs.text("\"a\\nb \\u00e9\""))
        assertEquals("x", PrefsJs.text("\"\\x78\""))
    }
}
