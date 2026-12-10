package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import com.openminis.app.i18n.contract.LanguageSurfaceContract.Gap
import com.openminis.app.i18n.contract.LanguageSurfaceContract.Status
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LanguageSurfaceWiringTest {

    private val M = LanguageSurfaceContract

    // ---- 24-capability contract ---------------------------------------------

    @Test fun `there are 24 capabilities with 16 provided 2 partial and 6 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(24, M.GAPS.size)
        assertEquals(16, p)
        assertEquals(2, part)
        assertEquals(6, a)
        assertEquals(24, p + part + a)
        assertEquals(16, M.PROVIDED_COUNT)
        assertEquals(2, M.PARTIAL_COUNT)
        assertEquals(6, M.ABSENT_COUNT)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = Gap.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the sixteen pre existing language capabilities are provided`() {
        for (g in listOf(
            Gap.APP_LOCALE_23_TAGS, Gap.PER_APP_LOCALE_FRAMEWORK,
            Gap.LEGACY_LOCALE_WRAP, Gap.LOCALE_AWARE_CASE,
            Gap.TTS_SCRIPT_ROUTING, Gap.ASR_BCP47_TAGS,
            Gap.CHINESE_SEGMENTATION_ROUTER, Gap.TITLE_LANGUAGE_DIRECTIVE,
            Gap.SOUL_LANG_FIELD, Gap.RESOURCE_COVERAGE, Gap.CLDR_PLURALS,
            Gap.SPEECH_CORRECTION_VOCAB, Gap.VOICE_LANGUAGE_PICKER,
            Gap.LOCALE_AWARE_FORMAT, Gap.SENTENCE_SPLIT_SANITIZE,
            Gap.ACCUMULATED_BOARD14_CONTRACT,
        )) {
            assertEquals("$g", Status.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(Status.PARTIAL, M.status(Gap.REPLY_LANGUAGE_CONSISTENCY))
        assertEquals(Status.PARTIAL, M.status(Gap.SCRIPT_BIDI_POLICY))
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            Gap.OUTPUT_LANGUAGE_VERIFICATION, Gap.MULTILINGUAL_SCRIPT_ID,
            Gap.RTL_LAYOUT_DIRECTION, Gap.BIDI_TEXT_ISOLATION,
            Gap.PSEUDOLOCALE_AND_BACKPORT_QA, Gap.ASR_AUTO_LANGUAGE_DETECTION,
        )) {
            assertEquals("$g", Status.ABSENT, M.status(g))
        }
        assertEquals(6, M.absent().size)
    }

    @Test fun `all six ABSENT rows are repo wide zero hits`() {
        for (g in M.absent()) {
            assertTrue("$g", M.BY_GAP.getValue(g).evidence.contains("0 hits"))
        }
    }

    @Test fun `the reply language evidence names the real injection`() {
        val f = M.BY_GAP.getValue(Gap.REPLY_LANGUAGE_CONSISTENCY)
        assertTrue(f.evidence.contains("ReplyLanguageGuard.directive"))
        assertTrue(f.evidence.contains("SystemPromptBuilder.identitySection"))
        assertTrue(f.evidence.contains("SoulMetadata.lang"))
        assertTrue(f.residual.contains("LanguageIdentifier"))
        assertTrue(f.residual.contains("coverage gap = 20"))
        assertTrue(f.mitigation.contains("retry-once") || f.mitigation.contains("one retry"))
    }

    @Test fun `the script bidi evidence names the pure JVM boundary`() {
        val f = M.BY_GAP.getValue(Gap.SCRIPT_BIDI_POLICY)
        assertTrue(f.evidence.contains("ScriptLanguageDetector"))
        assertTrue(f.evidence.contains("BidiLanguageGuard"))
        assertTrue(f.evidence.contains("byte-identical"))
        assertTrue(f.residual.contains("forceLtr"))
        assertTrue(f.residual.contains("BidiFormatter"))
    }

    @Test fun `the RTL gap names the fa contradiction`() {
        val f = M.BY_GAP.getValue(Gap.RTL_LAYOUT_DIRECTION)
        assertTrue(f.evidence.contains("supportsRtl"))
        assertTrue(f.evidence.contains("fa"))
        assertTrue(f.residual.contains("forceLtr"))
    }

    @Test fun `the output verification gap cites the playbook`() {
        val f = M.BY_GAP.getValue(Gap.OUTPUT_LANGUAGE_VERIFICATION)
        assertTrue(f.residual.contains("19 of 20") || f.residual.contains("retry once"))
        assertTrue(f.residual.contains("drift"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "app_locale_23_tags", "per_app_locale_framework", "legacy_locale_wrap",
            "locale_aware_case", "tts_script_routing", "asr_bcp47_tags",
            "chinese_segmentation_router", "title_language_directive",
            "soul_lang_field", "resource_coverage", "cldr_plurals",
            "speech_correction_vocab", "voice_language_picker",
            "locale_aware_format", "sentence_split_sanitize",
            "accumulated_board14_contract",
            "reply_language_directive_injected", "soul_lang_read_in_identity",
            "auto_matches_latest_message", "fixed_zh_en_pin", "unknown_lang_fallback",
            "bilingual_instruction", "coverage_gap_23_vs_3", "no_output_verification",
            "script_char_ratio", "mixed_script_verdict", "script_confidence",
            "rtl_present_flag", "force_ltr_conflict", "mirror_keep_icon_policy",
            "bidi_wrap_condition", "tts_and_localewrap_verdicts",
            "output_language_verification_gap", "language_id_library_gap",
            "retry_once_gap", "reply_language_eval_gap",
            "multilingual_script_id_gap", "code_switching_gap",
            "rtl_layout_direction_gap", "local_layout_direction_gap",
            "bidi_isolation_gap", "bidi_formatter_gap",
            "pseudolocale_gap", "resconfigs_gap", "asr_auto_language_gap",
            "language_surface_audit_line",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(46, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("language-surface", j.getString("event"))
        assertEquals("board15-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(23, j.getInt("ui_language_tags"))
        assertEquals(22, j.getInt("resource_locale_dirs"))
        assertEquals(17, j.getInt("asr_builtin_tags"))
        assertEquals(9, j.getInt("tts_script_regexes"))
        assertEquals(2499, j.getInt("baseline_strings"))
        assertEquals(24, j.getInt("capabilities"))
        assertEquals(16, j.getInt("provided"))
        assertEquals(2, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertEquals(46, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("output_language_verification"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no message text`() {
        val s = M.line()
        assertFalse(s.contains("parts_json"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("TOP-SECRET"))
    }

    // ---- pure JVM / numbering -----------------------------------------------

    @Test fun `all four new objects stay pure JVM`() {
        for (f in listOf(
            "i18n/contract/ReplyLanguageGuard.kt",
            "i18n/contract/ScriptLanguageDetector.kt",
            "i18n/contract/BidiLanguageGuard.kt",
            "i18n/contract/LanguageSurfaceContract.kt",
        )) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `the contract documents the numbering landscape`() {
        val s = ProductionSources.read("i18n/contract/LanguageSurfaceContract.kt")
        assertTrue(s.contains("no `board 15` label"))
        assertTrue(s.contains("board 13"))
        assertTrue(s.contains("board 12"))
        assertTrue(s.contains("(board 04)"))
        assertTrue(s.contains("grows from 45 to"))
        assertTrue(s.contains("fun requiredGates("))
    }

    @Test fun `the contract separates board 15 from board 22`() {
        val s = ProductionSources.read("i18n/contract/LanguageSurfaceContract.kt")
        assertTrue(s.contains("board 22"))
        assertTrue(s.contains("SCOPE LINE"))
        assertTrue(s.contains("84 hard-coded"))
    }

    // ---- wiring -------------------------------------------------------------

    @Test fun `SoulStore really reads soul lang and injects on three paths`() {
        val s = ProductionSources.read("agent/SoulStore.kt")
        assertTrue(s.contains("file?.metadata?.lang"))
        assertTrue(s.contains("ReplyLanguageGuard"))
        assertTrue(s.contains("replyLanguage.line(replyDirective)"))
        assertEquals(3, s.split("replyDirective.text").size - 1)
        assertTrue(s.contains("default match-the-user's-language rule"))
    }

    @Test fun `ChatViewModel emits the language contract and a script profile`() {
        val s = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(s.contains("LanguageSurfaceContract.line("))
        assertTrue(s.contains("UiSurfaceContract.line("))
        assertTrue(s.contains("SessionSurfaceContract.line("))
        assertTrue(s.contains("ScriptLanguageDetector"))
        assertTrue(s.contains("scriptDetector.analyse("))
        assertTrue(s.contains("baseSystemPrompt.orEmpty().take(scriptDetector.SAMPLE_WINDOW)"))
    }

    @Test fun `LocaleWrap emits the bidi verdict and keeps forceLtr`() {
        val s = ProductionSources.read("i18n/LocaleWrap.kt")
        assertTrue(s.contains("BidiLanguageGuard"))
        assertTrue(s.contains("bidi.inspect("))
        assertTrue(s.contains("forceLtrApplied = true"))
        assertTrue(s.contains("private fun forceLtr("))
        assertTrue(s.contains("setLayoutDirection(Locale.ENGLISH)"))
    }

    @Test fun `TtsLocaleResolver stays a pure JVM unit test target`() {
        val s = ProductionSources.read("speech/TtsLocaleResolver.kt")
        assertTrue(s.contains("fun resolve("))
        assertTrue(s.contains("fun scriptLocale("))
        assertFalse(s.contains("AppLogger"))
        assertFalse(s.contains("android.util.Log"))
        assertFalse(s.contains("ScriptLanguageDetector"))
    }

    // ---- accumulated source contracts --------------------------------------

    @Test fun `boards 08 through 14 contracts keep their version strings`() {
        assertTrue(ProductionSources.read("mcp/McpSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board08-1\""))
        assertTrue(ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board09-1\""))
        assertTrue(ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
            .contains("POLICY_VERSION = \"board10-1\""))
        assertTrue(ProductionSources.read("provider/contract/ModelAccessSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board11-1\""))
        assertTrue(ProductionSources.read("account/contract/AccountSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board12-1\""))
        assertTrue(ProductionSources.read("data/session/contract/SessionSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board13-1\""))
        assertTrue(ProductionSources.read("ui/chat/contract/UiSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board14-1\""))
        assertEquals("board15-1", M.POLICY_VERSION)
    }

    @Test fun `the pre existing language implementation is still on source`() {
        assertTrue(ProductionSources.read("i18n/AppLocale.kt")
            .contains("DEFAULT_LANGUAGE = \"zh\""))
        assertTrue(ProductionSources.read("i18n/AppLocale.kt")
            .contains("LocaleManager"))
        assertTrue(ProductionSources.read("i18n/LocaleAwareCase.kt")
            .contains("uppercase(locale)"))
        assertTrue(ProductionSources.read("speech/RecognizerLocales.kt")
            .contains("BUILTIN_TAGS"))
        assertTrue(ProductionSources.read("speech/TtsLocaleResolver.kt")
            .contains("private val KANA"))
        assertTrue(ProductionSources.read("shared/TextSegmenter.kt")
            .contains("CHINESE_THRESHOLD = 0.5"))
        assertTrue(ProductionSources.read("ui/chat/TitlePromptLocale.kt")
            .contains("titleLanguageDirective"))
        assertTrue(ProductionSources.read("config/ConfigBuiltins.kt")
            .contains("Preferred response language"))
        assertTrue(ProductionSources.read("agent/SoulStore.kt")
            .contains("lang = \"auto\""))
    }

    @Test fun `the board 11 12 13 14 send path wiring is untouched`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("ProviderWireContract.RequestShape(needsTools = true)"))
        assertTrue(vm.contains("if (!admission.admitted) continue"))
        assertTrue(vm.contains("accountGuard.classify429("))
        assertTrue(vm.contains("SessionSurfaceContract.line("))
        assertTrue(vm.contains("UiSurfaceContract.line("))
        assertTrue(vm.contains("LanguageSurfaceContract.line("))
    }

    @Test fun `the six board 15 zero hit gaps are still zero in production code`() {
        // Comments name the missing APIs on purpose; strip KDoc / line
        // comments / string literals and check compiled-shaped code only.
        val whole = StringBuilder()
        for (f in listOf("agent/SoulStore.kt", "ui/chat/ChatViewModel.kt",
            "i18n/LocaleWrap.kt", "i18n/AppLocale.kt",
            "speech/TtsLocaleResolver.kt", "speech/RecognizerLocales.kt")) {
            whole.append(strip(ProductionSources.read(f)))
        }
        for (pat in listOf("LanguageIdentifier", "identifyLanguage",
            "detectLanguage", "language_probability",
            "LocalLayoutDirection", "LayoutDirection.Rtl",
            "BidiFormatter", "unicodeWrap", "isPseudoLocalesEnabled",
            "resConfigs", "AppCompatDelegate")) {
            assertFalse("unexpected real hit: $pat", whole.contains(pat))
        }
    }

    @Test fun `docs i18n gained the board 15 section`() {
        val doc = listOf(File("../docs/i18n.md"),
            File("docs/i18n.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# 国际化与语言", "## 覆盖率", "## 检查方式",
            "## 语言行为（用户序列板块 15 / board15-1）",
            "24 项能力：16 PROVIDED / 2 PARTIAL / 6 ABSENT",
            "从 45 增至 **46**", "board15-1", "没有 `board 15` 标签",
            "板块 22", "`soul.lang` 是死字段", "forceLtr",
            "ReplyLanguageGuard.kt", "ScriptLanguageDetector.kt",
            "BidiLanguageGuard.kt", "LanguageSurfaceContract.kt",
            "3 个返回路径", "逐字节不变", "TtsLocaleResolverTest",
            "security_boundary: false", "本地没有真实 Kotlin 构建",
            "沙箱运行时审计", "board 13", "board 12", "(board 04)",
        )) {
            assertTrue("docs/i18n.md missing $marker", s.contains(marker))
        }
    }

    @Test fun `the security and architecture docs keep their accumulated sections`() {
        val sec = listOf(File("../docs/security.md"),
            File("docs/security.md")).firstOrNull { it.isFile }
        if (sec != null) {
            assertTrue(sec.readText().contains(
                "## 十二、账号授权与配额（用户序列板块 12 / board12-1）"))
        }
        val arch = listOf(File("../docs/architecture.md"),
            File("docs/architecture.md")).firstOrNull { it.isFile }
        if (arch != null) {
            val s = arch.readText()
            assertTrue(s.contains("## Session persistence (user-sequence board 13 / board13-1)"))
            assertTrue(s.contains("## UI and streaming rendering (user-sequence board 14 / board14-1)"))
        }
    }

    // A small Kotlin-aware lexer so comments do not fake a zero-hit result.
    private fun strip(src: String): String {
        val out = StringBuilder(); var i = 0; val n = src.length
        while (i < n) {
            val c = src[i]
            if (c == '/' && i + 1 < n && src[i + 1] == '/') {
                val j = src.indexOf('\n', i + 2); i = if (j < 0) n else j; continue
            }
            if (c == '/' && i + 1 < n && src[i + 1] == '*') {
                val j = src.indexOf("*/", i + 2); i = if (j < 0) n else j + 2; continue
            }
            if (c == '"' && src.startsWith("\"\"\"", i)) {
                val j = src.indexOf("\"\"\"", i + 3); i = if (j < 0) n else j + 3
                out.append(' '); continue
            }
            if (c == '"') {
                i++
                while (i < n) {
                    if (src[i] == '\\') { i += 2; continue }
                    if (src[i] == '"') { i++; break }
                    i++
                }
                out.append(' '); continue
            }
            out.append(c); i++
        }
        return out.toString()
    }
}
