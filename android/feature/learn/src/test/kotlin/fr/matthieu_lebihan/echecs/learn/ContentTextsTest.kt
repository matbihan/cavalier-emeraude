package fr.matthieu_lebihan.echecs.learn

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Les textes des leçons et les noms d'ouvertures affichés viennent de `content.xml` : il doit suivre le catalogue. */
class ContentTextsTest {
    private val resources = File("src/main/res/values/content.xml")

    @Test
    fun resourceNamesAreUniqueAndValid() {
        val names = ContentKeys.all().map { it.first }
        assertEquals(names.size, names.toSet().size)
        assertTrue(names.all { Regex("[a-z][a-z0-9_]*").matches(it) })
    }

    @Test
    fun resourceFileMatchesTheCatalogue() {
        val expected = render()
        // Pour régénérer après une modification du catalogue : copier ce fichier vers src/main/res/values/content.xml.
        File("build").mkdirs()
        File("build/content.xml").writeText(expected)
        assertTrue("content.xml est absent : copier build/content.xml", resources.exists())
        assertEquals("content.xml ne suit plus le catalogue : copier build/content.xml", expected, resources.readText())
    }

    private fun render(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n")
        append("<!-- Textes des leçons et noms des ouvertures. Produit à partir du catalogue de :core (voir ContentTextsTest) ; à traduire dans values-xx. -->\n")
        append("<resources>\n")
        for ((name, text) in ContentKeys.all()) {
            check(!text.contains("  ") && !text.contains('\n')) { "espaces ou retour à la ligne non pris en charge : $name" }
            append("    <string name=\"").append(name).append("\">").append(escape(text)).append("</string>\n")
        }
        append("</resources>\n")
    }

    private fun escape(text: String): String {
        val escaped = text.replace("\\", "\\\\").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            .replace("'", "\\'").replace("\"", "\\\"")
        return if (escaped.startsWith("@") || escaped.startsWith("?")) "\\" + escaped else escaped
    }
}
