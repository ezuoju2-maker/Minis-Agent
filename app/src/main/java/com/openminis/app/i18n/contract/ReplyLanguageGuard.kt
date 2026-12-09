package com.openminis.app.i18n.contract

/**
 * Reply-language policy (user-sequence board 15, "language").
 *
 * The repo ALREADY has a `soul.lang` field: `SoulMetadata.lang` defaults to
 * `"auto"`, `SoulMDParser` reads and serialises `lang: "..."` in SOUL.md, and
 * `ConfigBuiltins` registers `soul.lang` as a SENSITIVE, revertable
 * `auto / zh / en` enum whose description says "Preferred response language".
 * `TitlePromptLocale.titleLanguageDirective()` ALSO injects an interface-
 * language directive into the *title generator* prompt, in two languages,
 * with a 22-language human-readable name table.
 *
 * What is missing is the MAIN reply path. `SystemPromptBuilder.identitySection()`
 * in `agent/SoulStore.kt` reads `name`, `style` and `body` — it NEVER reads
 * `metadata.lang`. Its `styleBlock()` merely *mentions* a "default
 * match-the-user's-language rule" in a meta description; no such instruction
 * is ever emitted. So `soul.lang` is a persisted, configurable, documented
 * field that has zero effect on a normal answer. The official playbook is
 * explicit: name the user's language in the system prompt of every AI
 * feature, take it from the saved locale rather than guessing from input
 * text, and check each answer's language with a language-ID pass, retrying
 * once on a mismatch [citation:5][citation:15]. A model otherwise defaults
 * to the dominant language of the input, so a German user who pastes an
 * English email gets English back, and a long foreign quotation can drag the
 * whole reply into the quoted language [citation:15].
 *
 * This object is pure JVM and state-free. `directive()` produces the exact
 * system-prompt text that `SystemPromptBuilder` now injects into the main
 * identity section — that part is REAL wiring, not advisory. `verify()` is
 * the output-side policy that is NOT yet installed (no language-ID library
 * exists in the repo), so it stays an assertable verdict only. Every line is
 * redacted NDJSON with `security_boundary: false`; no message text is logged.
 */
object ReplyLanguageGuard {

    const val TAG = "reply-language"
    const val POLICY_VERSION = "board15-1"

    /** `ConfigBuiltins.soul.lang` StrEnum — deliberately much smaller than UI. */
    val SOUL_LANGS = setOf("auto", "zh", "en")

    /** `AppLocale.SUPPORTED` + `res/xml/locales_config.xml`. */
    val UI_TAGS = setOf(
        "en", "zh", "zh-Hant", "ja", "ko", "fr", "de", "ru", "es", "id", "ms", "fil",
        "th", "tr", "pl", "ro", "pt-BR", "hr", "it", "nl", "hu", "cs", "fa",
    )

    const val MIN_CONFIDENCE = 0.60
    const val MAX_RETRIES = 1

    enum class Mode { AUTO_MATCH_INPUT, FIXED, FALLBACK_AUTO }
    enum class Verdict { MATCH, DRIFT, AMBIGUOUS, UNVERIFIED }

    data class Directive(
        val mode: Mode,
        val tag: String,
        val languageName: String,
        val text: String,
        val reason: String,
    ) {
        val isFixed: Boolean get() = mode == Mode.FIXED
        val injectable: Boolean get() = text.isNotBlank()
    }

    data class Verification(
        val verdict: Verdict,
        val expectedTag: String,
        val observedTag: String,
        val confidence: Double,
        val shouldRetry: Boolean,
        val retriesUsed: Int,
        val reason: String,
    ) {
        val drift: Boolean get() = verdict == Verdict.DRIFT
    }

    /**
     * Build the system-prompt language instruction for the MAIN identity
     * section. `auto` deliberately pins the rule to "the user's latest
     * message" rather than to the UI locale, so a user who switches input
     * language mid-conversation is not forced back into the UI language;
     * `zh` / `en` pin it outright. Bilingual wording keeps the instruction
     * itself from becoming the longest foreign-language block in the prompt
     * (the exact failure mode described in [citation:15]).
     */
    fun directive(soulLang: String, appLocaleTag: String = ""): Directive {
        val raw = soulLang.trim().lowercase()
        return when (raw) {
            "zh" -> Directive(
                Mode.FIXED, "zh", "Chinese",
                "\n\nReply language (from SOUL.md `lang`): Always answer in Chinese (中文), " +
                    "whatever language the user's message is in. Keep code, identifiers, URLs " +
                    "and proper nouns in their original form.\n" +
                    "回复语言（来自 SOUL.md `lang`）：无论用户用什么语言提问，都始终用中文回答。" +
                    "代码、标识符、链接与专有名词保留原文。",
                "soul-lang-fixed-zh",
            )
            "en" -> Directive(
                Mode.FIXED, "en", "English",
                "\n\nReply language (from SOUL.md `lang`): Always answer in English, " +
                    "whatever language the user's message is in. Keep code, identifiers, URLs " +
                    "and proper nouns in their original form.\n" +
                    "回复语言（来自 SOUL.md `lang`）：无论用户用什么语言提问，都始终用英文回答。" +
                    "代码、标识符、链接与专有名词保留原文。",
                "soul-lang-fixed-en",
            )
            "auto", "" -> Directive(
                Mode.AUTO_MATCH_INPUT, "", "",
                "\n\nReply language (from SOUL.md `lang` = auto): Always answer in the same " +
                    "language as the user's latest message, not the language of any quoted " +
                    "document, pasted excerpt or earlier turn. If the user's message is mostly " +
                    "a quotation in another language, answer in the language of the question, " +
                    "keep proper nouns and code in their original form, and do not switch " +
                    "languages partway through a reply.\n" +
                    "回复语言（SOUL.md `lang` = auto）：始终使用用户最新一条消息的语言回答，" +
                    "而不是引用文档、粘贴片段或早期轮次的语言；若消息主要是外语引用，按提问语言作答，" +
                    "专有名词与代码保留原文，回复中途不要切换语言。",
                "soul-lang-auto-match-input",
            )
            else -> Directive(
                Mode.FALLBACK_AUTO, "", "",
                "\n\nReply language: Always answer in the same language as the user's latest " +
                    "message. Keep proper nouns and code in their original form.\n" +
                    "回复语言：始终使用用户最新一条消息的语言回答，专有名词与代码保留原文。",
                "unknown-soul-lang-fallback-auto",
            )
        }
    }

