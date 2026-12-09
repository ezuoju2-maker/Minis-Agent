package com.openminis.app.i18n.contract

/**
 * Unicode-script language detection (user-sequence board 15, "language").
 *
 * The repo ALREADY does script routing in two places, and neither is missing:
 *
 *  - `speech/TtsLocaleResolver.kt` has NINE compiled regexes (HAN, KANA,
 *    HANGUL, CYRILLIC, GREEK, THAI, HEBREW, ARABIC, DEVANAGARI) and a
 *    priority-ordered `scriptLocale()` that maps a text to a TTS Locale;
 *    `resolve()` prefers an explicit app language tag, then script detection,
 *    then the system locale, then `Locale.US`; `candidates()` degrades a
 *    region-qualified locale to its bare language.
 *  - `shared/TextSegmenter.isMajorityChinese()` is a binary Chinese / not-
 *    Chinese router with a 200-char sample window, a 0.5 Han-ratio threshold
 *    and an early `false` on ANY kana in the window, backed by jieba vs
 *    `SystemSegmentEngine`. `TextSegmenterLanguageDetectionTest` has 15
 *    regressions pinning exactly those boundaries.
 *
 * What is missing is the layer ABOVE them: a per-script character count, a
 * confidence value, a code-switching verdict, and an RTL-present flag. A
 * single-regex "first match wins" cannot say "this reply is 70% Han / 22%
 * Latin, so it is mixed", cannot expose a confidence to gate a retry, and
 * cannot tell a bidi-isolation caller that an RTL script is present. Whisper
 * performs automatic language detection with a language-probability
 * distribution; explicitly setting the language when it is known improves
 * accuracy by roughly 3-8%, and code-switched audio is a known hard case
 * [citation:9][citation:19]. `LanguageIdentifier` / `detectLanguage` /
 * `language_probability` / `languageConfidence` / `code.?switch` are all
 * **0 hits** in `main`.
 *
 * This object is pure JVM and state-free, and does NOT replace
 * `TtsLocaleResolver` — it consumes the same Unicode ranges and adds the
 * counts, ratios, confidence and mixed-script verdict. Every line is
 * redacted NDJSON with `security_boundary: false`; no text is logged, only
 * counts and ratios.
 */
object ScriptLanguageDetector {

    const val TAG = "script-language"
    const val POLICY_VERSION = "board15-1"

    const val MIXED_MIN_RATIO = 0.15
    const val MIN_CONFIDENCE = 0.60
    const val SAMPLE_WINDOW = 200

    /** RTL language subtags that do not equal their script's default tag. */
    private val RTL_LANGUAGE_TAGS = setOf("ar", "fa", "he", "ur", "ps", "sd", "yi", "dv")

    enum class Script(val rtl: Boolean, val tag: String) {
        HAN(false, "zh"), KANA(false, "ja"), HANGUL(false, "ko"),
        LATIN(false, "en"), CYRILLIC(false, "ru"), GREEK(false, "el"),
        THAI(false, "th"), HEBREW(true, "he"), ARABIC(true, "ar"),
        DEVANAGARI(false, "hi"),
    }

    enum class Detection { SINGLE, MIXED, UNKNOWN, LOW_CONFIDENCE }

    data class ScriptHit(val script: Script, val chars: Int, val ratio: Double) {
        val rtl: Boolean get() = script.rtl
    }

    data class Profile(
        val hits: List<ScriptHit>,
        val letters: Int,
        val dominant: Script?,
        val detection: Detection,
        val confidence: Double,
        val mixed: Boolean,
        val rtlPresent: Boolean,
        val suggestedTag: String,
        val reason: String,
    ) {
        val usable: Boolean get() = detection != Detection.UNKNOWN
        val needsBidiWrap: Boolean get() = rtlPresent && hits.any { !it.rtl }
    }

