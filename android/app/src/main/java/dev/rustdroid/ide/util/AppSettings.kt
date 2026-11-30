package dev.rustdroid.ide.util

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * R4A: user preferences from the Settings screen. Stored in the same
 * SharedPreferences file as [AppLanguage]; exposed as StateFlows so a change
 * in Settings shows up immediately in the editor (no restart).
 */
object AppSettings {

    private const val PREFS = "r4a_prefs"
    private const val KEY_FILE_ICONS = "file_type_icons"
    private const val KEY_LIVE_CHECK = "live_check"
    private const val KEY_AUTO_COMPLETE = "auto_complete"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_CODE_THEME = "code_theme"
    private const val KEY_PHONE_ACCESS = "phone_access"

    /**
     * R4A: interruptor general de la IA. En false se esconde en toda la app:
     * chat de Inicio y del editor, botones AI, entradas del menú y la tarjeta
     * de Opciones. Prendida por defecto. Nada se borra (claves, charlas).
     */
    private val _aiEnabled = MutableStateFlow(true)
    val aiEnabled: StateFlow<Boolean> = _aiEnabled.asStateFlow()

    fun setAiEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("ai_enabled", on).apply()
        _aiEnabled.value = on
    }

    /** R4A: Chat IA en el editor (cajón a la derecha). Activado por defecto. */
    private val _aiChatEnabled = MutableStateFlow(true)
    val aiChatEnabled: StateFlow<Boolean> = _aiChatEnabled.asStateFlow()

    fun setAiChatEnabled(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("ai_chat_enabled", on).apply()
        _aiChatEnabled.value = on
    }

    /** R4A: la IA pregunta antes de borrar un archivo (las carpetas preguntan siempre). */
    private val _aiAskBeforeDelete = MutableStateFlow(true)
    val aiAskBeforeDelete: StateFlow<Boolean> = _aiAskBeforeDelete.asStateFlow()

    fun setAiAskBeforeDelete(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("ai_ask_before_delete", on).apply()
        _aiAskBeforeDelete.value = on
    }

    /**
     * R4A (alcance de archivos): false = modo seguro, R4A no tiene permiso de
     * almacenamiento y lo que corre (cargo, programas, juegos) no ve la
     * memoria del celular. true = el usuario permitió el acceso al celular
     * (proyectos en Scripts/, Descargas…). La IA queda siempre en el proyecto.
     */
    private val _phoneAccess = MutableStateFlow(false)
    val phoneAccess: StateFlow<Boolean> = _phoneAccess.asStateFlow()

    /** Ya se eligió el modo (en Opciones o en la pregunta de Inicio). */
    fun phoneAccessDecided(context: Context): Boolean = prefs(context).contains(KEY_PHONE_ACCESS)

    fun setPhoneAccess(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean(KEY_PHONE_ACCESS, on).apply()
        _phoneAccess.value = on
    }

    /** Ferrdroid (la mascota) en el inicio. */
    private val _ferrdroidVisible = MutableStateFlow(true)
    val ferrdroidVisible: StateFlow<Boolean> = _ferrdroidVisible.asStateFlow()

    fun setFerrdroidVisible(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("ferrdroid_visible", on).apply()
        _ferrdroidVisible.value = on
    }

    /** R4A: ya se vio el tour de Ferrdroid. En false, Inicio lo arranca (primera vez u Opciones → Ver presentación). */
    private val _tourSeen = MutableStateFlow(true)
    val tourSeen: StateFlow<Boolean> = _tourSeen.asStateFlow()

    fun setTourSeen(context: Context, seen: Boolean) {
        prefs(context).edit().putBoolean("tour_seen", seen).apply()
        _tourSeen.value = seen
    }

    /** Colores de las letras en el editor (id de CodeThemes). */
    private val _codeTheme = MutableStateFlow("classic")
    val codeTheme: StateFlow<String> = _codeTheme.asStateFlow()

    fun setCodeTheme(context: Context, id: String) {
        prefs(context).edit().putString(KEY_CODE_THEME, id).apply()
        _codeTheme.value = id
    }

    /** Tema de la app: seguir al sistema, claro u oscuro. */
    enum class ThemeMode { SYSTEM, LIGHT, DARK, CUSTOM }

    /** Tema Personalizado: principal (botones), secundario (tarjetas/barras) y fondo, como ARGB. */
    /** [text] null = automático (blanco o negro según el fondo). */
    data class CustomColors(val primary: Int, val secondary: Int, val background: Int, val text: Int? = null)

    private val DEFAULT_CUSTOM = CustomColors(0xFF9CD634.toInt(), 0xFF1E360C.toInt(), 0xFF000000.toInt())
    private val _customColors = MutableStateFlow(DEFAULT_CUSTOM)
    val customColors: StateFlow<CustomColors> = _customColors.asStateFlow()

    fun setCustomColors(context: Context, colors: CustomColors) {
        prefs(context).edit()
            .putInt("custom_primary", colors.primary)
            .putInt("custom_secondary", colors.secondary)
            .putInt("custom_background", colors.background)
            .apply { if (colors.text == null) remove("custom_text") else putInt("custom_text", colors.text) }
            .apply()
        _customColors.value = colors
    }

    private val _themeMode = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode: StateFlow<ThemeMode> = _themeMode.asStateFlow()

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    /** File-type icons in the Files drawer and the editor tabs. On by default. */
    private val _fileIcons = MutableStateFlow(true)
    val fileIcons: StateFlow<Boolean> = _fileIcons.asStateFlow()

    /** Check for errors while typing (cargo check after a pause). On by default. */
    private val _liveCheck = MutableStateFlow(true)
    val liveCheck: StateFlow<Boolean> = _liveCheck.asStateFlow()

    /** Call once at app start (RustDroidApp.onCreate). */
    fun init(context: Context) {
        _fileIcons.value = prefs(context).getBoolean(KEY_FILE_ICONS, true)
        _liveCheck.value = prefs(context).getBoolean(KEY_LIVE_CHECK, true)
        _autoComplete.value = prefs(context).getBoolean(KEY_AUTO_COMPLETE, true)
        _themeMode.value = prefs(context).getString(KEY_THEME_MODE, null)
            ?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } }
            ?: ThemeMode.SYSTEM
        _codeTheme.value = prefs(context).getString(KEY_CODE_THEME, null) ?: "classic"
        _ferrdroidVisible.value = prefs(context).getBoolean("ferrdroid_visible", true)
        _tourSeen.value = prefs(context).getBoolean("tour_seen", false)
        _aiEnabled.value = prefs(context).getBoolean("ai_enabled", true)
        _aiChatEnabled.value = prefs(context).getBoolean("ai_chat_enabled", true)
        _aiAskBeforeDelete.value = prefs(context).getBoolean("ai_ask_before_delete", true)
        _phoneAccess.value = prefs(context).getBoolean(KEY_PHONE_ACCESS, false)
        prefs(context).let { p ->
            _customColors.value = CustomColors(
                p.getInt("custom_primary", DEFAULT_CUSTOM.primary),
                p.getInt("custom_secondary", DEFAULT_CUSTOM.secondary),
                p.getInt("custom_background", DEFAULT_CUSTOM.background),
                if (p.contains("custom_text")) p.getInt("custom_text", 0) else null,
            )
        }
    }

    /** Code suggestions while typing (the ⓘ toggle in the editor). On by default. */
    private val _autoComplete = MutableStateFlow(true)
    val autoComplete: StateFlow<Boolean> = _autoComplete.asStateFlow()

    fun setAutoComplete(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_COMPLETE, enabled).apply()
        _autoComplete.value = enabled
    }

    fun setLiveCheck(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_LIVE_CHECK, enabled).apply()
        _liveCheck.value = enabled
    }

    fun setFileIcons(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FILE_ICONS, enabled).apply()
        _fileIcons.value = enabled
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
