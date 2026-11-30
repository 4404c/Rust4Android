package dev.rustdroid.ide.projects

import androidx.annotation.StringRes
import dev.rustdroid.ide.R

/**
 * R4A: what `New project` can start from. Every template is built with
 * `cargo new` first; then [mainFile] gets the example code and [dependencies]
 * are appended to Cargo.toml. The example code comes in English and Spanish
 * ([code]), following the app language. [needsInternet] = it pulls crates, so
 * the first build downloads them. [files] are written as they are (images in
 * `assets/`).
 */
enum class ProjectTemplate(
    val id: String,
    @StringRes val title: Int,
    @StringRes val description: Int,
    val isLib: Boolean = false,
    val dependencies: String = "",
    private val codeEn: String? = null,
    private val codeEs: String? = null,
) {
    CONSOLE("consola", R.string.tpl_console, R.string.tpl_console_desc),
    INTERACTIVE(
        "interactivo", R.string.tpl_interactive, R.string.tpl_interactive_desc,
        codeEn = INTERACTIVE_MAIN_RS_EN, codeEs = INTERACTIVE_MAIN_RS_ES,
    ),
    GAME(
        "juego", R.string.tpl_game, R.string.tpl_game_desc,
        dependencies = ProjectRepository.GAME_DEPENDENCIES,
        codeEn = GAME_MAIN_RS_EN, codeEs = GAME_MAIN_RS_ES,
    ),
    STRUCTS(
        "structs", R.string.tpl_structs, R.string.tpl_structs_desc,
        codeEn = STRUCTS_MAIN_RS_EN, codeEs = STRUCTS_MAIN_RS_ES,
    ),
    LIBRARY(
        "biblioteca", R.string.tpl_library, R.string.tpl_library_desc, isLib = true,
        codeEn = LIBRARY_LIB_RS_EN, codeEs = LIBRARY_LIB_RS_ES,
    );

    val needsInternet: Boolean get() = dependencies.isNotBlank()
    val mainFile: String get() = if (isLib) "src/lib.rs" else "src/main.rs"

    /** Example code for [mainFile], or null to keep what `cargo new` wrote. */
    fun code(spanish: Boolean): String? = if (spanish) codeEs else codeEn

    /** Extra files (project-relative path → bytes), e.g. the game's image. */
    fun files(spanish: Boolean): Map<String, ByteArray> =
        if (this == GAME) mapOf((if (spanish) "assets/pelota.png" else "assets/ball.png") to ProjectRepository.GAME_BALL_PNG)
        else emptyMap()

    companion object {
        /** Loose match for the AI's `template` argument; unknown → [CONSOLE]. */
        fun fromId(raw: String): ProjectTemplate {
            val s = raw.lowercase()
            return when {
                "jueg" in s || "game" in s || "macroquad" in s -> GAME
                "interac" in s || "stdin" in s -> INTERACTIVE
                "struct" in s || "test" in s -> STRUCTS
                "lib" in s -> LIBRARY
                else -> CONSOLE
            }
        }
    }
}

// ---------------------------------------------------------------- game

private val GAME_MAIN_RS_EN = """
    |use macroquad::prelude::*;
    |
    |// Your game: the ball bounces off the edges and follows your finger.
    |// ▶ builds it and opens it as an app. Back returns to the editor.
    |#[macroquad::main("My game")]
    |async fn main() {
    |    // Images: put them in the project's assets/ folder and load them by
    |    // name. They go inside the APK on their own when you export it.
    |    // set_pc_assets_folder makes the same code work on a PC.
    |    set_pc_assets_folder("assets");
    |    let ball = load_texture("ball.png").await.expect("assets/ball.png is missing");
    |    ball.set_filter(FilterMode::Nearest); // crisp pixel art, no blur
    |
    |    let mut pos = vec2(200.0, 300.0);
    |    let mut vel = vec2(400.0, 500.0);
    |    let radius = 60.0;
    |
    |    loop {
    |        // time since the last frame, with a cap: if the game was paused
    |        // (you went to the code or another app), without the cap the
    |        // ball would "jump" as far as it would have moved in that time
    |        let dt = get_frame_time().min(1.0 / 20.0);
    |        let (width, height) = (screen_width(), screen_height());
    |
    |        pos += vel * dt;
    |        if pos.x < radius { vel.x = vel.x.abs(); }
    |        if pos.x > width - radius { vel.x = -vel.x.abs(); }
    |        if pos.y < radius { vel.y = vel.y.abs(); }
    |        if pos.y > height - radius { vel.y = -vel.y.abs(); }
    |        // keep it on screen if the size changes (when you rotate the phone)
    |        pos.x = pos.x.min(width - radius).max(radius);
    |        pos.y = pos.y.min(height - radius).max(radius);
    |
    |        // touch the screen to move the ball
    |        for touch in touches() {
    |            pos = touch.position;
    |        }
    |
    |        clear_background(Color::from_rgba(30, 28, 40, 255));
    |        // the image, the size of the ball and centered on pos
    |        draw_texture_ex(
    |            &ball,
    |            pos.x - radius,
    |            pos.y - radius,
    |            WHITE,
    |            DrawTextureParams { dest_size: Some(vec2(radius * 2.0, radius * 2.0)), ..Default::default() },
    |        );
    |        draw_text("Hello from R4A", 40.0, 120.0, 80.0, WHITE);
    |        next_frame().await
    |    }
    |}
    |""".trimMargin()

