package dev.wifivc.app

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** English and Korean must have the same texts, and the same blanks to fill in. */
class TextsTest {
    private val res = File("src/main/res")

    private fun texts(folder: String): Map<String, String> {
        val files = File(res, folder).listFiles { file -> file.name.startsWith("strings") && file.extension == "xml" }.orEmpty()
        assertTrue("No strings in $folder", files.isNotEmpty())
        val all = mutableMapOf<String, String>()
        for (file in files.sortedBy { it.name }) {
            val items = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
            for (index in 0 until items.length) {
                val item = items.item(index) as Element
                if (item.getAttribute("translatable") == "false") continue
                val name = item.getAttribute("name")
                assertTrue("$name is twice in $folder", name !in all)
                all[name] = item.textContent
            }
        }
        return all
    }

    private val english = texts("values")
    private val korean = texts("values-ko")

    private fun blanks(text: String) = Regex("%(\\d+\\$)?[sdf]").findAll(text).map { it.value }.sorted().toList()

    @Test
    fun bothLanguagesHaveTheSameNames() {
        assertEquals("Only in English", emptySet<String>(), english.keys - korean.keys)
        assertEquals("Only in Korean", emptySet<String>(), korean.keys - english.keys)
    }

    @Test
    fun bothLanguagesHaveTheSameBlanks() {
        for ((name, text) in english) {
            assertEquals("Blanks of $name", blanks(text), blanks(korean.getValue(name)))
        }
    }

    @Test
    fun noTextIsEmpty() {
        for ((name, text) in english) assertTrue("$name is empty in English", text.isNotBlank())
        for ((name, text) in korean) assertTrue("$name is empty in Korean", text.isNotBlank())
    }

    @Test
    fun blanksAreNumbered() {
        // With a number, the translation may change the order of the words.
        for ((name, text) in english + korean.mapKeys { "ko:" + it.key }) {
            val found = Regex("%[sdf]").findAll(text).count()
            val numbered = Regex("%\\d+\\$[sdf]").findAll(text).count()
            assertTrue("$name has $found plain blanks next to $numbered numbered ones", found == 0 || numbered == 0)
            assertTrue("$name has more than one plain blank", found <= 1)
        }
    }
}
