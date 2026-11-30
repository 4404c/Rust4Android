package dev.rustdroid.ide.ai

import dev.rustdroid.ide.projects.CratesIoClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.tomlj.Toml
import java.io.IOException

/**
 * R4A: lo que la IA puede consultar en internet sin clave: buscar crates en
 * crates.io y leer su documentación en docs.rs. Solo lectura.
 * La red está en esta clase; lo que se puede probar sin red, en [DocsText].
 */
class CrateDocs(
    private val crates: CratesIoClient,
    private val http: OkHttpClient,
    private val userAgent: String = CratesIoClient.DEFAULT_USER_AGENT,
) {
    class NotFound(message: String) : IOException(message)

    /** Una línea por crate: nombre, versión más nueva, descargas y descripción. */
    suspend fun search(query: String): String {
        val found = crates.search(query, limit = 8)
        if (found.isEmpty()) return "Sin resultados en crates.io para \"$query\"."
        return found.joinToString("\n") { c ->
            val desc = c.description?.replace(Regex("\\s+"), " ")?.trim()?.take(160).orEmpty()
            "${c.name} ${c.max_version} — ${c.downloads} descargas" + if (desc.isNotEmpty()) " — $desc" else ""
        }
    }

    /**
     * Texto de docs.rs: la portada del crate o, con [item], la página de ese
     * ítem. [version]: lo que va en la URL ("0.4", "1.2.3" o "latest").
     */
    suspend fun read(crate: String, version: String, item: String?): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val ident = crate.replace('-', '_')
            val v = java.net.URLEncoder.encode(version, "UTF-8")
            val c = java.net.URLEncoder.encode(crate, "UTF-8")
            val wanted = item?.trim()?.takeIf { it.isNotEmpty() }
            if (wanted == null) {
                val (url, html) = fetch("https://docs.rs/$c/$v/$ident/")
                    ?: fetch("https://docs.rs/$c/$v/")
                    ?: throw NotFound("docs.rs no tiene el crate '$crate' (versión $version).")
                return@withContext url to DocsText.pageText(html)
            }
            val (allUrl, allHtml) = fetch("https://docs.rs/$c/$v/$ident/all.html")
                ?: throw NotFound("docs.rs no tiene el crate '$crate' (versión $version).")
            val base = allUrl.substringBeforeLast('/') + "/"
            when (val r = DocsText.resolveItem(allHtml, ident, wanted)) {
                is DocsText.Resolved.Page -> {
                    val (url, html) = fetch(base + r.href)
                        ?: throw NotFound("No encontré la página de '$wanted' en docs.rs.")
                    url to DocsText.pageText(html)
                }
                is DocsText.Resolved.Ambiguous -> base to
                    "Hay varios ítems que se llaman así. Pedí uno con la ruta completa:\n" +
                    r.paths.joinToString("\n") { "$ident::$it" }
                DocsText.Resolved.None -> {
                    // puede ser un módulo (all.html no los lista)
                    val module = DocsText.itemPath(ident, wanted).joinToString("/")
                    val (url, html) = (if (module.isNotEmpty()) fetch(base + module + "/index.html") else null)
                        ?: throw NotFound("No encontré '$wanted' en la documentación de $crate $version. Probá con search_text en el proyecto o leé la portada (read_docs sin item).")
                    url to DocsText.pageText(html)
                }
            }
        }

    /** (URL final, HTML) o null si docs.rs dice 404. Sin red: IOException. */
    private fun fetch(url: String): Pair<String, String>? {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        http.newCall(request).execute().use { resp ->
            if (resp.code == 404) return null
            if (!resp.isSuccessful) throw IOException("docs.rs respondió HTTP ${resp.code}")
            return resp.request.url.toString() to (resp.body?.string() ?: "")
        }
    }
}

/** R4A: partes sin red de [CrateDocs] (probadas en CrateDocsTest). */
object DocsText {

    /**
     * La versión de [crate] que usa el proyecto, para la URL de docs.rs:
     * primero la exacta de Cargo.lock; si no, la del Cargo.toml (como la
     * entiende cargo: "0.4.1" = ^0.4.1, así que va "0.4"); si no, null.
     */
    fun projectVersion(cargoToml: String?, cargoLock: String?, crate: String): String? {
        val norm = crate.replace('_', '-')
        if (cargoLock != null) {
            val lock = runCatching { Toml.parse(cargoLock) }.getOrNull()
            val pkgs = lock?.getArray("package")
            if (pkgs != null) {
                val versions = (0 until pkgs.size()).mapNotNull { i ->
                    val t = pkgs.getTable(i)
                    if (t.getString("name")?.replace('_', '-') == norm) t.getString("version") else null
                }.distinct()
                if (versions.size == 1) return versions[0]
            }
        }
        if (cargoToml == null) return null
        val toml = runCatching { Toml.parse(cargoToml) }.getOrNull() ?: return null
        for (section in listOf("dependencies", "dev-dependencies", "build-dependencies")) {
            val table = toml.getTable(section) ?: continue
            val key = table.keySet().firstOrNull { it.replace('_', '-') == norm } ?: continue
            val spec = when (val raw = table.get(listOf(key))) {
                is String -> raw
                is org.tomlj.TomlTable -> raw.getString("version")
                else -> null
            } ?: return null
            return requirementToDocsVersion(spec)
        }
        return null
    }

