package com.omersusin.geckorium.core.diary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DiaryTest {

    @Test
    fun `private things become a question mark`() {
        for (text in listOf(
            "https://a.example/x", "C:\\Users\\Ada\\AppData", "/home/ada/.mozilla", "ada@mail.example", "www.site.example",
            "github.com", "token=abc", "a|b", "line\nbreak", "\"quoted\""
        )) assertEquals(text, "?", Diary.clean(text))
        for (text in listOf("places.sqlite", "id,url,title", "158.0.7204.1", "PRAGMA quick_check", "Login Data", "org.mozilla.firefox")) {
            assertEquals(text, Diary.clean(text))
        }
        assertEquals(5, Diary.clean(5))
        assertEquals("READ", Diary.clean(DiaryCode.READ))
    }

    @Test
    fun `an error tells the place and never the message`() {
        val diary = Diary({ 0 })
        try {
            throw IllegalStateException("https://secret.example", RuntimeException("also secret"))
        } catch (e: Exception) {
            diary.error("cookies", e)
        }
        val line = diary.lines.single()
        assertFalse(line, "secret" in line)
        assertTrue(line, "type=IllegalStateException" in line && "DiaryTest" in line && "cause=RuntimeException" in line)
        assertEquals("ERROR", org.json.JSONObject(diary.json()).getJSONArray("events").getJSONObject(0).getString("code"))
    }

    /** The document is for people and agents without the source code. It may not fall behind. */
    @Test
    fun `every code is explained in the docs`() {
        val file = listOf(File("../docs/log-codes.md"), File("docs/log-codes.md")).first { it.exists() }
        val text = file.readText()
        for (code in DiaryCode.values()) {
            assertTrue("docs/log-codes.md: | `${code.name}` | ${code.meaning} | ${code.look} |", "| `${code.name}` | ${code.meaning} | ${code.look} |" in text)
        }
    }
}