private val GAME_MAIN_RS_ES = """
    |use macroquad::prelude::*;
    |
    |// Tu juego: la pelota rebota en los bordes y sigue tu dedo.
    |// ▶ lo compila y lo abre como app. Atrás vuelve al editor.
    |#[macroquad::main("Mi juego")]
    |async fn main() {
    |    // Imágenes: ponelas en la carpeta assets/ del proyecto y cargalas
    |    // por su nombre. Van solas dentro de la APK al exportar.
    |    // set_pc_assets_folder hace que el mismo código ande en una PC.
    |    set_pc_assets_folder("assets");
    |    let pelota = load_texture("pelota.png").await.expect("falta assets/pelota.png");
    |    pelota.set_filter(FilterMode::Nearest); // pixel art nítido, sin borronear
    |
    |    let mut pos = vec2(200.0, 300.0);
    |    let mut vel = vec2(400.0, 500.0);
    |    let radio = 60.0;
    |
    |    loop {
    |        // tiempo desde el cuadro anterior, con un tope: si el juego
    |        // estuvo en pausa (fuiste al código o a otra app), sin el tope
    |        // la pelota "saltaría" todo lo que se movería en ese tiempo
    |        let dt = get_frame_time().min(1.0 / 20.0);
    |        let (ancho, alto) = (screen_width(), screen_height());
    |
    |        pos += vel * dt;
    |        if pos.x < radio { vel.x = vel.x.abs(); }
    |        if pos.x > ancho - radio { vel.x = -vel.x.abs(); }
    |        if pos.y < radio { vel.y = vel.y.abs(); }
    |        if pos.y > alto - radio { vel.y = -vel.y.abs(); }
    |        // que no quede afuera si la pantalla cambia de tamaño (al girar el celu)
    |        pos.x = pos.x.min(ancho - radio).max(radio);
    |        pos.y = pos.y.min(alto - radio).max(radio);
    |
    |        // tocá la pantalla para mover la pelota
    |        for toque in touches() {
    |            pos = toque.position;
    |        }
    |
    |        clear_background(Color::from_rgba(30, 28, 40, 255));
    |        // la imagen, del tamaño de la pelota y centrada en pos
    |        draw_texture_ex(
    |            &pelota,
    |            pos.x - radio,
    |            pos.y - radio,
    |            WHITE,
    |            DrawTextureParams { dest_size: Some(vec2(radio * 2.0, radio * 2.0)), ..Default::default() },
    |        );
    |        draw_text("Hola desde R4A", 40.0, 120.0, 80.0, WHITE);
    |        next_frame().await
    |    }
    |}
    |""".trimMargin()

// --------------------------------------------------------- interactive

private val INTERACTIVE_MAIN_RS_EN = """
    |use std::io::{self, Write};
    |
    |// A program that asks you things: type in the console and press Enter.
    |fn main() {
    |    let name = ask("What's your name?");
    |    println!("Hi, {name}!");
    |
    |    loop {
    |        let text = ask("Type a number (or \"quit\"):");
    |        if text == "quit" {
    |            println!("Bye, {name}!");
    |            break;
    |        }
    |        match text.parse::<i64>() {
    |            Ok(n) => println!("{n} squared is {}", n * n),
    |            Err(_) => println!("\"{text}\" is not a number, try again."),
    |        }
    |    }
    |}
    |
    |/// Shows the question and returns what you typed, without extra spaces.
    |fn ask(question: &str) -> String {
    |    print!("{question} ");
    |    io::stdout().flush().unwrap();
    |    let mut line = String::new();
    |    io::stdin().read_line(&mut line).unwrap();
    |    line.trim().to_string()
    |}
    |""".trimMargin()

