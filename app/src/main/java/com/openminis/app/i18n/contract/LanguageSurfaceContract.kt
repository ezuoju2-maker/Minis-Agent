package com.openminis.app.i18n.contract

/**
 * Machine-readable capability contract for the LANGUAGE surface
 * (user-sequence board 15 / board15-1).
 *
 * Boards 08..14 declared 17 / 18 / 19 / 20 / 21 / 22 / 23 capabilities
 * (9..15 PROVIDED, 2 PARTIAL, 6 ABSENT). Board 15 declares **24
 * (16/2/6)** — one more PROVIDED row. `requiredGates()` grows from 45 to
 * **46**.
 *
 * SCOPE LINE: board 22 is "internationalisation", which owns resource
 * translation coverage, `stringResource` migration and the 84 hard-coded
 * `Text("…")` literals already documented in `docs/i18n.md`. Board 15 is
 * "language" and owns the LANGUAGE BEHAVIOUR: which tag the app resolves,
 * which language the model answers in, which script a text is written in,
 * which Locale the ASR/TTS engines use, and which direction the layout
 * flows. Neither board erases the other's work.
 *
 * Numbering note: `docs/` has no `board 15` label at all (0 hits), so this
 * board adds no new collision — same as board 14. The historical ones remain
 * and are NOT renamed: `docs/roadmap.md` + `docs/sandbox-execution.md` use
 * `board 13` for sandbox runtime audit, `docs/mcp.md` + `docs/security.md`
 * use `board 12` for MCP isolation, `docs/security.md` has four `(board 04)`
 * sections, and the remote `main` commit message itself says `(board 13)`.
 *
 * The 2 PARTIAL rows are exactly the two directions board 15 improves:
 *  - **Reply-language consistency** is the ONE real behavioural change:
 *    `SystemPromptBuilder.identitySection()` now reads `SoulMetadata.lang`
 *    and injects `ReplyLanguageGuard.directive()` into the MAIN system
 *    prompt. Before this board the field was persisted, configurable and
 *    documented but had zero effect on a normal answer. Still absent: any
 *    output-side language-ID verification / retry-once, and `soul.lang`
 *    offers only `auto / zh / en` against 23 UI locale tags.
 *  - **Script / bidi policy** gains two pure-JVM detectors emitting verdicts
 *    from real call sites, but `LocaleWrap.forceLtr()` is deliberately NOT
 *    removed (its density / fontScale compatibility fix is load-bearing),
 *    and no `LocalLayoutDirection`, `BidiFormatter` or pseudolocale is
 *    installed.
 *
 * The 6 ABSENT rows are repo-wide zero hits or documented limitations, all
 * verified with `git grep` against HEAD (kt / xml / gradle only).
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * Compose, no org.json, no network.
 */
object LanguageSurfaceContract {

