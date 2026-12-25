package com.omersusin.geckorium.ui

import com.omersusin.geckorium.R
import com.omersusin.geckorium.core.CoreMessageId
import com.omersusin.geckorium.core.CoreMessages
import com.omersusin.geckorium.coreMessageRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every text exists in both languages and takes the same values. */
class TextsTest {

    private val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }

    /** Name to texts. A plural has several texts, everything else has one. */
    private fun texts(folder: String): Map<String, List<String>> {
        val result = LinkedHashMap<String, List<String>>()
        File(res, folder).listFiles { f -> f.name.startsWith("strings") }!!.forEach { file ->
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
            val nodes = root.childNodes
            for (i in 0 until nodes.length) {
                val node = nodes.item(i) as? Element ?: continue
                if (node.getAttribute("translatable") == "false") continue
                val name = node.getAttribute("name")
                assertFalse("$folder has two texts called $name", name in result)
                val items = node.getElementsByTagName("item")
                result[name] = if (items.length == 0) listOf(node.textContent)
                else List(items.length) { items.item(it).textContent }
            }
        }
        return result
    }

    private val english = texts("values")
    private val turkish = texts("values-tr")

    private fun values(text: String) = Regex("%(\\d+\\$)?[ds]").findAll(text).map { it.value }.toSortedSet()

    @Test
    fun bothLanguagesHaveTheSameTexts() {
        assertEquals("only in English", emptySet<String>(), english.keys - turkish.keys)
        assertEquals("only in Turkish", emptySet<String>(), turkish.keys - english.keys)
    }

    @Test
    fun translationsTakeTheSameValues() {
        for ((name, texts) in english) {
            val expected = texts.flatMap { values(it) }.toSortedSet()
            for (text in turkish.getValue(name)) {
                assertTrue("$name: ${values(text)} is not in $expected", expected.containsAll(values(text)))
            }
            assertEquals(name, expected, turkish.getValue(name).flatMap { values(it) }.toSortedSet())
        }
    }

    @Test
    fun shortTextsDoNotShout() {
        for ((name, texts) in english + turkish.mapKeys { it.key + " (tr)" }) {
            for (text in texts) assertFalse("$name: no exclamation marks", text.contains('!'))
        }
    }

    @Test
    fun everySentenceOfTheEngineHasATranslation() {
        val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
        for (id in CoreMessageId.entries) {
            val name = names[coreMessageRes(id)]
            assertTrue("$id has no text", name in english && name in turkish)
        }
        for ((id, sentence) in CoreMessages.SENTENCES) {
            val expected = Regex("\\{(\\d)\\}").findAll(sentence).map { it.groupValues[1].toInt() + 1 }.toSortedSet()
            val used = values(english.getValue(names.getValue(coreMessageRes(id))).single())
                .map { it.removePrefix("%").takeWhile(Char::isDigit).ifEmpty { "1" }.toInt() }.toSortedSet()
            assertEquals("$id", expected, used)
        }
    }

    @Test
    fun onlyBookkeepingIsMovedOutOfSight() {
        assertTrue(CoreText.isTechnical(CoreMessages.text(CoreMessageId.HISTORY_NONE, "Firefox")))
        assertTrue(CoreText.isTechnical("Log: /data/local/tmp/geckorium/migration.log"))
        assertFalse(CoreText.isTechnical(CoreMessages.text(CoreMessageId.COOKIES_NOT_WRITTEN, "Firefox")))
        assertFalse("text that nobody knows is shown", CoreText.isTechnical("Something new happened"))
    }
}
