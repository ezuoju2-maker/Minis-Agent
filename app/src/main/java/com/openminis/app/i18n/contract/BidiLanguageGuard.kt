package com.openminis.app.i18n.contract

/**
 * Bidirectional-text and RTL policy (user-sequence board 15, "language").
 *
 * This is the sharpest contradiction in the language surface:
 *
 *  - `AndroidManifest.xml` declares `android:supportsRtl="true"` and
 *    `android:localeConfig="@xml/locales_config"`.
 *  - `res/xml/locales_config.xml` lists 23 tags and INCLUDES `fa` (Persian),
 *    an RTL language. `AppLocale.SUPPORTED` contains the same 23 tags, and
 *    `docs/i18n.md` records `fa` at 2389/2499 (96%) translated strings.
 *  - But `i18n/LocaleWrap.kt` calls `forceLtr(base)` on **every** API 33+
 *    context, and on API < 33 it explicitly does
 *    `config.setLayoutDirection(Locale.ENGLISH)` whenever
 *    `getLayoutDirectionFromLocale(locale) == LAYOUT_DIRECTION_RTL`. The
 *    comment explains WHY (a fresh `Configuration()` loses density /
 *    fontScale / screen size, so text renders at zero scale) — that part is
 *    a correct and careful compatibility fix — but the NET EFFECT is that
 *    the app ships an RTL translation set it never displays RTL.
 *
 * `LocalLayoutDirection` / `LayoutDirection.Rtl` / `LayoutDirection.Ltr` /
 * `BidiFormatter` / `unicodeWrap` / `TextDirection.Rtl` are **0 hits** in
 * `main`. The mainstream practice is `start`/`end` instead of `left`/`right`,
 * `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl)`
 * for previews and tests, `[Preview(locale = "ar")]` plus `en-XA` / `ar-XB`
 * pseudolocales to catch expansion and mirroring without real Arabic
 * translations, `BidiFormatter.unicodeWrap()` when an LTR name is embedded
 * in an RTL sentence, and an explicit mirror/keep decision for every
 * directional icon (arrows mirror; play, clock and check marks do not)
 * [citation:3][citation:13][citation:8][citation:12]. Mirroring a Canvas
 * must scale shapes, never `drawText` [citation:13].
 *
 * This object is pure JVM and state-free. It does NOT remove `forceLtr` —
 * that compatibility fix is load-bearing. It makes the conflict explicit
 * and emits an assertable verdict from the real `LocaleWrap.wrap()` call.
 * Every line is redacted NDJSON with `security_boundary: false`.
 */
object BidiLanguageGuard {

    const val TAG = "bidi-language"
    const val POLICY_VERSION = "board15-1"

    /** RTL primary language subtags that can appear via `locales_config.xml`. */
    val RTL_LANGUAGES = setOf("ar", "fa", "he", "ur", "ps", "sd", "yi", "dv")

    /** Mirrored in RTL; anything else needs a case-by-case decision. */
    val MIRROR_ICONS = setOf(
        "arrow_back", "arrow_forward", "chevron_left", "chevron_right",
        "indent", "outdent", "reply", "forward", "swipe_navigation",
    )

    /** Never mirror: media glyphs, time, completion, identity. */
    val KEEP_ICONS = setOf(
        "play", "pause", "clock", "check", "camera", "microphone", "brand_logo",
    )

    enum class DirectionPolicy { LTR, RTL, FORCED_LTR, UNDECIDED }
    enum class Conflict {
        NONE, RTL_LOCALE_FORCED_LTR, NO_LOCAL_LAYOUT_DIRECTION,
        NO_BIDI_ISOLATION, MIRROR_ICON_UNDECLARED, NO_PSEUDOLOCALE,
    }
    enum class Mirror { MIRROR, KEEP, REVIEW }

    data class Verdict(
        val localeTag: String,
        val primaryLanguage: String,
        val localeIsRtl: Boolean,
        val policy: DirectionPolicy,
        val conflicts: List<Conflict>,
        val needsBidiWrap: Boolean,
        val reason: String,
    ) {
        val hasConflict: Boolean get() = conflicts.isNotEmpty()
        val forcedLtrConflict: Boolean get() = conflicts.contains(Conflict.RTL_LOCALE_FORCED_LTR)
    }

