package dev.rustdroid.ide

import dev.rustdroid.ide.projects.ProjectTemplate
import dev.rustdroid.ide.util.tr
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** R4A: every template has example code in both languages, and the game loads the image it ships. */
class ProjectTemplateTest {

    private val saved = Locale.getDefault()

    @After fun restore() = Locale.setDefault(saved)

    @Test
    fun `templates with example code have it in English and Spanish`() {
        for (t in ProjectTemplate.entries) {
            if (t == ProjectTemplate.CONSOLE) {
                assertNull(t.code(spanish = false)); assertNull(t.code(spanish = true))
                continue
            }
            val en = assertNotNullAndGet(t.code(spanish = false), "$t en")
            val es = assertNotNullAndGet(t.code(spanish = true), "$t es")
            assertTrue("$t: the two versions differ", en != es)
        }
    }

    @Test
    fun `the game loads the image file it creates, in both languages`() {
        for (spanish in listOf(false, true)) {
            val files = ProjectTemplate.GAME.files(spanish)
            assertEquals(1, files.size)
            val image = files.keys.single().removePrefix("assets/")
            assertTrue("$image in code", ProjectTemplate.GAME.code(spanish)!!.contains("load_texture(\"$image\")"))
        }
        assertTrue(ProjectTemplate.STRUCTS.files(spanish = false).isEmpty())
    }

    @Test
    fun `tr follows the default locale`() {
        Locale.setDefault(Locale.forLanguageTag("es-AR"))
        assertEquals("hola", tr("hello", "hola"))
        Locale.setDefault(Locale.forLanguageTag("fr-FR"))
        assertEquals("hello", tr("hello", "hola"))
    }

    private fun assertNotNullAndGet(s: String?, what: String): String {
        assertNotNull(what, s); return s!!
    }
}