private val INTERACTIVE_MAIN_RS_ES = """
    |use std::io::{self, Write};
    |
    |// Un programa que te pregunta cosas: escribí en la consola y apretá Enter.
    |fn main() {
    |    let nombre = preguntar("¿Cómo te llamás?");
    |    println!("¡Hola, {nombre}!");
    |
    |    loop {
    |        let texto = preguntar("Decime un número (o \"salir\"):");
    |        if texto == "salir" {
    |            println!("¡Chau, {nombre}!");
    |            break;
    |        }
    |        match texto.parse::<i64>() {
    |            Ok(n) => println!("{n} al cuadrado es {}", n * n),
    |            Err(_) => println!("\"{texto}\" no es un número, probá de nuevo."),
    |        }
    |    }
    |}
    |
    |/// Muestra la pregunta y devuelve lo que escribiste, sin espacios de más.
    |fn preguntar(pregunta: &str) -> String {
    |    print!("{pregunta} ");
    |    io::stdout().flush().unwrap();
    |    let mut linea = String::new();
    |    io::stdin().read_line(&mut linea).unwrap();
    |    linea.trim().to_string()
    |}
    |""".trimMargin()

// ------------------------------------------------------------- structs

private val STRUCTS_MAIN_RS_EN = """
    |// An example with a struct, impl and tests.
    |// ▶ runs main. For the tests, in the Terminal: cargo test
    |
    |#[derive(Debug, Clone, PartialEq)]
    |struct Rectangle {
    |    width: f64,
    |    height: f64,
    |}
    |
    |impl Rectangle {
    |    fn new(width: f64, height: f64) -> Self {
    |        Rectangle { width, height }
    |    }
    |
    |    fn area(&self) -> f64 {
    |        self.width * self.height
    |    }
    |
    |    fn is_square(&self) -> bool {
    |        self.width == self.height
    |    }
    |}
    |
    |fn main() {
    |    let shapes = vec![Rectangle::new(3.0, 4.0), Rectangle::new(5.0, 5.0)];
    |    for r in &shapes {
    |        println!("{r:?} → area {}, square? {}", r.area(), r.is_square());
    |    }
    |}
    |
    |#[cfg(test)]
    |mod tests {
    |    use super::*;
    |
    |    #[test]
    |    fn area_of_a_rectangle() {
    |        assert_eq!(Rectangle::new(3.0, 4.0).area(), 12.0);
    |    }
    |
    |    #[test]
    |    fn spots_a_square() {
    |        assert!(Rectangle::new(2.0, 2.0).is_square());
    |        assert!(!Rectangle::new(2.0, 3.0).is_square());
    |    }
    |}
    |""".trimMargin()

private val STRUCTS_MAIN_RS_ES = """
    |// Un ejemplo con struct, impl y tests.
    |// ▶ corre main. Para los tests, en la Terminal: cargo test
    |
    |#[derive(Debug, Clone, PartialEq)]
    |struct Rectangulo {
    |    ancho: f64,
    |    alto: f64,
    |}
    |
    |impl Rectangulo {
    |    fn new(ancho: f64, alto: f64) -> Self {
    |        Rectangulo { ancho, alto }
    |    }
    |
    |    fn area(&self) -> f64 {
    |        self.ancho * self.alto
    |    }
    |
    |    fn es_cuadrado(&self) -> bool {
    |        self.ancho == self.alto
    |    }
    |}
    |
    |fn main() {
    |    let formas = vec![Rectangulo::new(3.0, 4.0), Rectangulo::new(5.0, 5.0)];
    |    for r in &formas {
    |        println!("{r:?} → área {}, ¿cuadrado? {}", r.area(), r.es_cuadrado());
    |    }
    |}
    |
    |#[cfg(test)]
    |mod tests {
    |    use super::*;
    |
    |    #[test]
    |    fn area_de_un_rectangulo() {
    |        assert_eq!(Rectangulo::new(3.0, 4.0).area(), 12.0);
    |    }
    |
    |    #[test]
    |    fn reconoce_un_cuadrado() {
    |        assert!(Rectangulo::new(2.0, 2.0).es_cuadrado());
    |        assert!(!Rectangulo::new(2.0, 3.0).es_cuadrado());
    |    }
    |}
    |""".trimMargin()

// ------------------------------------------------------------- library

private val LIBRARY_LIB_RS_EN = """
    |//! A library: code to use from other projects.
    |//! Try it in the Terminal with: cargo test
    |
    |/// Adds two numbers.
    |pub fn add(a: i64, b: i64) -> i64 {
    |    a + b
    |}
    |
    |#[cfg(test)]
    |mod tests {
    |    use super::*;
    |
    |    #[test]
    |    fn adds() {
    |        assert_eq!(add(2, 2), 4);
    |    }
    |}
    |""".trimMargin()

private val LIBRARY_LIB_RS_ES = """
    |//! Una biblioteca: código para usar desde otros proyectos.
    |//! Probala en la Terminal con: cargo test
    |
    |/// Suma dos números.
    |pub fn sumar(a: i64, b: i64) -> i64 {
    |    a + b
    |}
    |
    |#[cfg(test)]
    |mod tests {
    |    use super::*;
    |
    |    #[test]
    |    fn suma() {
    |        assert_eq!(sumar(2, 2), 4);
    |    }
    |}
    |""".trimMargin()