    data class IconVerdict(val icon: String, val mirror: Mirror, val reason: String)

    fun isRtlTag(tag: String): Boolean = primary(tag) in RTL_LANGUAGES

    fun primary(tag: String): String =
        tag.trim().replace('_', '-').lowercase().substringBefore('-')

    /**
     * Inspect one wrap decision. `forceLtrApplied` mirrors the real
     * `LocaleWrap.wrap()` / `forceLtr()` call; the last three flags describe
     * capabilities that are 0-hit in the repo today.
     */
    fun inspect(
        localeTag: String,
        forceLtrApplied: Boolean,
        hasLocalLayoutDirection: Boolean = false,
        hasBidiFormatter: Boolean = false,
        hasMirrorIconPolicy: Boolean = false,
        hasPseudolocale: Boolean = false,
        hasMixedBidiText: Boolean = false,
    ): Verdict {
        val lang = primary(localeTag)
        val rtl = isRtlTag(localeTag)
        val policy = when {
            rtl && forceLtrApplied -> DirectionPolicy.FORCED_LTR
            rtl -> DirectionPolicy.RTL
            forceLtrApplied -> DirectionPolicy.LTR
            else -> DirectionPolicy.UNDECIDED
        }
        val conflicts = mutableListOf<Conflict>()
        if (rtl && forceLtrApplied) conflicts += Conflict.RTL_LOCALE_FORCED_LTR
        if (!hasLocalLayoutDirection) conflicts += Conflict.NO_LOCAL_LAYOUT_DIRECTION
        if (!hasBidiFormatter) conflicts += Conflict.NO_BIDI_ISOLATION
        if (!hasMirrorIconPolicy) conflicts += Conflict.MIRROR_ICON_UNDECLARED
        if (!hasPseudolocale) conflicts += Conflict.NO_PSEUDOLOCALE
        val reason = when {
            rtl && forceLtrApplied -> "rtl-locale-forced-to-ltr"
            rtl -> "rtl-locale-allowed"
            forceLtrApplied -> "ltr-locale-forced-ltr"
            else -> "no-direction-policy-applied"
        }
        return Verdict(localeTag.trim(), lang, rtl, policy,
            conflicts.toList(), hasMixedBidiText && rtl, reason)
    }

    fun icon(icon: String): IconVerdict {
        val key = icon.trim().lowercase()
        return when {
            key in MIRROR_ICONS -> IconVerdict(key, Mirror.MIRROR,
                "directional-glyph-mirrors-in-rtl")
            key in KEEP_ICONS -> IconVerdict(key, Mirror.KEEP,
                "non-directional-glyph-keeps-orientation")
            else -> IconVerdict(key, Mirror.REVIEW,
                "unknown-icon-needs-manual-rtl-review")
        }
    }

    /** `BidiFormatter.unicodeWrap()` is required for an LTR name in RTL text. */
    fun bidiWrapNeeded(hasRtlScript: Boolean, hasLtrScript: Boolean): Boolean =
        hasRtlScript && hasLtrScript

    fun line(v: Verdict): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"locale\":\"").append(esc(v.localeTag.take(32))).append('"')
        append(",\"primary\":\"").append(esc(v.primaryLanguage)).append('"')
        append(",\"locale_is_rtl\":").append(v.localeIsRtl)
        append(",\"policy\":\"").append(v.policy.name.lowercase()).append('"')
        append(",\"conflicts\":").append(v.conflicts.size)
        append(",\"conflict_names\":\"").append(esc(
            v.conflicts.joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"needs_bidi_wrap\":").append(v.needsBidiWrap)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun iconLine(v: IconVerdict): String = buildString(260) {
        append("{\"event\":\"").append(TAG).append("-icon\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"icon\":\"").append(esc(v.icon.take(40))).append('"')
        append(",\"mirror\":\"").append(v.mirror.name.lowercase()).append('"')
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(200) {
        append("{\"rtl_languages\":").append(RTL_LANGUAGES.size)
        append(",\"mirror_icons\":").append(MIRROR_ICONS.size)
        append(",\"keep_icons\":").append(KEEP_ICONS.size)
        append(",\"conflicts\":").append(Conflict.values().size)
        append(",\"policies\":").append(DirectionPolicy.values().size)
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
