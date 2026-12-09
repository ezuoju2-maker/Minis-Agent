package com.openminis.app.i18n

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList
import android.view.View
import com.openminis.app.ui.settings.KEY_LANGUAGE
import com.openminis.app.ui.settings.PREF_APPEARANCE
import java.util.Locale

object LocaleWrap {

    fun wrap(base: Context): Context {
        // Make the RTL contradiction visible. `fa` is a supported
        // locale with a translated resource set, yet every path below ends in
        // forceLtr() / setLayoutDirection(Locale.ENGLISH). The compatibility
        // fix stays intact; only the verdict is emitted.
        runCatching {
            val bidi = com.openminis.app.i18n.contract.BidiLanguageGuard
            com.openminis.app.logging.AppLogger.info(
                "LocaleWrap",
                bidi.line(bidi.inspect(
                    localeTag = AppLocale.resolve(base),
                    forceLtrApplied = true,
                )),
            )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return forceLtr(base)
        val code = AppLocale.resolve(base)
        if (code.isEmpty()) return forceLtr(base)
        val locale = parseLocale(code) ?: return forceLtr(base)
        val config = Configuration(base.resources.configuration)
        Locale.setDefault(locale)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val list = LocaleList(locale)
            LocaleList.setDefault(list)
            config.setLocales(list)
        } else {
            @Suppress("DEPRECATION")
            config.locale = locale
        }
        val rtl = android.text.TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
        if (rtl) config.setLayoutDirection(Locale.ENGLISH)
        return base.createConfigurationContext(config)
    }

    private fun forceLtr(base: Context): Context {
        val current = base.resources.configuration
        if (current.layoutDirection != View.LAYOUT_DIRECTION_RTL) return base
        // 必须基于现有配置派生：新建 Configuration() 会丢掉 density / 屏幕尺寸 / fontScale，
        // 导致文字被缩放成 0 或布局按 1.0 密度排布。
        val ltr = Configuration(current).apply {
            setLayoutDirection(Locale.ENGLISH)
        }
        return base.createConfigurationContext(ltr)
    }

    private fun parseLocale(code: String): Locale? {
        if (code.isBlank()) return null
        return if ('-' in code || '_' in code) {
            Locale.forLanguageTag(code.replace('_', '-'))
        } else {
            Locale(code)
        }
    }
}