    fun analyse(text: String): Profile {
        val counts = IntArray(Script.values().size)
        var letters = 0
        var seen = 0
        for (ch in text) {
            if (seen >= SAMPLE_WINDOW) break
            seen++
            val s = scriptOf(ch) ?: continue
            counts[s.ordinal]++
            letters++
        }
        if (letters == 0) {
            return Profile(emptyList(), 0, null, Detection.UNKNOWN, 0.0,
                false, false, "", "no-classifiable-letters")
        }
        val hits = Script.values().mapIndexedNotNull { i, s ->
            val n = counts[i]
            if (n == 0) null else ScriptHit(s, n, n.toDouble() / letters)
        }.sortedByDescending { it.chars }
        val top = hits.first()
        val secondary = hits.getOrNull(1)
        val mixed = secondary != null && secondary.ratio >= MIXED_MIN_RATIO
        val confidence = top.ratio
        val detection = when {
            mixed -> Detection.MIXED
            confidence < MIN_CONFIDENCE -> Detection.LOW_CONFIDENCE
            else -> Detection.SINGLE
        }
        val rtl = hits.any { it.rtl }
        val tag = if (detection == Detection.MIXED) "und" else top.script.tag
        val reason = when (detection) {
            Detection.SINGLE -> "single-dominant-script"
            Detection.MIXED -> "code-switching-mixed-scripts"
            Detection.LOW_CONFIDENCE -> "dominant-script-below-confidence"
            Detection.UNKNOWN -> "no-classifiable-letters"
        }
        return Profile(hits, letters, top.script, detection, confidence,
            mixed, rtl, tag, reason)
    }

    fun languageForScript(script: Script): String = script.tag

    /**
     * A language tag is RTL either because it names an RTL script language
     * (ar / he) or because it names a language WRITTEN in an RTL script but
     * with a different primary subtag (fa / ur / ps / sd / yi / dv). The
     * latter is exactly the `fa` case in `locales_config.xml`.
     */
    fun isRtlLanguage(tag: String): Boolean {
        val p = tag.trim().replace('_', '-').lowercase().substringBefore('-')
        return p in RTL_LANGUAGE_TAGS || Script.values().any { it.rtl && it.tag == p }
    }

    /** `BidiFormatter.unicodeWrap()` is needed when RTL and LTR share a line. */
    fun bidiWrapNeeded(profile: Profile): Boolean = profile.needsBidiWrap

    fun scriptOf(ch: Char): Script? {
        val c = ch.code
        return when {
            c in 0x3040..0x30FF -> Script.KANA
            c in 0xAC00..0xD7AF || c in 0x1100..0x11FF || c in 0x3130..0x318F -> Script.HANGUL
            c in 0x4E00..0x9FFF || c in 0x3400..0x4DBF -> Script.HAN
            c in 0x0590..0x05FF -> Script.HEBREW
            c in 0x0600..0x06FF -> Script.ARABIC
            c in 0x0900..0x097F -> Script.DEVANAGARI
            c in 0x0E00..0x0E7F -> Script.THAI
            c in 0x0370..0x03FF -> Script.GREEK
            c in 0x0400..0x04FF -> Script.CYRILLIC
            (c in 0x0041..0x005A) || (c in 0x0061..0x007A) ||
                (c in 0x00C0..0x024F) || (c in 0x1E00..0x1EFF) -> Script.LATIN
            else -> null
        }
    }

    fun line(p: Profile): String = buildString(420) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"letters\":").append(p.letters)
        append(",\"dominant\":\"").append(p.dominant?.name?.lowercase() ?: "none").append('"')
        append(",\"detection\":\"").append(p.detection.name.lowercase()).append('"')
        append(",\"confidence\":").append(round2(p.confidence))
        append(",\"mixed\":").append(p.mixed)
        append(",\"rtl_present\":").append(p.rtlPresent)
        append(",\"needs_bidi_wrap\":").append(p.needsBidiWrap)
        append(",\"suggested_tag\":\"").append(esc(p.suggestedTag)).append('"')
        append(",\"scripts\":\"").append(esc(p.hits.joinToString(",") {
            it.script.name.lowercase() + ":" + it.chars
        })).append('"')
        append(",\"reason\":\"").append(esc(p.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(220) {
        append("{\"scripts\":").append(Script.values().size)
        append(",\"detections\":").append(Detection.values().size)
        append(",\"mixed_min_ratio\":").append(MIXED_MIN_RATIO)
        append(",\"min_confidence\":").append(MIN_CONFIDENCE)
        append(",\"sample_window\":").append(SAMPLE_WINDOW)
        append(",\"rtl_scripts\":").append(Script.values().count { it.rtl })
        append(",\"rtl_language_tags\":").append(RTL_LANGUAGE_TAGS.size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun round2(v: Double): String = ((v * 100.0).toLong() / 100.0).toString()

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