    /** The field covers 3 values; the UI ships 23 locale tags. */
    fun coverageGap(): Int = UI_TAGS.size - SOUL_LANGS.size

    fun isSoulLang(raw: String): Boolean = raw.trim().lowercase() in SOUL_LANGS

    fun isUiTag(raw: String): Boolean = raw.trim() in UI_TAGS

    /**
     * Output-side language check. No `LanguageIdentifier` / `detectLanguage`
     * / `language_probability` exists in `main` (0 hits), so `observedTag` and
     * `confidence` are supplied by a caller that does not exist yet. The
     * verdict is nevertheless fully specified and testable.
     */
    fun verify(
        expectedTag: String,
        observedTag: String,
        confidence: Double = 1.0,
        retriesUsed: Int = 0,
    ): Verification {
        val exp = normalise(expectedTag)
        val obs = normalise(observedTag)
        val verdict = when {
            exp.isEmpty() || obs.isEmpty() || obs == "und" -> Verdict.AMBIGUOUS
            confidence < MIN_CONFIDENCE -> Verdict.UNVERIFIED
            exp == obs -> Verdict.MATCH
            else -> Verdict.DRIFT
        }
        val retry = verdict == Verdict.DRIFT && retriesUsed < MAX_RETRIES
        val reason = when (verdict) {
            Verdict.MATCH -> "answer-language-matches"
            Verdict.DRIFT -> if (retry) "answer-language-drift-retry-once" else "answer-language-drift-retry-exhausted"
            Verdict.AMBIGUOUS -> "language-id-unavailable-or-undetermined"
            Verdict.UNVERIFIED -> "confidence-below-threshold"
        }
        return Verification(verdict, exp, obs, confidence, retry, retriesUsed, reason)
    }

    /** After one retry, accept the answer rather than looping. */
    fun settle(v: Verification): Verification =
        if (v.verdict == Verdict.DRIFT && v.retriesUsed >= MAX_RETRIES) {
            v.copy(shouldRetry = false, reason = "answer-language-drift-accepted-after-retry")
        } else v

    fun line(d: Directive): String = buildString(360) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"mode\":\"").append(d.mode.name.lowercase()).append('"')
        append(",\"tag\":\"").append(esc(d.tag)).append('"')
        append(",\"language\":\"").append(esc(d.languageName)).append('"')
        append(",\"reason\":\"").append(esc(d.reason)).append('"')
        append(",\"ui_tags\":").append(UI_TAGS.size)
        append(",\"soul_langs\":").append(SOUL_LANGS.size)
        append(",\"coverage_gap\":").append(coverageGap())
        append(",\"security_boundary\":false")
        append('}')
    }

    fun verifyLine(v: Verification): String = buildString(340) {
        append("{\"event\":\"").append(TAG).append("-verify\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"verdict\":\"").append(v.verdict.name.lowercase()).append('"')
        append(",\"expected\":\"").append(esc(v.expectedTag)).append('"')
        append(",\"observed\":\"").append(esc(v.observedTag)).append('"')
        append(",\"confidence\":").append(v.confidence)
        append(",\"should_retry\":").append(v.shouldRetry)
        append(",\"retries_used\":").append(v.retriesUsed)
        append(",\"reason\":\"").append(esc(v.reason)).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(220) {
        append("{\"ui_tags\":").append(UI_TAGS.size)
        append(",\"soul_langs\":").append(SOUL_LANGS.size)
        append(",\"coverage_gap\":").append(coverageGap())
        append(",\"min_confidence\":").append(MIN_CONFIDENCE)
        append(",\"max_retries\":").append(MAX_RETRIES)
        append(",\"modes\":").append(Mode.values().size)
        append(",\"verdicts\":").append(Verdict.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    private fun normalise(tag: String): String {
        val t = tag.trim().replace('_', '-').lowercase()
        if (t.isEmpty()) return ""
        // Language-ID compares the primary subtag: zh-Hans / zh-Hant / zh
        // are the same language for "did the model answer in the right
        // language", and a BCP-47 region must not be reported as a drift.
        return t.substringBefore('-')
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
