package com.openminis.app.i18n.contract

/**
 * Board 15 P1-1: the catalogue that would let `soul.lang` select any of the
 * 23 UI tags instead of only auto/zh/en.
 *
 * The shipped `ReplyLanguageGuard.directive()` only accepts auto / zh / en as
 * fixed values: `coverageGap()` is 20. This object does not modify the shipped
 * guard or `ConfigBuiltins`: it supplies the tag -> self-name table, a
 * directive renderer and a forward-compatibility verdict for persisted SOUL
 * metadata. `installed_in_config=false` is a first-class output.
 *
 * Pure JVM: no Android, no org.json, no network.
 */
object ReplyLanguageCatalog {

    const val TAG = "reply-language-catalog"
    const val POLICY_VERSION = "board15-2"
    const val AUTO = "auto"
    const val EXPECTED_TAGS = 23
    const val EXPECTED_ENTRIES = 24

    /** Language self-names; the shipped guard only knows zh / en. */
    val NAMES: Map<String, String> = linkedMapOf(
        "en" to "English", "zh" to "中文", "zh-Hant" to "繁體中文",
        "ja" to "日本語", "ko" to "한국어", "fr" to "Français",
        "de" to "Deutsch", "ru" to "Русский", "es" to "Español",
        "id" to "Bahasa Indonesia", "ms" to "Bahasa Melayu",
        "fil" to "Filipino", "th" to "ไทย", "tr" to "Türkçe",
        "pl" to "Polski", "ro" to "Română", "pt-BR" to "Português (Brasil)",
        "hr" to "Hrvatski", "it" to "Italiano", "nl" to "Nederlands",
        "hu" to "Magyar", "cs" to "Čeština", "fa" to "فارسی",
    )

    val ENTRIES: List<String> get() = listOf(AUTO) + ReplyLanguageGuard.UI_TAGS

    enum class Resolution { AUTO, FIXED, FALLBACK_AUTO }

    data class Directive(
        val requested: String,
        val tag: String,
        val resolution: Resolution,
        val languageName: String,
        val text: String,
        val reason: String,
    ) {
        val isFixed: Boolean get() = resolution == Resolution.FIXED
        val injectable: Boolean get() = text.isNotBlank()
    }

    fun render(requested: String): Directive {
        val raw = requested.trim()
        val name = NAMES[raw]
        val resolution = when {
            raw.equals(AUTO, ignoreCase = true) -> Resolution.AUTO
            name != null -> Resolution.FIXED
            else -> Resolution.FALLBACK_AUTO
        }
        val text = when (resolution) {
            Resolution.FIXED -> "Always answer in $name ($raw); " +
                "keep code, identifiers and proper nouns in their original form."
            Resolution.AUTO -> "Answer in the language of the latest user message; " +
                "ignore quoted documents, pasted snippets and earlier turns."
            Resolution.FALLBACK_AUTO -> "Answer in the language of the latest user message."
        }
        return Directive(raw, if (resolution == Resolution.FIXED) raw else "",
            resolution, name ?: "", text,
            when (resolution) {
                Resolution.FIXED -> "tag-in-23-ui-catalog"
                Resolution.AUTO -> "auto-match-latest-user-message"
                Resolution.FALLBACK_AUTO -> "unknown-tag-fallback-auto"
            })
    }

    /** Old SOUL.md values must keep parsing when the catalogue is installed. */
    fun forwardCompatible(oldValue: String): Boolean = when (oldValue.trim()) {
        AUTO, "zh", "en" -> true
        else -> oldValue in NAMES
    }

    fun catalogueGap(): Int = ReplyLanguageGuard.UI_TAGS.size - NAMES.size
    fun shippedGap(): Int = ReplyLanguageGuard.coverageGap()

    fun audit(): String = buildString(360) {
        val fixed = ReplyLanguageGuard.UI_TAGS.count { render(it).isFixed }
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"tags\":").append(NAMES.size)
        append(",\"entries\":").append(ENTRIES.size)
        append(",\"fixed_directives\":").append(fixed)
        append(",\"shipped_coverage_gap\":").append(shippedGap())
        append(",\"catalogue_gap\":").append(catalogueGap())
        append(",\"forward_compatible_legacy\":").append(
            listOf("auto", "zh", "en").all { forwardCompatible(it) })
        append(",\"installed_in_config\":false")
        append(",\"config_builtins_rewritten\":false")
        append(",\"security_boundary\":false")
        append('}')
    }
}
