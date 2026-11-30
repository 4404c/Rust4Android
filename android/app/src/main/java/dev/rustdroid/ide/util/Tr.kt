package dev.rustdroid.ide.util

/**
 * R4A: text in the app language for messages built outside the UI (AI errors,
 * chat status lines), where there is no Context to read strings.xml from.
 * [AppLanguage] sets the default Locale, so this follows the user's choice.
 */
fun tr(en: String, es: String): String =
    if (java.util.Locale.getDefault().language == "es") es else en
