package com.openminis.app.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import com.openminis.app.ui.settings.KEY_LANGUAGE
import com.openminis.app.ui.settings.PREF_APPEARANCE

object AppLocale {

    const val DEFAULT_LANGUAGE = "zh"
    const val KEY_EXPLICIT = "app_language_explicit"

    private val SUPPORTED = setOf(
        "en", "zh", "zh-Hant", "ja", "ko", "fr", "de", "ru", "es", "id", "ms", "fil",
        "th", "tr", "pl", "ro", "pt-BR", "hr", "it", "nl", "hu", "cs", "fa",
    )

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE)

    fun hasExplicitChoice(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EXPLICIT, false)

    fun systemPick(context: Context): String {
        val sys = runCatching { context.resources.configuration.locales[0] }.getOrNull()
            ?: return DEFAULT_LANGUAGE
        val language = sys.language.lowercase()
        val tag = when {
            language == "zh" ->
                if (sys.script == "Hant" || sys.country in setOf("TW", "HK", "MO")) "zh-Hant" else "zh"
            language == "pt" -> "pt-BR"
            else -> language
        }
        return if (tag in SUPPORTED) tag else "en"
    }

    fun resolve(context: Context): String {
        if (hasExplicitChoice(context)) {
            val stored = prefs(context).getString(KEY_LANGUAGE, "").orEmpty()
            if (stored in SUPPORTED) return stored
        }
        return systemPick(context)
    }

    fun apply(context: Context, code: String) {
        prefs(context).edit()
            .putString(KEY_LANGUAGE, code)
            .putBoolean(KEY_EXPLICIT, true)
            .apply()
        applyToFramework(context, code)
    }

    fun ensureApplied(context: Context) {
        val prefs = prefs(context)
        if (!prefs.getBoolean(KEY_EXPLICIT, false)) {
            val code = systemPick(context)
            prefs.edit().putString(KEY_LANGUAGE, code).apply()
            applyToFramework(context, code)
            return
        }
        val stored = prefs.getString(KEY_LANGUAGE, "").orEmpty()
        if (stored.isEmpty()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            if (manager.applicationLocales.isEmpty) applyToFramework(context, stored)
        }
    }

    private fun applyToFramework(context: Context, code: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val manager = context.getSystemService(LocaleManager::class.java) ?: return
        manager.applicationLocales =
            if (code.isEmpty()) LocaleList.getEmptyLocaleList()
            else LocaleList.forLanguageTags(code.replace('_', '-'))
    }
}
