package dev.rustdroid.ide.ai

import dev.rustdroid.ide.util.tr
import dev.rustdroid.ide.model.Diagnostic
import dev.rustdroid.ide.model.FileNode
import dev.rustdroid.ide.runtime.LiveDiagnostic
import dev.rustdroid.ide.util.Fs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.File

/**
 * R4A: herramientas de la IA sobre el proyecto abierto.
 * Fase 2: leer (archivos dentro del proyecto, nunca afuera; Problems; lo
 * que hay abierto en el editor, incluido el texto sin guardar).
 * Fase 3: escribir. Cada cambio devuelve un [Change] con el contenido de
 * antes, para que el chat muestre una tarjeta con "Deshacer".
 * Fase 4: compilar (cargo check) y ejecutar (cargo run) en una copia.
 * Crear proyectos NO va acá: eso es del chat de Inicio ([HomeTools]).
 */
class ProjectTools(
    val bridge: Bridge,
    /** Las charlas del proyecto (read_chat); null = no se ofrecen esas herramientas. */
    private val history: ChatHistory? = null,
    /** R4A (auditoría 2, S1): cambios de la IA en cómo se compila, sin aprobar. */
    private val guard: BuildGuard = BuildGuard(bridge.projectDir, null),
    /** R4A: crates.io y docs.rs (sin clave); null = no se ofrecen esas herramientas. */
    private val docs: CrateDocs? = null,
) : ChatTools {

    /** En modo Plan: mirar, compilar para ver errores y leer charlas; nada que cambie archivos. */
    override val planTools = setOf(
        "list_files", "read_file", "search_text", "get_problems", "get_editor_state",
        "cargo_check", "list_chats", "read_chat", "search_crates", "read_docs",
    )

    /** Lo que las herramientas necesitan del editor. */
    interface Bridge {
        val projectDir: File
        /** Árbol del proyecto (sin target/ ni .git). */
        fun tree(): List<FileNode>
        /** Texto en el editor si el archivo está abierto (puede no estar guardado). */
        fun bufferText(relativePath: String): String?
        fun activeFile(): String?
        fun unsavedFiles(): List<String>
        /** Problems de la última ejecución (▶). */
        fun runProblems(): List<Diagnostic>
        /** Errores en vivo (cargo check mientras se escribe). */
        fun liveProblems(): List<LiveDiagnostic>
        /**
         * La IA (o Deshacer) cambió un archivo en disco: el editor lo
         * recarga si está abierto ([content] null = se borró).
         */
        fun onExternalWrite(relativePath: String, content: String?)
        /** Fase 4: cargo check ahora mismo. null = no hay toolchain instalada. */
        suspend fun cargoCheck(offline: Boolean = false): dev.rustdroid.ide.runtime.LiveResult?
        /** Fase 4: cargo run (sin stdin). null = no hay toolchain instalada. */
        suspend fun runProgram(onLine: (String) -> Unit): dev.rustdroid.ide.model.RunResult?
        fun isGame(): Boolean
    }

    /**
     * Un cambio hecho por la IA. [before] null = el archivo no existía;
     * [after] null = se borró. [isDir] = carpeta creada.
     */
    data class Change(
        val projectDir: File,
        val path: String,
        val before: String?,
        val after: String?,
        val isDir: Boolean = false,
        /**
         * R4A: carpeta borrada — lo que tenía, para Deshacer. Rutas relativas al
         * proyecto; las que terminan en "/" son carpetas (vacías o no).
         */
        val removed: Map<String, String>? = null,
    )

    /**
     * Resultado para el modelo + una línea corta para mostrar en el chat.
     * [change]: se puede deshacer. [newProjectRef]: proyecto creado (botón Abrir).
     */
    data class Outcome(
        val result: String,
        val summary: String,
        val change: Change? = null,
        val newProjectRef: String? = null,
    )

    private val json = Json { ignoreUnknownKeys = true }

    override val definitions: JsonArray = buildJsonArray {
        tool(
            "list_files",
            "Lista los archivos y carpetas del proyecto abierto (rutas relativas a la raíz). Las carpetas terminan en /.",
        )
        tool(
            "read_file",
            "Lee un archivo de texto del proyecto. Si está abierto en el editor devuelve lo que se ve, aunque no esté guardado.",
            "path" to "Ruta relativa a la raíz del proyecto, por ejemplo src/main.rs",
        )
        tool(
            "search_text",
            "Busca un texto (sin distinguir mayúsculas) en los archivos de código del proyecto. Devuelve ruta:línea: contenido.",
            "query" to "Texto a buscar",
        )
        tool(
            "get_problems",
            "Errores y advertencias del compilador: los de la última ejecución y los que se detectan mientras el usuario escribe.",
        )
        tool(
            "get_editor_state",
            "Qué archivo está mirando el usuario en el editor y qué archivos tienen cambios sin guardar.",
        )
        // ---- charlas anteriores del proyecto ----
        tool(
            "list_chats",
            "Lista las OTRAS charlas de este proyecto (id, título, fecha, cantidad de mensajes), por si el usuario se refiere a algo que hablaron antes.",
        )
        tool(
            "read_chat",
            "Lee el texto de otra charla de este proyecto (usá un id de list_chats).",
            "id" to "Id de la charla",
        )
        // ---- internet, solo lectura: crates.io y docs.rs ----
        if (docs != null) {
            tool(
                "search_crates",
                "Busca crates en crates.io (necesita internet). Devuelve hasta 8: nombre, versión más nueva, descargas y descripción. Usalo para elegir un crate o ver cuál es su última versión.",
                "query" to "Qué buscar, por ejemplo \"json\" o \"macroquad\"",
            )
            tool(
                "read_docs",
                "Lee la documentación de un crate en docs.rs (necesita internet), en la versión que usa el proyecto (Cargo.lock / Cargo.toml) o la última. Sin item: la portada del crate (módulos y explicación). Con item: la página de ese módulo, struct, función, trait o macro, con su firma. Usalo antes de adivinar una API que no conocés bien.",
                "crate" to "Nombre del crate, por ejemplo macroquad",
                "item" to "Opcional (\"\" = portada): ruta o nombre, por ejemplo shapes::draw_circle, Vec2 o window",
            )
        }
        // ---- fase 4: compilar y probar ----
        tool(
            "cargo_check",
            "Compila el proyecto (cargo check) y devuelve los errores y advertencias. Usalo SIEMPRE después de cambiar código, y corregí hasta que no haya errores. Si agregaste dependencias, las baja (puede tardar).",
        )
        tool(
            "run_program",
            "Ejecuta el programa (cargo run, sin entrada del teclado, máximo 2 minutos) y devuelve lo que imprime. No sirve para juegos de macroquad: esos los abre el usuario con ▶.",
        )
        // ---- fase 3: escribir ----
        tool(
            "write_file",
            "Crea un archivo o reemplaza TODO su contenido. Crea las carpetas que falten. Para cambios chicos en un archivo grande usá edit_file.",
            "path" to "Ruta relativa a la raíz del proyecto, por ejemplo src/juego.rs",
            "content" to "Contenido completo del archivo",
        )
        tool(
            "edit_file",
            "Reemplaza un fragmento exacto de un archivo por otro. old_text tiene que aparecer UNA sola vez, copiado tal cual (con espacios y saltos de línea).",
            "path" to "Ruta relativa a la raíz del proyecto",
            "old_text" to "Texto exacto que hay ahora",
            "new_text" to "Texto que lo reemplaza",
        )
        tool(
            "create_folder",
            "Crea una carpeta vacía dentro del proyecto.",
            "path" to "Ruta relativa, por ejemplo assets",
        )
        tool(
            "delete_file",
            "Borra un archivo de texto o una carpeta del proyecto (no imágenes u otros binarios). Antes se le pregunta al usuario: si dice que no, no se borra. El usuario puede deshacerlo.",
            "path" to "Ruta relativa del archivo o la carpeta",
        )
    }

    override suspend fun execute(name: String, arguments: String): Outcome {
        val args = runCatching { json.parseToJsonElement(arguments).jsonObject }.getOrNull() ?: JsonObject(emptyMap())
        fun arg(key: String) = args[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        // sin trim: el contenido de un archivo se escribe tal cual
        fun raw(key: String) = args[key]?.jsonPrimitive?.contentOrNull
        return try {
            when (name) {
                "list_files" -> listFiles()
                "read_file" -> readFile(arg("path"))
                "search_text" -> search(arg("query"))
                "get_problems" -> problems()
                "get_editor_state" -> editorState()
                "write_file" -> writeFile(arg("path"), raw("content"))
                "edit_file" -> editFile(arg("path"), raw("old_text"), raw("new_text"))
                "create_folder" -> createFolder(arg("path"))
                "delete_file" -> deleteFile(arg("path"))
                "list_chats" -> listChats()
                "read_chat" -> readChat(arg("id"))
                "cargo_check" -> cargoCheck()
                "run_program" -> runProgram()
                "search_crates" -> searchCrates(arg("query"))
                "read_docs" -> readDocs(arg("crate"), arg("item"))
                else -> Outcome("Error: la herramienta '$name' no existe.", tr("Asked for an unknown tool ($name)", "Pidió una herramienta desconocida ($name)"))
            }
        } catch (e: Exception) {
            Outcome("Error: ${e.message ?: e}", tr("$name failed: ${e.message ?: e}", "Falló $name: ${e.message ?: e}"))
        }
    }

    // ---------------- herramientas ----------------

    private suspend fun searchCrates(query: String): Outcome {
        val d = docs ?: return Outcome("Error: la herramienta 'search_crates' no existe.", tr("Asked for an unknown tool (search_crates)", "Pidió una herramienta desconocida (search_crates)"))
        if (query.isEmpty()) return Outcome("Error: falta 'query'.", tr("Tried to search crates without saying what", "Quiso buscar crates sin decir qué"))
        return try {
            Outcome(d.search(query), tr("Searched crates.io: $query", "Buscó en crates.io: $query"))
        } catch (e: java.io.IOException) {
            Outcome(offline("crates.io", e), tr("Couldn't reach crates.io (no internet?)", "No pudo entrar a crates.io (¿sin internet?)"))
        }
    }

    private suspend fun readDocs(crate: String, item: String): Outcome {
        val d = docs ?: return Outcome("Error: la herramienta 'read_docs' no existe.", tr("Asked for an unknown tool (read_docs)", "Pidió una herramienta desconocida (read_docs)"))
        val name = crate.trim().substringBefore("::")
        if (!Regex("[A-Za-z0-9_-]{1,64}").matches(name)) {
            return Outcome("Error: falta 'crate' (o el nombre no es válido).", tr("Tried to read docs without saying which crate", "Quiso leer docs sin decir de qué crate"))
        }
        val version = withContext(Dispatchers.IO) {
            val dir = bridge.projectDir
            val toml = bridge.bufferText("Cargo.toml") ?: runCatching { File(dir, "Cargo.toml").readText() }.getOrNull()
            val lock = runCatching { File(dir, "Cargo.lock").takeIf { it.isFile }?.readText() }.getOrNull()
            DocsText.projectVersion(toml, lock, name)
        } ?: "latest"
        val label = if (item.isEmpty()) "$name $version" else "$name $version · $item"
        return try {
            val (url, text) = d.read(name, version, item)
            Outcome("Fuente: $url\n\n$text", tr("Read the docs: $label", "Leyó la documentación: $label"))
        } catch (e: CrateDocs.NotFound) {
            Outcome("Error: ${e.message}", tr("Docs not found: $label", "No encontró la documentación: $label"))
        } catch (e: java.io.IOException) {
            Outcome(offline("docs.rs", e), tr("Couldn't reach docs.rs (no internet?)", "No pudo entrar a docs.rs (¿sin internet?)"))
        }
    }

    private fun offline(site: String, e: Exception) =
        "Error: no se pudo conectar con $site (${e.message ?: e.javaClass.simpleName}). " +
            "Puede que el celular no tenga internet. Seguí con lo que sabés y avisale al usuario que no pudiste verificarlo."

    private suspend fun listFiles(): Outcome {
        val nodes = withContext(Dispatchers.IO) { bridge.tree() }
        val lines = nodes.take(MAX_LIST).map { if (it.isDirectory) it.relativePath + "/" else it.relativePath }
        val more = if (nodes.size > MAX_LIST) "\n… y ${nodes.size - MAX_LIST} más" else ""
        val text = if (lines.isEmpty()) "(el proyecto está vacío)" else lines.joinToString("\n") + more
        return Outcome(text, nodes.count { !it.isDirectory }.let { tr("Looked at the file list ($it)", "Miró la lista de archivos ($it)") })
    }

    private suspend fun readFile(path: String): Outcome {
        if (path.isBlank()) return Outcome("Error: falta 'path'.", tr("Tried to read a file without saying which", "Quiso leer un archivo sin decir cuál"))
        // R4A (auditoría M3): ruta normalizada y, siguiendo symlinks, dentro del proyecto
        val rel = Fs.normalizeRelative(path)
        val f = withContext(Dispatchers.IO) { Fs.resolveInside(bridge.projectDir, rel) }
        bridge.bufferText(rel)?.let { return Outcome(clip(it), tr("Read $rel", "Leyó $rel")) }
        val text = withContext(Dispatchers.IO) {
            if (!f.isFile) return@withContext null
            if (f.length() > MAX_FILE_BYTES) return@withContext "Error: el archivo es muy grande (${f.length() / 1024} KB)."
            val bytes = f.readBytes()
            if (bytes.any { it == 0.toByte() }) "Error: '$rel' no es un archivo de texto." else String(bytes)
        } ?: return Outcome("Error: no existe el archivo '$rel'.", tr("Looked for $rel (not found)", "Buscó $rel (no existe)"))
        return Outcome(clip(text), tr("Read $rel", "Leyó $rel"))
    }

    private suspend fun search(query: String): Outcome {
        if (query.isEmpty()) return Outcome("Error: falta 'query'.", tr("Tried to search without saying what", "Quiso buscar sin decir qué"))
        val hits = withContext(Dispatchers.IO) {
            val out = mutableListOf<String>()
            val root = bridge.projectDir
            for (node in bridge.tree()) {
                if (node.isDirectory || !isCode(node.relativePath)) continue
                // una carpeta enlazada (symlink) puede apuntar fuera del proyecto
                if (runCatching { Fs.requireInside(root, node.file) }.isFailure) continue
                val text = bridge.bufferText(node.relativePath)
                    ?: runCatching { if (node.file.length() <= MAX_FILE_BYTES) node.file.readText() else null }.getOrNull()
                    ?: continue
                text.lineSequence().forEachIndexed { i, line ->
                    if (out.size < MAX_HITS && line.contains(query, ignoreCase = true)) {
                        out += "${node.relativePath}:${i + 1}: ${line.trim().take(200)}"
                    }
                }
                if (out.size >= MAX_HITS) break
            }
            out
        }
        val text = if (hits.isEmpty()) "Sin resultados para \"$query\"." else hits.joinToString("\n")
        return Outcome(text, tr("Searched for “$query” (${hits.size} result${if (hits.size == 1) "" else "s"})", "Buscó «$query» (${hits.size} resultado${if (hits.size == 1) "" else "s"})"))
    }

    private fun problems(): Outcome {
        val run = bridge.runProblems()
        val live = bridge.liveProblems()
        val sb = StringBuilder()
        if (live.isNotEmpty()) {
            sb.appendLine("Errores en vivo (cargo check del texto actual):")
            live.forEach { d ->
                sb.append("- ").append(if (d.isError) "error" else "warning")
                d.code?.let { sb.append(" [").append(it).append("]") }
                sb.append(" ${d.file}:${d.lineStart}:${d.colStart}: ${d.message}")
                d.label?.let { sb.append(" (").append(it).append(")") }
                sb.appendLine()
                d.notes.forEach { sb.appendLine("    $it") }
            }
        }
        if (run.isNotEmpty()) {
            sb.appendLine("Problems de la última ejecución:")
            run.forEach { d ->
                sb.append("- ").append(d.severity.name.lowercase())
                d.code?.let { sb.append(" [").append(it).append("]") }
                d.file?.let { sb.append(" $it:${d.line ?: "?"}:${d.col ?: "?"}") }
                sb.appendLine(": ${d.message}")
            }
        }
        val errors = live.count { it.isError } + run.count { it.severity == dev.rustdroid.ide.model.Severity.ERROR }
        val warnings = live.count { !it.isError } + run.count { it.severity == dev.rustdroid.ide.model.Severity.WARNING }
        if (sb.isEmpty()) sb.append("No hay errores ni advertencias.")
        return Outcome(clip(sb.toString()), tr("Checked Problems ($errors errors, $warnings warnings)", "Revisó Problems ($errors errores, $warnings advertencias)"))
    }

    private fun editorState(): Outcome {
        val active = bridge.activeFile()
        val unsaved = bridge.unsavedFiles()
        val text = buildString {
            appendLine("Archivo abierto: ${active ?: "(ninguno)"}")
            appendLine("Sin guardar: ${if (unsaved.isEmpty()) "(ninguno)" else unsaved.joinToString(", ")}")
        }
        return Outcome(text, tr("Checked which file you have open", "Miró qué archivo tenés abierto"))
    }

    // ---------------- charlas anteriores ----------------

    private fun listChats(): Outcome {
        val h = history ?: return Outcome("No hay charlas guardadas.", tr("Looked at the chats (none)", "Miró las charlas (no hay)"))
        val others = h.chats().filter { it.id != h.currentChatId() }
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
        val text = if (others.isEmpty()) "No hay otras charlas en este proyecto."
        else others.joinToString("\n") { "${it.id} · ${fmt.format(java.util.Date(it.updatedAt))} · ${it.messages} mensajes · ${it.title.take(80)}" }
        return Outcome(text, tr("Looked at the other chats (${others.size})", "Miró las otras charlas (${others.size})"))
    }

    private fun readChat(id: String): Outcome {
        val h = history ?: return Outcome("Error: no hay charlas guardadas.", tr("Tried to read a chat (there are none)", "Quiso leer una charla (no hay)"))
        val text = h.transcript(id) ?: return Outcome("Error: no existe la charla '$id'. Usá list_chats.", tr("Tried to read a chat that does not exist", "Quiso leer una charla que no existe"))
        val title = h.chats().firstOrNull { it.id == id }?.title.orEmpty().take(40)
        return Outcome(clip(text), tr("Read the chat “$title”", "Leyó la charla «$title»"))
    }

    // ---------------- fase 4: compilar y probar ----------------

    // ---------------- R4A (auditoría M4): permiso antes de correr código de afuera ----------------

    /**
     * Le pregunta al usuario en el chat (Permitir / No). Lo pone [ChatSession];
     * null (por ejemplo en tests) = no se permite.
     */
    var approver: (suspend (Ask) -> Boolean)? = null

    /** R4A: Opciones → IA → «Preguntar antes de borrar archivos». Las carpetas preguntan siempre. */
    var askBeforeDelete: Boolean = true

    /** R4A: lo que la IA pide permiso para hacer; el chat arma el texto (en el idioma de la app). */
    sealed interface Ask {
        /** Compilar con cambios en [files] (Cargo.toml, build.rs…); [newCrates] = crates nuevas en Cargo.toml. */
        data class Build(val files: List<String>, val newCrates: List<String>) : Ask
        /** Correr el programa (cargo run). */
        data object Run : Ask
        /** Borrar [path]; si es carpeta, con [fileCount] archivos adentro. */
        data class Delete(val path: String, val isDir: Boolean, val fileCount: Int = 0) : Ask
    }

    /** Modo Plan: cargo_check sin internet (no baja ni compila crates nuevas). */
    var planMode: Boolean = false

    private var runApproved = false

    private suspend fun ask(what: Ask): Boolean = approver?.invoke(what) ?: false

    /**
     * R4A (auditoría 2, S1): si la IA cambió algo que decide qué código corre
     * al compilar ([BuildGuard]), pregunta antes. null = se puede compilar;
     * si no, lo que se le contesta a la IA.
     */
    private suspend fun buildApproval(): Outcome? {
        val pending = withContext(Dispatchers.IO) { guard.pending() }
        if (pending.isEmpty()) return null
        val files = pending.joinToString(", ")
        val crates = withContext(Dispatchers.IO) { guard.newCrates() }
        if (ask(Ask.Build(pending, crates))) {
            withContext(Dispatchers.IO) { guard.approve() }
            return null
        }
        return Outcome(
            "El usuario NO permitió compilar con los cambios en $files. No se compiló. Explicale qué hacen esos cambios, o que los deshaga con las tarjetas del chat.",
            tr("Did not build: you did not allow the changes in $files", "No compiló: no permitiste los cambios en $files"),
        )
    }

    private suspend fun cargoCheck(): Outcome {
        buildApproval()?.let { return it }
        // en modo Plan, sin internet
        val r = bridge.cargoCheck(planMode) ?: return Outcome(
            "Error: la toolchain de Rust no está instalada.", tr("Could not build (the toolchain is missing)", "No pudo compilar (falta la toolchain)"),
        )
        val errors = r.diagnostics.count { it.isError }
        val warnings = r.diagnostics.size - errors
        val sb = StringBuilder()
        r.diagnostics.forEach { d ->
            sb.append(if (d.isError) "error" else "warning")
            d.code?.let { sb.append("[").append(it).append("]") }
            sb.append(" ${d.file}:${d.lineStart}:${d.colStart}: ${d.message}")
            d.label?.let { sb.append(" (").append(it).append(")") }
            sb.appendLine()
            d.notes.forEach { sb.appendLine("    $it") }
        }
        // cargo falló sin diagnósticos (Cargo.toml roto, crate que no existe, sin internet…)
        if (!r.success && errors == 0) {
            sb.appendLine("cargo falló:")
            r.stderrTail.filter { it.isNotBlank() }.takeLast(20).forEach { sb.appendLine(it) }
            return Outcome(clip(sb.toString()), tr("Built: cargo failed (see the chat)", "Compiló: cargo falló (mirá el chat)"))
        }
        if (sb.isEmpty()) sb.append("Compila sin errores ni advertencias.")
        val summary = when {
            errors > 0 -> tr("Built: $errors error${if (errors == 1) "" else "s"}, $warnings warning${if (warnings == 1) "" else "s"}", "Compiló: $errors error${if (errors == 1) "" else "es"}, $warnings advertencia${if (warnings == 1) "" else "s"}")
            warnings > 0 -> tr("Built fine ($warnings warning${if (warnings == 1) "" else "s"})", "Compiló bien ($warnings advertencia${if (warnings == 1) "" else "s"})")
            else -> tr("Built fine ✓", "Compiló bien ✓")
        }
        return Outcome(clip(sb.toString()), summary)
    }

    private suspend fun runProgram(): Outcome {
        if (bridge.isGame()) return Outcome(
            "Es un juego de macroquad: no se puede ejecutar desde acá. Pedile al usuario que toque ▶ para verlo.",
            tr("It is a game: open it yourself with ▶", "Es un juego: lo abrís vos con ▶"),
        )
        buildApproval()?.let { return it }
        if (!runApproved) {
            if (!ask(Ask.Run)) {
                return Outcome("El usuario no permitió ejecutar el programa. No lo vuelvas a pedir en este pedido.", tr("You did not let it run the program", "No le permitiste ejecutar el programa"))
            }
            runApproved = true
        }
        val out = ArrayList<String>()
        val result = kotlinx.coroutines.withTimeoutOrNull(RUN_TIMEOUT_MS) {
            bridge.runProgram { line -> synchronized(out) { out += line; if (out.size > 300) out.removeAt(0) } }
        }
        val lines = synchronized(out) { out.toList() }
        val text = buildString {
            when {
                result == null -> append("Se cortó a los 2 minutos (¿espera entrada del teclado o tiene un loop infinito?).\n")
                else -> append("Terminó con código ${result.exitCode}.\n")
            }
            append("Salida:\n")
            append(lines.joinToString("\n").ifBlank { "(no imprimió nada)" })
        }
        val summary = when {
            result == null -> tr("Ran the program (stopped after 2 min)", "Ejecutó el programa (se cortó a los 2 min)")
            result.success -> tr("Ran the program ✓", "Ejecutó el programa ✓")
            else -> tr("Ran the program: it failed (code ${result.exitCode})", "Ejecutó el programa: falló (código ${result.exitCode})")
        }
        return Outcome(clip(text), summary)
    }

    // ---------------- fase 3: escribir ----------------

    /** Ruta segura dentro del proyecto; null + mensaje si no se puede escribir ahí. */
    private fun target(path: String): Pair<String, File> {
        if (path.isBlank()) throw IllegalArgumentException("falta 'path'")
        // R4A (auditoría M3): "././.git/x" ya no esquiva el chequeo de abajo,
        // y un symlink no deja escribir ni borrar fuera del proyecto
        val rel = Fs.normalizeRelative(path)
        val top = rel.substringBefore('/')
        if (top == "target" || top == ".git") throw IllegalArgumentException("no se escribe en $top/")
        return rel to Fs.resolveInside(bridge.projectDir, rel)
    }

    /** Lo que hay ahora: el texto del editor si está abierto, si no el disco. */
    private suspend fun current(rel: String, f: File): String? =
        bridge.bufferText(rel) ?: withContext(Dispatchers.IO) {
            if (!f.isFile) return@withContext null
            // R4A (auditoría M7): un binario (imagen, sonido…) leído como texto
            // queda roto si se lo pisa o si Deshacer lo vuelve a escribir.
            // write/edit/delete pasan todos por acá: no se tocan binarios.
            val head = f.inputStream().use { input ->
                val buf = ByteArray(8192)
                buf.copyOf(maxOf(0, input.read(buf)))
            }
            if (head.any { it == 0.toByte() }) {
                throw java.io.IOException("'$rel' es un archivo binario (imagen, sonido…); la IA no lo cambia ni lo borra. Pedile al usuario que lo haga desde Files.")
            }
            f.readText()
        }

    private suspend fun writeFile(path: String, content: String?): Outcome {
        if (content == null) return Outcome("Error: falta 'content'.", tr("Tried to write a file with no content", "Quiso escribir un archivo sin contenido"))
        if (content.length > MAX_WRITE_CHARS) return Outcome("Error: contenido demasiado largo.", tr("Tried to write a huge file", "Quiso escribir un archivo enorme"))
        val (rel, f) = target(path)
        if (f.isDirectory) return Outcome("Error: '$rel' es una carpeta.", tr("Tried to write over the folder $rel", "Quiso escribir sobre la carpeta $rel"))
        val before = current(rel, f)
        if (before == content) return Outcome("Sin cambios: '$rel' ya tenía ese contenido.", tr("$rel was already like that", "$rel ya estaba así"))
        withContext(Dispatchers.IO) { guard.beforeAiWrite(rel); f.parentFile?.mkdirs(); Fs.writeAtomic(f, content) }
        bridge.onExternalWrite(rel, content)
        val summary = if (before == null) tr("Created $rel (${lineCount(content)} lines)", "Creó $rel (${lineCount(content)} líneas)") else tr("Changed $rel (${diffStat(before, content)})", "Cambió $rel (${diffStat(before, content)})")
        return Outcome("Listo: '$rel' guardado.", summary, Change(bridge.projectDir, rel, before, content))
    }

    private suspend fun editFile(path: String, old: String?, new: String?): Outcome {
        if (old.isNullOrEmpty() || new == null) return Outcome("Error: faltan 'old_text' o 'new_text'.", tr("Tried to edit without saying what", "Quiso editar sin decir qué"))
        val (rel, f) = target(path)
        val before = current(rel, f) ?: return Outcome("Error: no existe '$rel'.", tr("Tried to edit $rel (not found)", "Quiso editar $rel (no existe)"))
        var count = 0
        var at = before.indexOf(old)
        while (at >= 0 && count < 2) { count++; at = before.indexOf(old, at + 1) }
        if (count == 0) return Outcome(
            "Error: old_text no aparece en '$rel'. Leelo de nuevo con read_file y copiá el fragmento exacto.",
            tr("Could not find the text to change in $rel", "No encontró el fragmento a cambiar en $rel"),
        )
        if (count > 1) return Outcome(
            "Error: old_text aparece más de una vez en '$rel'. Agregá más líneas alrededor para que sea único.",
            tr("The text appears more than once in $rel", "El fragmento aparece más de una vez en $rel"),
        )
        val after = before.replace(old, new)
        withContext(Dispatchers.IO) { guard.beforeAiWrite(rel); Fs.writeAtomic(f, after) }
        bridge.onExternalWrite(rel, after)
        return Outcome("Listo: '$rel' editado.", tr("Changed $rel (${diffStat(before, after)})", "Cambió $rel (${diffStat(before, after)})"), Change(bridge.projectDir, rel, before, after))
    }

    private suspend fun createFolder(path: String): Outcome {
        val (rel, f) = target(path)
        if (f.exists()) return Outcome("Ya existe '$rel'.", tr("The folder $rel already existed", "La carpeta $rel ya existía"))
        withContext(Dispatchers.IO) { if (!f.mkdirs()) throw java.io.IOException("no se pudo crear '$rel'") }
        bridge.onExternalWrite(rel, null)
        return Outcome("Listo: carpeta '$rel' creada.", tr("Created the folder $rel/", "Creó la carpeta $rel/"), Change(bridge.projectDir, rel, null, null, isDir = true))
    }

    private suspend fun deleteFile(path: String): Outcome {
        val (rel, f) = target(path)
        if (rel == "Cargo.toml") return Outcome("Error: no se puede borrar el Cargo.toml del proyecto.", tr("Tried to delete Cargo.toml (not allowed)", "Quiso borrar Cargo.toml (no se permite)"))
        if (f.isDirectory) return deleteFolder(rel, f)
        val before = current(rel, f) ?: return Outcome("Error: no existe '$rel'.", tr("Tried to delete $rel (not found)", "Quiso borrar $rel (no existe)"))
        if (askBeforeDelete && !ask(Ask.Delete(rel, isDir = false))) return deleteRefused(rel)
        withContext(Dispatchers.IO) { guard.beforeAiWrite(rel); if (!f.delete()) throw java.io.IOException("no se pudo borrar '$rel'") }
        bridge.onExternalWrite(rel, null)
        return Outcome("Listo: '$rel' borrado.", tr("Deleted $rel", "Borró $rel"), Change(bridge.projectDir, rel, before, null))
    }

    /** R4A: borrar una carpeta, siempre con permiso; guarda lo que tenía para Deshacer. */
    private suspend fun deleteFolder(rel: String, dir: File): Outcome {
        if (rel.isEmpty() || rel == "src") return Outcome(
            "Error: no se puede borrar '${rel.ifEmpty { "." }}' entero. Borrá los archivos de a uno.",
            tr("Tried to delete ${rel.ifEmpty { "the project" }} (not allowed)", "Quiso borrar ${rel.ifEmpty { "el proyecto" }} (no se permite)"),
        )
        val removed = LinkedHashMap<String, String>()
        var size = 0L
        withContext(Dispatchers.IO) {
            dir.walkTopDown().onEnter { !java.nio.file.Files.isSymbolicLink(it.toPath()) }.forEach { f ->
                if (java.nio.file.Files.isSymbolicLink(f.toPath())) throw java.io.IOException(
                    "'$rel' tiene un acceso directo (symlink); pedile al usuario que la borre desde Files.",
                )
                val r = f.relativeTo(bridge.projectDir).invariantSeparatorsPath
                if (f.isDirectory) { removed["$r/"] = ""; return@forEach }
                val text = current(r, f) ?: ""
                size += text.length
                if (size > 1_500_000) throw java.io.IOException(
                    "la carpeta '$rel' es muy grande para poder deshacerlo; pedile al usuario que la borre desde Files.",
                )
                removed[r] = text
            }
        }
        val files = removed.keys.filterNot { it.endsWith("/") }
        if (!ask(Ask.Delete(rel, isDir = true, fileCount = files.size))) return deleteRefused(rel)
        withContext(Dispatchers.IO) {
            files.forEach { guard.beforeAiWrite(it) }
            if (!Fs.deleteRecursively(dir)) throw java.io.IOException("no se pudo borrar '$rel'")
        }
        files.forEach { bridge.onExternalWrite(it, null) }
        val n = "${files.size} archivo${if (files.size == 1) "" else "s"}"
        return Outcome(
            "Listo: carpeta '$rel' borrada ($n).",
            tr("Deleted the folder $rel/ ($n)", "Borró la carpeta $rel/ ($n)"),
            Change(bridge.projectDir, rel, null, null, isDir = true, removed = removed),
        )
    }

    private fun deleteRefused(rel: String) = Outcome(
        "El usuario no quiso borrarlo: '$rel' sigue ahí. No lo vuelvas a intentar salvo que te lo pida.",
        tr("Did not delete $rel: you said no", "No borró $rel: no quisiste"),
    )

    // ---------------- ayudas ----------------

    private fun lineCount(text: String) = if (text.isEmpty()) 0 else text.count { it == '\n' } + 1

    /** "+3 −1 líneas", contando líneas que aparecen o desaparecen. */
    private fun diffStat(before: String, after: String): String {
        val old = before.lines().groupingBy { it }.eachCount().toMutableMap()
        var added = 0
        for (line in after.lines()) {
            val n = old[line] ?: 0
            if (n > 0) old[line] = n - 1 else added++
        }
        val removed = old.values.sum()
        return "+$added −$removed líneas"
    }

    private fun isCode(path: String): Boolean {
        val ext = path.substringAfterLast('.', "")
        return ext in setOf("rs", "toml", "md", "txt", "json", "yml", "yaml", "cfg", "sh", "wgsl", "glsl") || ext.isEmpty()
    }

    private fun clip(text: String): String =
        if (text.length <= MAX_RESULT_CHARS) text
        else text.take(MAX_RESULT_CHARS) + "\n… (recortado: ${text.length - MAX_RESULT_CHARS} caracteres más)"

    private fun kotlinx.serialization.json.JsonArrayBuilder.tool(
        name: String,
        description: String,
        vararg params: Pair<String, String>,
    ) {
        addJsonObject {
            put("type", "function")
            putJsonObject("function") {
                put("name", name)
                put("description", description)
                putJsonObject("parameters") {
                    put("type", "object")
                    putJsonObject("properties") {
                        params.forEach { (p, desc) ->
                            putJsonObject(p) {
                                put("type", "string")
                                put("description", desc)
                            }
                        }
                    }
                    putJsonArray("required") { params.forEach { add(kotlinx.serialization.json.JsonPrimitive(it.first)) } }
                }
            }
        }
    }

    companion object {
        private const val MAX_LIST = 400
        private const val MAX_HITS = 60
        private const val MAX_FILE_BYTES = 512L * 1024
        /** Lo que se le manda al modelo por herramienta (las capas gratis tienen pocos tokens). */
        private const val MAX_RESULT_CHARS = 24_000
        private const val MAX_WRITE_CHARS = 200_000
        private const val RUN_TIMEOUT_MS = 120_000L
    }
}
