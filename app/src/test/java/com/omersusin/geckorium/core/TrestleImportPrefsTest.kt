package com.omersusin.geckorium.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrestleImportPrefsTest {

    @Test
    fun parsesLegacySharedPreferencesSubset() {
        val xml = """
            <?xml version='1.0' encoding='utf-8' standalone='yes' ?>
            <map>
                <int name="theme_mode" value="2" />
                <string name="source_package">org.mozilla.firefox</string>
                <string name="target_package">com.android.chrome</string>
                <string name="recent_history">2026-12-20 | Firefox | Chrome | complete</string>
                <boolean name="flag" value="true" />
                <long name="stamp" value="12345" />
                <float name="ignored" value="1.5" />
            </map>
        """.trimIndent()
        val parsed = TrestleImportPrefs.parseSharedPrefs(xml)
        assertEquals(2, parsed["theme_mode"])
        assertEquals("org.mozilla.firefox", parsed["source_package"])
        assertEquals("com.android.chrome", parsed["target_package"])
        assertEquals("2026-12-20 | Firefox | Chrome | complete", parsed["recent_history"])
        assertEquals(true, parsed["flag"])
        assertEquals(12345L, parsed["stamp"])
        assertFalse(parsed.containsKey("ignored"))
    }

    @Test
    fun malformedOrEmptyPrefsNeverCrashOrLoadExternalEntities() {
        assertTrue(TrestleImportPrefs.parseSharedPrefs("").isEmpty())
        assertTrue(TrestleImportPrefs.parseSharedPrefs("<map />").isEmpty())
        assertTrue(TrestleImportPrefs.parseSharedPrefs("<not-a-map />").isEmpty())
        assertTrue(
            TrestleImportPrefs.parseSharedPrefs(
                "<!DOCTYPE map [<!ENTITY xxe SYSTEM 'file:///etc/passwd'>]><map><string name='a'>&xxe;</string></map>"
            ).isEmpty()
        )
        assertTrue(TrestleImportPrefs.parseSharedPrefs("<map><string name='a'>").isEmpty())
    }

    @Test
    fun findsOnlySupportedAppLocaleTags() {
        val en = listOf(
            "browser_relay_ui.xml" to "<map><int name='theme_mode' value='1'/></map>",
            "com.android.appcompat.locale.xml" to "<map><string name='appcompat_language'>en-US</string></map>"
        )
        assertEquals("en", TrestleImportPrefs.findLocaleTag(en))
        val tr = listOf("prefs.xml" to "<map><string name='locale'>tr_TR</string></map>")
        assertEquals("tr", TrestleImportPrefs.findLocaleTag(tr))
        val unsupported = listOf("prefs.xml" to "<map><string name='locale'>de-DE</string></map>")
        assertNull(TrestleImportPrefs.findLocaleTag(unsupported))
        assertNull(TrestleImportPrefs.findLocaleTag(emptyList()))
        assertEquals("en", TrestleImportPrefs.normalizeLocaleTag(" EN-us "))
        assertEquals("tr", TrestleImportPrefs.normalizeLocaleTag("tr-TR"))
        assertNull(TrestleImportPrefs.normalizeLocaleTag("fr"))
    }

    @Test
    fun backupDirectoryNamesAreStrict() {
        assertTrue(TrestleImportPrefs.isBackupDirName("backup_20261223_064420"))
        assertTrue(TrestleImportPrefs.isBackupDirName("backup_20261223_064420_safety"))
        assertFalse(TrestleImportPrefs.isBackupDirName("backup_20261223_064420;rm"))
        assertFalse(TrestleImportPrefs.isBackupDirName("../backup_20261223_064420"))
        assertFalse(TrestleImportPrefs.isBackupDirName("backup_20261223_06442"))
        assertFalse(TrestleImportPrefs.isBackupDirName(""))
    }
}