    /** "^0.4.1" / "0.4" / "~1.2" / "=1.2.3" → lo que docs.rs entiende. */
    fun requirementToDocsVersion(spec: String): String? {
        val s = spec.trim()
        if (s.isEmpty() || s == "*") return null
        if (s.startsWith("=")) return s.drop(1).trim()
        val nums = s.trimStart('^', '~', ' ').split(',')[0].trim()
        if (!Regex("[0-9]+(\\.[0-9]+){0,2}").matches(nums)) return null
        val parts = nums.split('.')
        return when {
            parts[0] != "0" -> parts[0]                       // 1.2.3 → 1.x
            parts.size >= 2 && parts[1] != "0" -> "0.${parts[1]}" // 0.4.1 → 0.4.x
            else -> nums                                       // 0.0.3: exacta
        }
    }

    /** "macroquad::shapes::draw_circle" → ["shapes", "draw_circle"]. */
    fun itemPath(crateIdent: String, item: String): List<String> {
        val parts = item.trim().removeSuffix("()").removeSuffix("!")
            .split("::").map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.firstOrNull() == crateIdent) parts.drop(1) else parts
    }

    sealed interface Resolved {
        data class Page(val href: String) : Resolved
        data class Ambiguous(val paths: List<String>) : Resolved
        data object None : Resolved
    }

    private val allLink = Regex("<li><a href=\"([^\"]+)\">(.*?)</a></li>")

    /** Busca [item] en el all.html de docs.rs (ruta completa o solo el nombre). */
    fun resolveItem(allHtml: String, crateIdent: String, item: String): Resolved {
        val path = itemPath(crateIdent, item)
        if (path.isEmpty()) return Resolved.None
        val links = allLink.findAll(allHtml).map { decode(it.groupValues[2].replace(Regex("<[^>]+>"), "")) to it.groupValues[1] }.toList()
        val full = path.joinToString("::")
        links.firstOrNull { it.first == full }?.let { return Resolved.Page(it.second) }
        // re-exportado (prelude::draw_circle) o sin módulo: por el último nombre
        val name = path.last()
        for (ignoreCase in listOf(false, true)) {
            val hits = links.filter { it.first.substringAfterLast("::").equals(name, ignoreCase) }
            if (hits.size == 1) return Resolved.Page(hits[0].second)
            if (hits.size > 1) {
                // prelude::X o modulo::X: preferí la que comparte el módulo pedido
                val sameModule = hits.filter { path.size > 1 && ("::" + it.first).endsWith("::" + path[path.size - 2] + "::" + it.first.substringAfterLast("::")) }
                if (sameModule.size == 1) return Resolved.Page(sameModule[0].second)
                return Resolved.Ambiguous(hits.map { it.first }.take(12))
            }
        }
        return Resolved.None
    }

    /** Texto de una página de rustdoc: firma y explicación, sin menús ni impls de traits. */
    fun pageText(html: String): String {
        var s = html
        val start = s.indexOf("id=\"main-content\"")
        if (start < 0) return "docs.rs no tiene documentación armada para esta versión (puede que haya fallado la compilación de los docs)."
        s = s.substring(s.indexOf('>', start) + 1)
        // fuera: implementaciones de traits automáticas y genéricas (larguísimas)
        for (id in listOf("trait-implementations", "synthetic-implementations", "blanket-implementations")) {
            val cut = s.indexOf("<h2 id=\"$id\"")
            if (cut >= 0) s = s.substring(0, cut)
        }
        s = s.substringBefore("</section>")
        s = removeBlocks(s, "<div class=\"docblock scraped-example-list\"", "div")
        s = s
            .replace(Regex("(?s)<(script|style|button|rustdoc-toolbar)\\b.*?</\\1>"), "")
            .replace(Regex("(?s)<summary class=\"hideme\">.*?</summary>"), "")
            .replace(Regex("(?s)<span class=\"sub-heading\">.*?</span>"), "")
            .replace(Regex("(?s)<span data-nosnippet>.*?</span>"), "")
            .replace(Regex("(?s)<a class=\"(src|anchor|tooltip)[^\"]*\"[^>]*>.*?</a>"), "")
            .replace("<wbr>", "")
            .replace("§", "")
            .replace(Regex("<(h[1-6])\\b[^>]*>"), "\n\n## ")
            .replace(Regex("<li\\b[^>]*>"), "\n- ")
            .replace(Regex("</?(p|div|pre|br|section|details|summary|h[1-6]|ul|ol|dl|dt|dd|table|tr)\\b[^>]*>"), "\n")
            .replace(Regex("<[^>]+>"), "")
        s = decode(s)
            .lines().joinToString("\n") { it.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
        return if (s.length <= MAX_CHARS) s else s.take(MAX_CHARS) + "\n… (recortado)"
    }

    /** Saca cada bloque `<tag ...>…</tag>` que empieza con [open], respetando anidados. */
    internal fun removeBlocks(html: String, open: String, tag: String): String {
        val sb = StringBuilder(html)
        while (true) {
            val start = sb.indexOf(open)
            if (start < 0) return sb.toString()
            var depth = 0
            var i = start
            var end = sb.length
            val openTag = Regex("<$tag\\b|</$tag>")
            while (true) {
                val m = openTag.find(sb, i) ?: break
                if (m.value.startsWith("</")) depth-- else depth++
                i = m.range.last + 1
                if (depth == 0) { end = i; break }
            }
            sb.delete(start, end)
        }
    }

    private fun decode(s: String): String = s
        .replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&#34;", "\"")
        .replace(Regex("&#(x?)([0-9a-fA-F]+);")) { m ->
            val code = if (m.groupValues[1].isEmpty()) m.groupValues[2].toIntOrNull() else m.groupValues[2].toIntOrNull(16)
            code?.let { String(Character.toChars(it)) } ?: m.value
        }
        .replace("&amp;", "&")

    /** Lo que se le manda al modelo por página (las capas gratis tienen pocos tokens). */
    const val MAX_CHARS = 6_000
}
