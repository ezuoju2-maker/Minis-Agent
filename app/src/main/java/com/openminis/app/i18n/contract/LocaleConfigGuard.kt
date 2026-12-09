package com.openminis.app.i18n.contract

/**
 * Per-app language configuration boundary
 * (user-sequence board 22 / board22-1).
 *
 * Android 13 (API 33) puts per-app language preferences in system settings;
 * an app opts in with `android:localeConfig="@xml/locales_config"` in the
 * manifest [citation:1]. AGP 8.1+ can generate that file automatically from
 * `resources.properties` (`unqualifiedResLocale`) plus the `values-*`
 * directories when `androidResources.generateLocaleConfig = true` [citation:2].
 * The official API <= 32 backport is `AppCompatDelegate.setApplicationLocales`
 * with `LocaleListCompat`, plus an `AppLocalesMetadataHolderService` manifest
 * entry carrying `autoStoreLocales` [citation:7]. Pseudo-locales `en-XA`
 * (expansion) and `ar-XB` (RTL mirroring) are the standard way to expose
 * layout breakage before translation [citation:3].
 *
 * What this repo HAS: a hand-written `res/xml/locales_config.xml` with **23**
 * BCP-47 tags, the manifest declaration, `AppLocale.applyToFramework()` using
 * `LocaleManager` on API 33+, and a bespoke `LocaleWrap` for older devices.
 * **22** `values-*` directories map to those tags; the 23rd is the default
 * `en` in `values/`. Three spellings differ on purpose: `id` -> `in` (the
 * historical ISO 639-1 Indonesian code), `zh-Hant` -> `zh-rTW` (script vs
 * region qualifier), `pt-BR` -> `pt-rBR` [citation:6].
 *
 * What is STILL MISSING from production configuration (0 hits outside the
 * board-15/22 contract objects and this document): `unqualifiedResLocale`,
 * `generateLocaleConfig`, `resConfigs`, `isPseudoLocalesEnabled`, `en-XA`,
 * `ar-XB`, `LocaleListCompat`, `AppCompatDelegate.setApplicationLocales`,
 * `AppLocalesMetadataHolderService` and `autoStoreLocales`. `LocaleWrap`
 * `.forceLtr()` also still forces LTR on every context, so the shipped `fa`
 * translation never renders RTL; board 15 kept that deliberately because it
 * carries a density / fontScale compatibility fix.
 *
 * Pure JVM, state-free, ADVISORY. Every line is redacted NDJSON with
 * `security_boundary: false`.
 */
object LocaleConfigGuard {

    const val TAG = "locale-config"
    const val POLICY_VERSION = "board22-1"

    const val LOCALE_TAGS = 23
    const val LANGUAGE_DIRS = 22
    const val DEFAULT_LOCALE_IN_BASE = 1
    const val SPECIAL_MAPPINGS = 3
    const val LOCALE_CONFIG_LINES = 25
    const val RTL_LANGUAGE_TAGS = 8
    const val MISSING_OFFICIAL_CAPABILITIES = 10
    const val FORCE_LTR_SITES = 1

    enum class Mapping(val tag: String, val dir: String) {
        INDONESIAN("id", "in"),
        TRADITIONAL_CHINESE("zh-Hant", "zh-rTW"),
        BRAZILIAN_PORTUGUESE("pt-BR", "pt-rBR"),
    }

    enum class Gap {
        UNQUALIFIED_RES_LOCALE, GENERATE_LOCALE_CONFIG, RES_CONFIGS,
        PSEUDO_LOCALE_XA, PSEUDO_LOCALE_XB, IS_PSEUDO_LOCALES_ENABLED,
        LOCALE_LIST_COMPAT, SET_APPLICATION_LOCALES,
        APP_LOCALES_METADATA_HOLDER_SERVICE, AUTO_STORE_LOCALES,
    }

    enum class Verdict { CONFIG_ALIGNED, BACKPORT_MISSING, TAGS_DRIFTED, UNKNOWN }
    enum class Risk { READY, DEGRADED, BLOCKED, UNKNOWN }

    data class Decision(
        val verdict: Verdict,
        val risk: Risk,
        val tags: Int,
        val dirs: Int,
        val specialMappings: Int,
        val missingCapabilities: Int,
        val rtlForcedLtr: Boolean,
        val shippable: Boolean,
        val reason: String,
    )

    fun mappings(): List<Mapping> = Mapping.values().toList()
    fun gaps(): List<Gap> = Gap.values().toList()

    fun evaluate(tagsAligned: Boolean = true, rtlForcedLtr: Boolean = true): Decision {
        val verdict = when {
            !tagsAligned -> Verdict.TAGS_DRIFTED
            rtlForcedLtr -> Verdict.BACKPORT_MISSING
            else -> Verdict.CONFIG_ALIGNED
        }
        val risk = when (verdict) {
            Verdict.TAGS_DRIFTED -> Risk.BLOCKED
            Verdict.BACKPORT_MISSING -> Risk.DEGRADED
            Verdict.CONFIG_ALIGNED -> Risk.READY
            Verdict.UNKNOWN -> Risk.UNKNOWN
        }
        val reason = when (verdict) {
            Verdict.TAGS_DRIFTED -> "a-locale-tag-lost-its-values-directory"
            Verdict.BACKPORT_MISSING ->
                "twenty-three-tags-are-aligned-but-the-official-backport-and-rtl-are-absent"
            Verdict.CONFIG_ALIGNED -> "every-tag-has-a-directory-and-rtl-is-honoured"
            Verdict.UNKNOWN -> "no-locale-requested"
        }
        return Decision(verdict, risk, LOCALE_TAGS, LANGUAGE_DIRS,
            SPECIAL_MAPPINGS, MISSING_OFFICIAL_CAPABILITIES,
            rtlForcedLtr, verdict != Verdict.TAGS_DRIFTED, reason)
    }

    fun shipped(): Decision = evaluate()
    fun tagsDrifted(): Decision = evaluate(tagsAligned = false)
    fun withRtl(): Decision = evaluate(rtlForcedLtr = false)

    fun line(d: Decision): String = buildString(560) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(d.verdict.name.lowercase()).append('"')
        append(",\"risk\":\"").append(d.risk.name.lowercase()).append('"')
        append(",\"locale_tags\":").append(d.tags)
        append(",\"language_dirs\":").append(d.dirs)
        append(",\"special_mappings\":").append(d.specialMappings)
        append(",\"missing_capabilities\":").append(d.missingCapabilities)
        append(",\"rtl_forced_ltr\":").append(d.rtlForcedLtr)
        append(",\"shippable\":").append(d.shippable)
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(440) {
        append("{\"locale_tags\":").append(LOCALE_TAGS)
        append(",\"language_dirs\":").append(LANGUAGE_DIRS)
        append(",\"default_locale_in_base\":").append(DEFAULT_LOCALE_IN_BASE)
        append(",\"special_mappings\":").append(Mapping.values().size)
        append(",\"locale_config_lines\":").append(LOCALE_CONFIG_LINES)
        append(",\"rtl_language_tags\":").append(RTL_LANGUAGE_TAGS)
        append(",\"missing_capabilities\":").append(Gap.values().size)
        append(",\"force_ltr_sites\":").append(FORCE_LTR_SITES)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"risks\":").append(Risk.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