    const val TAG = "language-surface"
    const val POLICY_VERSION = "board15-1"
    const val UI_LANGUAGE_TAGS = 23
    const val RESOURCE_LOCALE_DIRS = 22
    const val ASR_BUILTIN_TAGS = 17
    const val TTS_SCRIPT_REGEXES = 9
    const val BASELINE_STRINGS = 2499
    const val PROVIDED_COUNT = 16
    const val PARTIAL_COUNT = 2
    const val ABSENT_COUNT = 6

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        APP_LOCALE_23_TAGS,
        PER_APP_LOCALE_FRAMEWORK,
        LEGACY_LOCALE_WRAP,
        LOCALE_AWARE_CASE,
        TTS_SCRIPT_ROUTING,
        ASR_BCP47_TAGS,
        CHINESE_SEGMENTATION_ROUTER,
        TITLE_LANGUAGE_DIRECTIVE,
        SOUL_LANG_FIELD,
        RESOURCE_COVERAGE,
        CLDR_PLURALS,
        SPEECH_CORRECTION_VOCAB,
        VOICE_LANGUAGE_PICKER,
        LOCALE_AWARE_FORMAT,
        SENTENCE_SPLIT_SANITIZE,
        ACCUMULATED_BOARD14_CONTRACT,
        REPLY_LANGUAGE_CONSISTENCY,
        SCRIPT_BIDI_POLICY,
        OUTPUT_LANGUAGE_VERIFICATION,
        MULTILINGUAL_SCRIPT_ID,
        RTL_LAYOUT_DIRECTION,
        BIDI_TEXT_ISOLATION,
        PSEUDOLOCALE_AND_BACKPORT_QA,
        ASR_AUTO_LANGUAGE_DETECTION,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.APP_LOCALE_23_TAGS, Status.PROVIDED,
            "i18n/AppLocale.kt declares DEFAULT_LANGUAGE=\"zh\", KEY_EXPLICIT=\"app_language_explicit\" and a 23-tag SUPPORTED set (en, zh, zh-Hant, ja, ko, fr, de, ru, es, id, ms, fil, th, tr, pl, ro, pt-BR, hr, it, nl, hu, cs, fa); systemPick() maps zh+Hant/TW/HK/MO -> zh-Hant, pt -> pt-BR, unknown -> en; resolve() honours an explicit choice, hasExplicitChoice()/apply()/ensureApplied(); AppLocaleTest pins it"),
        GapFact(Gap.PER_APP_LOCALE_FRAMEWORK, Status.PROVIDED,
            "AndroidManifest.xml declares android:localeConfig=\"@xml/locales_config\" and android:supportsRtl=\"true\"; res/xml/locales_config.xml lists the same 23 tags; AppLocale.applyToFramework() sets LocaleManager.applicationLocales = LocaleList.forLanguageTags(...) on API 33+, and MainActivity.kt:447-450 reconciles the system value against the desired LocaleList. This is exactly the Android 13 per-app language shape [citation:1][citation:11][citation:21]"),
        GapFact(Gap.LEGACY_LOCALE_WRAP, Status.PROVIDED,
            "i18n/LocaleWrap.kt handles API < 33 with Locale.setDefault / LocaleList.setDefault / Configuration.setLocales / createConfigurationContext; its comment correctly warns that a fresh Configuration() loses density / screen size / fontScale and would render text at zero scale, so it derives from the existing config — a careful, load-bearing compatibility fix"),
        GapFact(Gap.LOCALE_AWARE_CASE, Status.PROVIDED,
            "i18n/LocaleAwareCase.kt exposes String.uppercaseForDisplay(), reading LocalConfiguration.locales[0] (falling back to Locale.getDefault()) and calling uppercase(locale) — the locale-sensitive form that avoids the Turkish dotted-I / dotless-i trap; LocaleWrap.parseLocale() uses Locale.forLanguageTag for BCP-47 tags [citation:2]"),
        GapFact(Gap.TTS_SCRIPT_ROUTING, Status.PROVIDED,
            "speech/TtsLocaleResolver.kt has 9 compiled Unicode-script regexes (HAN, KANA, HANGUL, CYRILLIC, GREEK, THAI, HEBREW, ARABIC, DEVANAGARI); resolve() prefers an explicit appLanguageTag, then scriptLocale(), then systemLocale, then Locale.US; candidates() degrades a region-qualified Locale to its bare language; TtsLocaleResolverTest pins it"),
        GapFact(Gap.ASR_BCP47_TAGS, Status.PROVIDED,
            "speech/RecognizerLocales.kt declares BUILTIN_TAGS with 17 BCP-47 ASR tags (en-US, zh-CN, zh-TW, ja-JP, ko-KR, es-ES, fr-FR, de-DE, it-IT, pt-BR, ru-RU, ar-SA, hi-IN, id-ID, th-TH, vi-VN, tr-TR) and recognizerTag() fills a missing region as TW for zh+Hant / CN otherwise. EXTRA_LANGUAGE-style tag selection is the documented ASR language switch [citation:4][citation:14]"),
        GapFact(Gap.CHINESE_SEGMENTATION_ROUTER, Status.PROVIDED,
            "shared/TextSegmenter.kt isMajorityChinese() samples the first 200 chars, applies a 0.5 Han-ratio threshold, returns false on ANY kana in the window and excludes whitespace from the denominator; segment()/segmentForSearch() route Chinese text to jieba and other text to SystemSegmentEngine, with posTag() for Chinese; TextSegmenterLanguageDetectionTest has 15 regressions pinning those exact boundaries"),
        GapFact(Gap.TITLE_LANGUAGE_DIRECTIVE, Status.PROVIDED,
            "ui/chat/TitlePromptLocale.kt builds titleLanguageDirective() as a bilingual (English + Chinese) instruction that pins the generated title to the interface language, allows proper nouns from a different-language conversation, and resolves zh-Hant via script/TW/HK/MO; a 22-entry humanReadable map names each language in its own script; wired into ChatViewModel.kt:11345 and SessionTitleRegenerator.kt:51 [citation:5]"),
        GapFact(Gap.SOUL_LANG_FIELD, Status.PROVIDED,
            "agent/SoulStore.kt SoulMetadata.lang defaults to \"auto\", SoulMDParser.parse()/serialize() read and write `lang: \"...\"` in SOUL.md frontmatter, and config/ConfigBuiltins.kt registers `soul.lang` as a SENSITIVE, revertable StrEnum(auto/zh/en) with an EnumLabels readable renderer and an upgrade note for older SOUL.md files"),
        GapFact(Gap.RESOURCE_COVERAGE, Status.PROVIDED,
            "22 locale-qualified res/values-* directories (cs, de, es, fa, fil, fr, hr, hu, in, it, ja, ko, ms, nl, pl, pt-rBR, ro, ru, th, tr, zh, zh-rTW) plus default values/ and values-night/; docs/i18n.md records a 2499-key English baseline, 100% zh and zh-Hant coverage, and a per-language translated/missing/coverage table. Missing keys fall back to English by design — this is a feature, not a bug [citation:12]"),
        GapFact(Gap.CLDR_PLURALS, Status.PROVIDED,
            "498 hits for <plurals / pluralStringResource / getQuantityString / quantity= across resources and Compose UI (ChatModelPickerSheet.kt:634 passes resolvedCount twice, AgentForegroundService.kt:732 uses resources.getQuantityString). This is the correct CLDR plural form with the count supplied both to select the form and to fill %1\$d [citation:12]"),
        GapFact(Gap.SPEECH_CORRECTION_VOCAB, Status.PROVIDED,
            "speech/correction/ owns PhoneticNormalizer, TypedVocabularyBuilder, VocabularyFilter, VoiceCorrectionDiff, ScreenContextBuilder, CorrectionContextBuilder, CorrectionAdmission and CorrectionFallback; VoiceMixedTermRestoreTest pins mixed-script term restoration, and ~10 more correction tests pin consent, signals and diffing — the vocabulary layer of code-switching is already here"),
        GapFact(Gap.VOICE_LANGUAGE_PICKER, Status.PROVIDED,
            "ui/chat/SpeechLanguagePickerSheet.kt, ui/chat/voice/VoiceInputPickerSheet.kt, VoiceScreenContext.kt, VoiceSendGate.kt and VoiceTranscriptEditor.kt own the in-app language picker, voice-input context and transcript editing, with VoiceScreenContextTest / VoiceTranscriptEditorTest / VoiceSendBusyTest"),
        GapFact(Gap.LOCALE_AWARE_FORMAT, Status.PROVIDED,
            "270 hits for SimpleDateFormat / DateTimeFormatter / NumberFormat / String.format / Locale.getDefault; AppBuildInfo.kt:33 and SubAgentTermination.kt:115 use Locale.US for stable machine-readable timestamps, QoderApi.kt:641 uses Locale.getDefault() for user-facing dates, and CheckinWeek.kt:17 pins an ISO formatter to UTC. That is the correct split between machine formats and user display [citation:6][citation:16]"),
        GapFact(Gap.SENTENCE_SPLIT_SANITIZE, Status.PROVIDED,
            "speech/SpeechSentenceSplitter.kt (SpeechSentenceSplitterTest), VoiceTextSanitizer.kt (VoiceTextSanitizerTest), SkippableAsrAttempts.kt, RecognizerFallback.kt, RecognizerErrorCodes.kt and VoiceAsrRetry.kt own transcript sentence boundaries, sanitisation, error classification and retry isolation"),
        GapFact(Gap.ACCUMULATED_BOARD14_CONTRACT, Status.PROVIDED,
            "ui/chat/contract/UiSurfaceContract.kt still declares 23 capabilities (15 PROVIDED / 2 PARTIAL / 6 ABSENT) with 45 requiredGates(); boards 08-13 contracts keep their 17/18/19/20/21/22 counts and policy_version strings; ChatViewModel still emits all seven contract lines on the send path"),

        GapFact(Gap.REPLY_LANGUAGE_CONSISTENCY, Status.PARTIAL,
            "board 15 adds ReplyLanguageGuard.directive() and REALLY injects it into the MAIN system prompt: SystemPromptBuilder.identitySection() in agent/SoulStore.kt now reads SoulMetadata.lang (previously only name/style/body) and appends a bilingual instruction on all three return paths. `zh`/`en` pin the answer language; `auto` pins it to the user's latest message rather than to a quoted document or an earlier turn; an unknown value falls back to auto. ChatViewModel emits a directive verdict on every request",
            residual = "there is NO output-side language-ID verification and no retry-once — `LanguageIdentifier` / `identifyLanguage` / `detectLanguage` / `language_probability` are 0 hits in main. `soul.lang` offers only auto/zh/en against 23 UI locale tags (coverage gap = 20), so a French or Persian UI user cannot pin French or Persian as a reply language. The old `styleBlock()` meta text merely mentioned a \"default match-the-user's-language rule\" without ever emitting it. The directive is a prompt instruction, not a guarantee; a long foreign quotation can still drag a reply off-language [citation:5][citation:15]",
            mitigation = "ReplyLanguageGuard.verify() specifies MATCH / DRIFT / AMBIGUOUS / UNVERIFIED with a 0.60 confidence floor and exactly one retry, and settle() accepts a still-drifting answer after that retry instead of looping. It is an assertable verdict today, not an installed pipeline"),
        GapFact(Gap.SCRIPT_BIDI_POLICY, Status.PARTIAL,
            "board 15 adds ScriptLanguageDetector (10 Unicode scripts, per-script char counts and ratios, dominant/secondary, confidence, MIXED_MIN_RATIO=0.15 code-switching verdict, RTL-present and needs-bidi-wrap flags) and BidiLanguageGuard (8 RTL language subtags, FORCED_LTR conflict detection, mirror/keep icon policy, BidiFormatter-needed verdict). LocaleWrap.wrap() emits a bidi verdict and ChatViewModel emits a script profile of the assembled system prompt from real call sites. TtsLocaleResolver is deliberately left byte-identical: it is exercised by pure-JVM TtsLocaleResolverTest and must not take an Android logging dependency",
            residual = "`LocaleWrap.forceLtr()` is deliberately NOT removed — its density / fontScale compatibility fix is load-bearing — so `fa` and `ar` remain declared RTL locales that always render LTR. `LocalLayoutDirection`, `LayoutDirection.Rtl`, `BidiFormatter`, `unicodeWrap` and `TextDirection.Rtl` are 0 hits in main; there is no `CompositionLocalProvider` override, no RTL preview, no screenshot baseline and no mirror/keep review for directional icons [citation:3][citation:13]",
            mitigation = "BidiLanguageGuard.inspect() names five concrete conflicts including RTL_LOCALE_FORCED_LTR, and icon() returns MIRROR / KEEP / REVIEW so every directional glyph gets an explicit decision instead of a blanket flip"),

        GapFact(Gap.OUTPUT_LANGUAGE_VERIFICATION, Status.ABSENT,
            "0 hits for LanguageIdentifier / identifyLanguage / detectLanguage / languageProbability / language_probability in main; no ML Kit language-ID, no answer-side check, no retry-once",
            residual = "the mainstream playbook says to name the user's language in the system prompt of EVERY AI feature, take it from the saved locale rather than guessing from input text, then detect each answer's language with a small language-ID library and retry once on a mismatch; an eval case sends English input for a German-locale user and requires the detector to label the answer `de` in at least 19 of 20 runs [citation:5]. Model language drift is a well-documented failure: system prompt in language A + a long user message in language B makes recency/length win, few-shot examples in mixed languages teach \"both are fine\", and a long foreign quotation echoes the quoted language [citation:15]. The repo has no answer-side detector at all, only the new prompt-side directive",
            mitigation = "ReplyLanguageGuard.verify() / settle() fully specify the missing check (confidence floor, primary-subtag comparison, one retry, accept-after-retry) so it can be wired to a future language-ID library without redesign"),
        GapFact(Gap.MULTILINGUAL_SCRIPT_ID, Status.ABSENT,
            "0 hits for languageConfidence / code.?switch / mixed.?language / scriptDetection in main; the only detection is TextSegmenter.isMajorityChinese() (binary Han vs not-Han) and TtsLocaleResolver.scriptLocale() (first-matching regex wins)",
            residual = "neither existing detector can say \"this reply is 70% Han / 22% Latin, therefore mixed\", expose a confidence to gate a retry, or flag that an RTL script is present on the same line as LTR text. Whisper performs automatic language detection with a language-probability distribution (ALD accuracy >95% on major languages) and explicitly setting a known language improves accuracy by roughly 3-8%; code-switched and low-resource audio remain hard cases [citation:9][citation:19]. A 200-char sample window plus a 0.5 threshold also cannot distinguish a Chinese-dominant reply from a Japanese one beyond the kana early-exit",
            mitigation = "ScriptLanguageDetector.analyse() adds counts, ratios, a dominant script, confidence, a code-switching verdict, an RTL-present flag and an `und` suggested tag for mixed text; ChatViewModel emits that profile for the assembled system prompt on the send path"),
        GapFact(Gap.RTL_LAYOUT_DIRECTION, Status.ABSENT,
            "0 hits for LocalLayoutDirection / LayoutDirection.Rtl / LayoutDirection.Ltr in main; AndroidManifest.xml DOES declare android:supportsRtl=\"true\", and `fa` is in both AppLocale.SUPPORTED and locales_config.xml (2389/2499 strings translated per docs/i18n.md)",
            residual = "LocaleWrap.forceLtr(base) runs on EVERY API 33+ context, and on API < 33 it calls config.setLayoutDirection(Locale.ENGLISH) whenever getLayoutDirectionFromLocale(locale) is RTL. The app therefore ships a Persian translation set it never displays right-to-left. RTL practice requires start/end instead of left/right, LocalLayoutDirection overrides for previews and tests, @Preview(locale = \"ar\") plus ar-XB, mirrored directional icons, and a layout assertion in CI that a start-edge control actually sits on the right; bounds alone cannot see whether the icon inside still points the wrong way [citation:3][citation:13][citation:8]",
            mitigation = "BidiLanguageGuard.inspect() reports RTL_LOCALE_FORCED_LTR from the real LocaleWrap.wrap() call, so the contradiction is visible in telemetry instead of silently shipped"),
        GapFact(Gap.BIDI_TEXT_ISOLATION, Status.ABSENT,
            "0 hits for BidiFormatter / unicodeWrap / TextDirection.Rtl in main",
            residual = "an LTR proper noun, filename, code identifier or URL embedded in an RTL sentence needs BidiFormatter.unicodeWrap() (or equivalent isolate marks) or the surrounding punctuation reorders incorrectly; pseudolocale ar-XB uses exactly the per-word RLO/PDF marks to surface these bugs [citation:3]. The repo renders mixed-script model output (code fences, tables, Markdown, tool JSON) with no bidi isolation at all, while TtsLocaleResolver already recognises ARABIC and HEBREW scripts",
            mitigation = "ScriptLanguageDetector.needsBidiWrap and BidiLanguageGuard.bidiWrapNeeded() make the condition explicit; BidiLanguageGuard.inspect() reports NO_BIDI_ISOLATION as one of its five conflicts"),
        GapFact(Gap.PSEUDOLOCALE_AND_BACKPORT_QA, Status.ABSENT,
            "0 hits for isPseudoLocalesEnabled / pseudoLocalesEnabled / en-XA / ar-XB / resConfigs / resourceConfigurations AND 0 hits for AppCompatDelegate.setApplicationLocales / autoStoreLocales / LocaleManager.setOverrideLocaleConfig in kt + xml + gradle",
            residual = "there is no debug pseudolocale build, so the ~30% text expansion of en-XA and the bidi mirroring of ar-XB are never exercised; no resConfigs means library-module locales are shipped unfiltered; no screenshot golden set or per-locale truncation CI gate exists. docs/i18n.md itself records ~84 hard-coded `Text(\"…\")` literals that never change on a language switch — a pseudolocale render would flag exactly those as un-pseudolocalised [citation:3][citation:8][citation:18]. Android 13+ per-app language is implemented, but the recommended AppCompatDelegate / autoStoreLocales backport for API <= 32 is absent; the repo uses its own LocaleWrap instead [citation:1][citation:11]",
            mitigation = "the 84 literals and the 22-locale coverage table are already documented in docs/i18n.md, and board 22 owns their migration; board 15 only makes the QA gap explicit and keeps TtsLocaleResolver / AppLocale pure-JVM"),
        GapFact(Gap.ASR_AUTO_LANGUAGE_DETECTION, Status.ABSENT,
            "speech/RecognizerLocales.kt is a static 17-tag table; 0 hits for automatic language detection, language probability, per-segment language switching or code-switched transcription in the ASR pipeline",
            residual = "the system ASR path takes a single EXTRA_LANGUAGE-style tag per utterance, so a user who code-switches mid-sentence or speaks a language other than the selected tag gets no adaptation; cloud ASR protocols (CloudAsrProtocols.kt) carry a `language` field but no detected-language confidence. Whisper-style ALD produces a language-probability distribution and can transcribe mixed-language clips, while low-resource languages still show elevated WER [citation:9][citation:19]. There is also no coupling between the app UI language and the ASR tag: a user who sets the UI to French can still be transcribing with a stale zh-CN tag",
            mitigation = "ScriptLanguageDetector.analyse() gives a transcript-level script profile that a future per-segment ASR language switch could consume; RecognizerLocales.recognizerTag() already converts an app tag into a valid ASR tag"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "app_locale_23_tags", "per_app_locale_framework", "legacy_locale_wrap",
            "locale_aware_case", "tts_script_routing", "asr_bcp47_tags",
            "chinese_segmentation_router", "title_language_directive",
            "soul_lang_field", "resource_coverage", "cldr_plurals",
            "speech_correction_vocab", "voice_language_picker",
            "locale_aware_format", "sentence_split_sanitize",
            "accumulated_board14_contract",
        )
        if (status(Gap.REPLY_LANGUAGE_CONSISTENCY) != Status.PROVIDED) {
            gates += listOf("reply_language_directive_injected", "soul_lang_read_in_identity",
                "auto_matches_latest_message", "fixed_zh_en_pin", "unknown_lang_fallback",
                "bilingual_instruction", "coverage_gap_23_vs_3", "no_output_verification")
        }
        if (status(Gap.SCRIPT_BIDI_POLICY) != Status.PROVIDED) {
            gates += listOf("script_char_ratio", "mixed_script_verdict", "script_confidence",
                "rtl_present_flag", "force_ltr_conflict", "mirror_keep_icon_policy",
                "bidi_wrap_condition", "tts_and_localewrap_verdicts")
        }
        gates += listOf(
            "output_language_verification_gap", "language_id_library_gap",
            "retry_once_gap", "reply_language_eval_gap", "multilingual_script_id_gap",
            "code_switching_gap", "rtl_layout_direction_gap",
            "local_layout_direction_gap", "bidi_isolation_gap", "bidi_formatter_gap",
            "pseudolocale_gap", "resconfigs_gap", "asr_auto_language_gap",
        )
        gates += "language_surface_audit_line"
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No message text, no transcript. */
    fun line(modelId: String = ""): String = buildString(860) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(96))).append('"')
        }
        append(",\"ui_language_tags\":").append(UI_LANGUAGE_TAGS)
        append(",\"resource_locale_dirs\":").append(RESOURCE_LOCALE_DIRS)
        append(",\"asr_builtin_tags\":").append(ASR_BUILTIN_TAGS)
        append(",\"tts_script_regexes\":").append(TTS_SCRIPT_REGEXES)
        append(",\"baseline_strings\":").append(BASELINE_STRINGS)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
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
