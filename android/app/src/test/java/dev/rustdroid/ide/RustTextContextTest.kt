package dev.rustdroid.ide

import dev.rustdroid.ide.ui.editor.RustTextContext
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** R4A: no word suggestions inside strings, chars or comments. `|` marks the cursor. */
class RustTextContextTest {

    private fun code(withCursor: String): Boolean {
        val at = withCursor.indexOf('|')
        return RustTextContext.isCode(withCursor.removeRange(at, at + 1), at)
    }

    @Test fun plainCode() {
        assertTrue(code("fn main() { pri| }"))
        assertTrue(code("|"))
    }

    @Test fun insideAString() {
        assertFalse(code("println!(\"ho|la\");"))
        assertFalse(code("println!(\"hola|"))           // still typing it
        assertTrue(code("println!(\"hola\")|;"))
        assertTrue(code("let s = \"a\"; le|"))
    }

    @Test fun escapedQuotes() {
        assertFalse(code("let s = \"dijo \\\"ho|la\\\"\";"))
        assertTrue(code("let s = \"dijo \\\"hola\\\"\"; |"))
        assertTrue(code("let s = \"\\\\\"; f|"))         // "\\" ends there
    }

    @Test fun rawAndByteStrings() {
        assertFalse(code("let s = r#\"con \"comillas\" a|dentro\"#;"))
        assertTrue(code("let s = r#\"x\"#; l|"))
        assertFalse(code("let b = b\"by|tes\";"))
        assertFalse(code("let b = br\"r|aw\";"))
        assertTrue(code("let r#type = 1; t|"))          // raw identifier, not a string
    }

    @Test fun comments() {
        assertFalse(code("// un comentario fo|"))
        assertTrue(code("// comentario\nfo|"))
        assertFalse(code("/* bloque /* anidado */ si|gue */"))
        assertTrue(code("/* a /* b */ c */ f|"))
        assertFalse(code("/// doc del te|xto\nfn f() {}"))
        assertTrue(code("let url = \"http://x\"; l|"))  // // inside a string is not a comment
    }

    @Test fun charsAndLifetimes() {
        assertTrue(code("let c = '\"'; l|"))            // a quote char doesn't open a string
        assertTrue(code("let c = '\\''; l|"))
        assertTrue(code("fn f<'a>(x: &'a str) -> &'a s|"))
        assertTrue(code("'outer: loop { brea| }"))
        assertTrue(code("let e = '😀'; l|"))
    }
}
