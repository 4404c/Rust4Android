package dev.rustdroid.ide

import dev.rustdroid.ide.ai.DocsText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrateDocsTest {

    private val toml = """
        [package]
        name = "pelota"
        version = "0.1.0"
        edition = "2024"

        [dependencies]
        macroquad = { version = "0.4.14", default-features = false }
        fontdue = "=0.9.3"
        serde_json = "1.0.120"
        tiny-rng = "0.0.3"

        [dev-dependencies]
        rand = "~0.8"
    """.trimIndent()

    @Test
    fun `version comes from Cargo toml as cargo reads it`() {
        assertEquals("0.4", DocsText.projectVersion(toml, null, "macroquad"))
        assertEquals("0.9.3", DocsText.projectVersion(toml, null, "fontdue"))
        assertEquals("1", DocsText.projectVersion(toml, null, "serde_json"))
        assertEquals("0.0.3", DocsText.projectVersion(toml, null, "tiny_rng"))
        assertEquals("0.8", DocsText.projectVersion(toml, null, "rand"))
        assertNull(DocsText.projectVersion(toml, null, "tokio"))
        assertNull(DocsText.projectVersion(null, null, "macroquad"))
    }

    @Test
    fun `Cargo lock wins when it has exactly one version`() {
        val lock = """
            version = 4

            [[package]]
            name = "macroquad"
            version = "0.4.16"

            [[package]]
            name = "rand"
            version = "0.8.5"

            [[package]]
            name = "rand"
            version = "0.9.1"
        """.trimIndent()
        assertEquals("0.4.16", DocsText.projectVersion(toml, lock, "macroquad"))
        // two versions in the lock: fall back to Cargo.toml
        assertEquals("0.8", DocsText.projectVersion(toml, lock, "rand"))
    }

    @Test
    fun `requirements become docs rs versions`() {
        assertEquals("0.4", DocsText.requirementToDocsVersion("^0.4.1"))
        assertEquals("1", DocsText.requirementToDocsVersion("1.2"))
        assertEquals("1.2.3", DocsText.requirementToDocsVersion("=1.2.3"))
        assertNull(DocsText.requirementToDocsVersion("*"))
        assertNull(DocsText.requirementToDocsVersion("git"))
    }

    private val allHtml = """
        <h3 id="structs">Structs</h3><ul class="all-items">
        <li><a href="color/struct.Color.html">color::Color</a></li>
        <li><a href="math/struct.Vec2.html">math::Vec2</a></li>
        <li><a href="ui/widgets/struct.Button.html">ui::widgets::Button</a></li>
        <li><a href="experimental/struct.Button.html">experimental::Button</a></li>
        </ul><h3 id="functions">Functions</h3><ul class="all-items">
        <li><a href="shapes/fn.draw_circle.html">shapes::draw_<wbr>circle</a></li>
        <li><a href="shapes/fn.draw_circle_lines.html">shapes::draw_circle_lines</a></li>
        <li><a href="window/fn.next_frame.html">window::next_frame</a></li>
        </ul>
    """.trimIndent()

    @Test
    fun `items resolve by full path, crate prefix or bare name`() {
        val page = DocsText.Resolved.Page("shapes/fn.draw_circle.html")
        assertEquals(page, DocsText.resolveItem(allHtml, "macroquad", "shapes::draw_circle"))
        assertEquals(page, DocsText.resolveItem(allHtml, "macroquad", "macroquad::shapes::draw_circle"))
        assertEquals(page, DocsText.resolveItem(allHtml, "macroquad", "draw_circle"))
        // re-exported through the prelude
        assertEquals(page, DocsText.resolveItem(allHtml, "macroquad", "prelude::draw_circle()"))
        assertEquals(DocsText.Resolved.Page("math/struct.Vec2.html"), DocsText.resolveItem(allHtml, "macroquad", "vec2"))
    }

    @Test
    fun `same name in two modules is ambiguous unless the module says which`() {
        val r = DocsText.resolveItem(allHtml, "macroquad", "Button")
        assertTrue(r is DocsText.Resolved.Ambiguous)
        assertEquals(2, (r as DocsText.Resolved.Ambiguous).paths.size)
        assertEquals(
            DocsText.Resolved.Page("ui/widgets/struct.Button.html"),
            DocsText.resolveItem(allHtml, "macroquad", "widgets::Button"),
        )
        assertEquals(DocsText.Resolved.None, DocsText.resolveItem(allHtml, "macroquad", "window"))
        assertEquals(listOf("window"), DocsText.itemPath("macroquad", "macroquad::window"))
    }

    @Test
    fun `page text keeps the signature and docs and drops the noise`() {
        val html = """
            <nav class="sidebar">menu menu</nav>
            <section id="main-content" class="content" tabindex="-1"><div class="main-heading">
            <h1>Function <span class="fn">draw_<wbr>circle</span>&nbsp;<button id="copy-path">Copy item path</button></h1>
            <rustdoc-toolbar></rustdoc-toolbar><span class="sub-heading"><a class="src" href="x">Source</a> </span></div>
            <pre class="rust item-decl"><code>pub fn draw_circle(x: <a href="f32">f32</a>, color: <a href="c">Color</a>)</code></pre>
            <details class="toggle top-doc" open><summary class="hideme"><span>Expand description</span></summary>
            <div class="docblock"><p>Draws a solid circle at <code>[x, y]</code> &amp; more.</p></div></details>
            <div class="docblock scraped-example-list"><div class="scraped-example"><div class="example-wrap"><pre><code><span data-nosnippet>30</span>loop {}</code></pre></div></div></div>
            <h2 id="trait-implementations">Trait Implementations</h2><div>impl Clone for X</div>
            </section><footer>footer</footer>
        """.trimIndent()
        val text = DocsText.pageText(html)
        assertTrue(text, text.contains("draw_circle"))
        assertTrue(text, text.contains("pub fn draw_circle(x: f32, color: Color)"))
        assertTrue(text, text.contains("Draws a solid circle at [x, y] & more."))
        for (noise in listOf("menu", "Copy item path", "Source", "Expand description", "loop {}", "Trait Implementations", "footer", "<")) {
            assertFalse("should drop '$noise': $text", text.contains(noise))
        }
    }

    @Test
    fun `a page without docs says so`() {
        assertTrue(DocsText.pageText("<html>build failed</html>").contains("no tiene documentación"))
    }
}
