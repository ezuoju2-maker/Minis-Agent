package com.openminis.app.i18n

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import com.openminis.app.ui.settings.KEY_LANGUAGE
import com.openminis.app.ui.settings.PREF_APPEARANCE

object AppLocale {

    const val DEFAULT_LANGUAGE = "zh"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_APPEARANCE, Context.MODE_PRIVATE)

    fun resolve(context: Context): String {
        val stored = prefs(context).getString(KEY_LANGUAGE, null) ?: return DEFAULT_LANGUAGE
        return stored
    }

    fun hasExplicitChoice(context: Context): Boolean =
        prefs(context).contains(KEY_LANGUAGE)

    fun apply(context: Context, code: String) {
        prefs(context).edit().putString(KEY_LANGUAGE, code).apply()
        applyToFramework(context, code)
    }

    fun ensureApplied(context: Context) {
        val prefs = prefs(context)
        if (!prefs.contains(KEY_LANGUAGE)) {
            prefs.edit().putString(KEY_LANGUAGE, DEFAULT_LANGUAGE).apply()
            applyToFramework(context, DEFAULT_LANGUAGE)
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
