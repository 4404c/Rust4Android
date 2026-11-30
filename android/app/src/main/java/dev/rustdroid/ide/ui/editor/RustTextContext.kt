package dev.rustdroid.ide.ui.editor

/**
 * R4A: tells whether a cursor position in Rust source is plain code or sits
 * inside a string, char literal or comment. Used to keep the suggestion list
 * quiet while typing `println!("hola")` or a `// comment`.
 *
 * A small hand-written scanner, not a full lexer: it understands "…" with
 * escapes, raw strings (r"…", r#"…"#, br/cr), byte/C strings (b"…", c"…"),
 * char literals vs. lifetimes ('a' vs 'a), line comments and nested block
 * comments. An unterminated string or comment runs to the cursor, which is
 * what you want while it is being typed.
 */
object RustTextContext {

    /** true when [offset] (a cursor position, 0..length) is in code, not in a string/char/comment. */
    fun isCode(text: CharSequence, offset: Int): Boolean {
        val end = offset.coerceIn(0, text.length)
        var i = 0
        while (i < end) {
            val c = text[i]
            val next = if (i + 1 < text.length) text[i + 1] else '\u0000'
            when {
                c == '/' && next == '/' -> {
                    val nl = indexOf(text, '\n', i + 2)
                    if (nl < 0 || nl >= end) return false
                    i = nl + 1
                }
                c == '/' && next == '*' -> {
                    val close = blockCommentEnd(text, i)
                    if (close < 0 || close > end) return false
                    i = close
                }
                c == '"' -> {
                    val close = quotedEnd(text, i + 1)
                    if (close < 0 || close > end) return false
                    i = close
                }
                c == '\'' -> {
                    val close = charLiteralEnd(text, i)
                    if (close < 0) { i++; continue } // a lifetime or label: 'a
                    if (close > end) return false
                    i = close
                }
                isIdentStart(c) -> {
                    var j = i + 1
                    while (j < text.length && isIdentPart(text[j])) j++
                    val word = text.subSequence(i, j).toString()
                    val after = if (j < text.length) text[j] else '\u0000'
                    when {
                        (word == "r" || word == "br" || word == "cr") && (after == '"' || after == '#') -> {
                            val close = rawStringEnd(text, j)
                            if (close == NOT_RAW) { i = j; continue } // r#ident
                            if (close < 0 || close > end) return false
                            i = close
                        }
                        (word == "b" || word == "c") && after == '"' -> {
                            val close = quotedEnd(text, j + 1)
                            if (close < 0 || close > end) return false
                            i = close
                        }
                        else -> i = j
                    }
                }
                else -> i++
            }
        }
        return true
    }

    private const val NOT_RAW = -2

    /** Index just past the closing quote of "…" whose body starts at [from], or -1 if unterminated. */
    private fun quotedEnd(text: CharSequence, from: Int): Int {
        var i = from
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i += 2
                '"' -> return i + 1
                else -> i++
            }
        }
        return -1
    }

    /** [from] points at the `#`s or `"` after r/br/cr. Index past the closing `"###`, -1 if open, [NOT_RAW] if not a raw string. */
    private fun rawStringEnd(text: CharSequence, from: Int): Int {
        var i = from
        var hashes = 0
        while (i < text.length && text[i] == '#') { hashes++; i++ }
        if (i >= text.length || text[i] != '"') return NOT_RAW
        i++
        while (i < text.length) {
            if (text[i] == '"') {
                var k = 0
                while (k < hashes && i + 1 + k < text.length && text[i + 1 + k] == '#') k++
                if (k == hashes) return i + 1 + hashes
            }
            i++
        }
        return -1
    }

    /** [from] points at `/*`. Index past the matching `*/` (nested), or -1 if open. */
    private fun blockCommentEnd(text: CharSequence, from: Int): Int {
        var depth = 0
        var i = from
        while (i < text.length) {
            val c = text[i]
            val n = if (i + 1 < text.length) text[i + 1] else '\u0000'
            if (c == '/' && n == '*') { depth++; i += 2; continue }
            if (c == '*' && n == '/') { depth--; i += 2; if (depth == 0) return i; continue }
            i++
        }
        return -1
    }

    /**
     * [from] points at `'`. Index past the closing `'` of a char literal
     * ('x', '\n', '\'', '\u{1F600}', an emoji), or -1 when it is a lifetime
     * or label ('a, 'static, 'outer:).
     */
    private fun charLiteralEnd(text: CharSequence, from: Int): Int {
        val i = from + 1
        if (i >= text.length) return -1
        if (text[i] == '\\') {
            var j = i + 2 // skip the escaped char, then up to the closing quote (\u{…})
            while (j < text.length && j - from <= 12) {
                if (text[j] == '\'') return j + 1
                if (text[j] == '\n') return -1
                j++
            }
            return -1
        }
        val width = if (Character.isHighSurrogate(text[i]) && i + 1 < text.length) 2 else 1
        val close = i + width
        return if (close < text.length && text[close] == '\'') close + 1 else -1
    }

    private fun indexOf(text: CharSequence, ch: Char, from: Int): Int {
        for (i in from until text.length) if (text[i] == ch) return i
        return -1
    }

    private fun isIdentStart(c: Char) = c == '_' || c.isLetter()
    private fun isIdentPart(c: Char) = c == '_' || c.isLetterOrDigit()
}
