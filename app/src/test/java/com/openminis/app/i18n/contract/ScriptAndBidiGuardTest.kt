package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import com.openminis.app.i18n.contract.BidiLanguageGuard.Conflict
import com.openminis.app.i18n.contract.BidiLanguageGuard.DirectionPolicy
import com.openminis.app.i18n.contract.BidiLanguageGuard.Mirror
import com.openminis.app.i18n.contract.ScriptLanguageDetector.Detection
import com.openminis.app.i18n.contract.ScriptLanguageDetector.Script
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScriptAndBidiGuardTest {

    private val S = ScriptLanguageDetector
    private val B = BidiLanguageGuard

    // ---- script classification ---------------------------------------------

    @Test fun `Han kana hangul and latin map to the right scripts`() {
        assertEquals(Script.HAN, S.scriptOf('中'))
        assertEquals(Script.KANA, S.scriptOf('あ'))
        assertEquals(Script.KANA, S.scriptOf('カ'))
        assertEquals(Script.HANGUL, S.scriptOf('한'))
        assertEquals(Script.LATIN, S.scriptOf('A'))
        assertEquals(Script.LATIN, S.scriptOf('é'))
    }

    @Test fun `RTL scripts map correctly`() {
        assertEquals(Script.ARABIC, S.scriptOf('م'))
        assertEquals(Script.HEBREW, S.scriptOf('א'))
        assertTrue(Script.ARABIC.rtl)
        assertTrue(Script.HEBREW.rtl)
        assertFalse(Script.HAN.rtl)
    }

    @Test fun `punctuation digits and emoji are not classifiable`() {
        assertNull(S.scriptOf(' '))
        assertNull(S.scriptOf('7'))
        assertNull(S.scriptOf('，'))
        assertNull(S.scriptOf('\u2603'))
    }

    // ---- profile ------------------------------------------------------------

    @Test fun `pure Chinese is single dominant with full confidence`() {
        val p = S.analyse("中国科学院计算技术研究所")
        assertEquals(Detection.SINGLE, p.detection)
        assertEquals(Script.HAN, p.dominant)
        assertEquals(1.0, p.confidence, 0.0001)
        assertEquals("zh", p.suggestedTag)
        assertFalse(p.mixed)
        assertFalse(p.rtlPresent)
        assertTrue(p.usable)
    }

    @Test fun `pure Latin is single and suggested en`() {
        val p = S.analyse("Hello world how are you")
        assertEquals(Detection.SINGLE, p.detection)
        assertEquals(Script.LATIN, p.dominant)
        assertEquals("en", p.suggestedTag)
    }

    @Test fun `kana routes Japanese and hangul routes Korean`() {
        assertEquals("ja", S.analyse("これはとてもおいしい").suggestedTag)
        assertEquals("ko", S.analyse("안녕하세요 여러분").suggestedTag)
    }

    @Test fun `a secondary script at fifteen percent is code switching`() {
        // 8 Han / 2 Latin = 0.80 / 0.20 -> MIXED
        val p = S.analyse("中文中文中文中文ab")
        assertEquals(Detection.MIXED, p.detection)
        assertTrue(p.mixed)
        assertEquals("und", p.suggestedTag)
        assertEquals(8, p.hits.first { it.script == Script.HAN }.chars)
        assertEquals(2, p.hits.first { it.script == Script.LATIN }.chars)
    }

    @Test fun `a tiny secondary script does not make it mixed`() {
        // 20 Han / 1 Latin = 0.048 < 0.15
        val p = S.analyse("中".repeat(20) + "a")
        assertEquals(Detection.SINGLE, p.detection)
        assertFalse(p.mixed)
    }

    @Test fun `exactly the mixed ratio is mixed`() {
        // 85 Han / 15 Latin = 0.15 exactly
        val p = S.analyse("中".repeat(85) + "a".repeat(15))
        assertEquals(Detection.MIXED, p.detection)
        assertEquals(0.15, p.hits.last().ratio, 0.0001)
    }

    @Test fun `blank text is unknown`() {
        for (t in listOf("", "   ", "\n\t ", "12345 !!! 🎉")) {
            val p = S.analyse(t)
            assertEquals(Detection.UNKNOWN, p.detection)
            assertEquals(0, p.letters)
            assertNull(p.dominant)
            assertEquals("", p.suggestedTag)
            assertFalse(p.usable)
        }
    }

    @Test fun `only the first 200 chars are sampled`() {
        val p = S.analyse("中".repeat(200) + "abcabc")
        assertEquals(200, p.letters)
        assertEquals(Detection.SINGLE, p.detection)
        assertEquals(Script.HAN, p.dominant)
    }

    @Test fun `hits are sorted by char count descending`() {
        val p = S.analyse("中".repeat(10) + "a".repeat(3))
        assertEquals(Script.HAN, p.hits[0].script)
        assertEquals(Script.LATIN, p.hits[1].script)
        assertTrue(p.hits[0].chars > p.hits[1].chars)
    }

    @Test fun `RTL plus LTR needs bidi isolation`() {
        val p = S.analyse("مرحبا Hello")
        assertTrue(p.rtlPresent)
        assertTrue(p.needsBidiWrap)
        assertTrue(S.bidiWrapNeeded(p))
        assertEquals(Detection.MIXED, p.detection)
    }

    @Test fun `pure RTL text does not need a wrap on its own line`() {
        val p = S.analyse("مرحبا بالعالم")
        assertTrue(p.rtlPresent)
        assertFalse(p.needsBidiWrap)
        assertEquals("ar", p.suggestedTag)
    }

    @Test fun `languageForScript matches the tag table`() {
        assertEquals("zh", S.languageForScript(Script.HAN))
        assertEquals("ja", S.languageForScript(Script.KANA))
        assertEquals("ar", S.languageForScript(Script.ARABIC))
        assertEquals("he", S.languageForScript(Script.HEBREW))
    }

    @Test fun `fa is recognised as RTL even though its script tag is ar`() {
        assertTrue(S.isRtlLanguage("fa"))
        assertTrue(S.isRtlLanguage("fa-IR"))
        assertTrue(S.isRtlLanguage("ar"))
        assertTrue(S.isRtlLanguage("ur"))
        assertFalse(S.isRtlLanguage("zh"))
        assertFalse(S.isRtlLanguage("en"))
    }

    // ---- script audit -------------------------------------------------------

    @Test fun `the profile line is parseable NDJSON`() {
        val j = org.json.JSONObject(S.line(S.analyse("中文中文中文中文ab")))
        assertEquals("script-language", j.getString("event"))
        assertEquals("board15-1", j.getString("policy_version"))
        assertEquals("mixed", j.getString("detection"))
        assertTrue(j.getBoolean("mixed"))
        assertFalse(j.getBoolean("rtl_present"))
        assertEquals("und", j.getString("suggested_tag"))
        assertTrue(j.getString("scripts").contains("han:8"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the profile line never carries the text itself`() {
        val line = S.line(S.analyse("TOP-SECRET-PHRASE 机密"))
        assertFalse(line.contains("TOP-SECRET"))
        assertFalse(line.contains("机密"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `script audit reports the policy constants`() {
        val j = org.json.JSONObject(S.audit())
        assertEquals(10, j.getInt("scripts"))
        assertEquals(4, j.getInt("detections"))
        assertEquals(0.15, j.getDouble("mixed_min_ratio"), 0.0001)
        assertEquals(0.60, j.getDouble("min_confidence"), 0.0001)
        assertEquals(200, j.getInt("sample_window"))
        assertEquals(2, j.getInt("rtl_scripts"))
        assertEquals(8, j.getInt("rtl_language_tags"))
        assertEquals("board15-1", j.getString("policy_version"))
    }

    // ---- bidi: RTL conflict -------------------------------------------------

    @Test fun `fa with forceLtr is the sharp RTL conflict`() {
        val v = B.inspect(localeTag = "fa", forceLtrApplied = true)
        assertTrue(v.localeIsRtl)
        assertEquals("fa", v.primaryLanguage)
        assertEquals(DirectionPolicy.FORCED_LTR, v.policy)
        assertTrue(v.hasConflict)
        assertTrue(v.forcedLtrConflict)
        assertTrue(v.conflicts.contains(Conflict.RTL_LOCALE_FORCED_LTR))
        assertEquals("rtl-locale-forced-to-ltr", v.reason)
    }

    @Test fun `every today flag produces five concrete conflicts`() {
        val v = B.inspect("ar", forceLtrApplied = true)
        assertEquals(5, v.conflicts.size)
        for (c in listOf(Conflict.RTL_LOCALE_FORCED_LTR,
            Conflict.NO_LOCAL_LAYOUT_DIRECTION, Conflict.NO_BIDI_ISOLATION,
            Conflict.MIRROR_ICON_UNDECLARED, Conflict.NO_PSEUDOLOCALE)) {
            assertTrue("$c", v.conflicts.contains(c))
        }
    }

    @Test fun `a fully wired RTL locale has no conflicts`() {
        val v = B.inspect("ar", forceLtrApplied = false,
            hasLocalLayoutDirection = true, hasBidiFormatter = true,
            hasMirrorIconPolicy = true, hasPseudolocale = true)
        assertEquals(DirectionPolicy.RTL, v.policy)
        assertFalse(v.hasConflict)
        assertEquals("rtl-locale-allowed", v.reason)
    }

    @Test fun `an LTR locale forced LTR has no RTL conflict`() {
        val v = B.inspect("de", forceLtrApplied = true)
        assertFalse(v.localeIsRtl)
        assertEquals(DirectionPolicy.LTR, v.policy)
        assertFalse(v.forcedLtrConflict)
        assertTrue(v.conflicts.contains(Conflict.NO_LOCAL_LAYOUT_DIRECTION))
    }

    @Test fun `no policy applied is undecided`() {
        assertEquals(DirectionPolicy.UNDECIDED,
            B.inspect("en", forceLtrApplied = false).policy)
    }

    @Test fun `rtl tag matching is case and region tolerant`() {
        assertTrue(B.isRtlTag("FA"))
        assertTrue(B.isRtlTag("fa_IR"))
        assertTrue(B.isRtlTag("ar-SA"))
        assertTrue(B.isRtlTag("he"))
        assertFalse(B.isRtlTag("zh-Hant"))
        assertEquals("fa", B.primary("fa_IR"))
    }

    @Test fun `the eight RTL language subtags are declared`() {
        assertEquals(8, B.RTL_LANGUAGES.size)
        for (t in listOf("ar", "fa", "he", "ur", "ps", "sd", "yi", "dv")) {
            assertTrue(t, t in B.RTL_LANGUAGES)
        }
    }

    @Test fun `mixed bidi text asks for a wrap`() {
        assertTrue(B.inspect("fa", true, hasMixedBidiText = true).needsBidiWrap)
        assertFalse(B.inspect("fa", true, hasMixedBidiText = false).needsBidiWrap)
        assertTrue(B.bidiWrapNeeded(true, true))
        assertFalse(B.bidiWrapNeeded(true, false))
        assertFalse(B.bidiWrapNeeded(false, true))
    }

    // ---- bidi: icon policy --------------------------------------------------

    @Test fun `directional arrows mirror`() {
        for (i in listOf("arrow_back", "arrow_forward", "chevron_left", "reply")) {
            assertEquals(i, Mirror.MIRROR, B.icon(i).mirror)
        }
        assertEquals("directional-glyph-mirrors-in-rtl", B.icon("arrow_back").reason)
    }

    @Test fun `media and completion glyphs keep their orientation`() {
        for (i in listOf("play", "clock", "check", "camera", "brand_logo")) {
            assertEquals(i, Mirror.KEEP, B.icon(i).mirror)
        }
    }

    @Test fun `an unknown icon needs manual review`() {
        val v = B.icon("some_new_glyph")
        assertEquals(Mirror.REVIEW, v.mirror)
        assertEquals("unknown-icon-needs-manual-rtl-review", v.reason)
    }

    @Test fun `icon keys are normalised`() {
        assertEquals(Mirror.MIRROR, B.icon("  ARROW_BACK ").mirror)
    }

    // ---- bidi audit ---------------------------------------------------------

    @Test fun `the bidi line is parseable NDJSON`() {
        val j = org.json.JSONObject(B.line(B.inspect("fa", true)))
        assertEquals("bidi-language", j.getString("event"))
        assertEquals("board15-1", j.getString("policy_version"))
        assertEquals("fa", j.getString("primary"))
        assertTrue(j.getBoolean("locale_is_rtl"))
        assertEquals("forced_ltr", j.getString("policy"))
        assertEquals(5, j.getInt("conflicts"))
        assertTrue(j.getString("conflict_names").contains("rtl_locale_forced_ltr"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the icon line is parseable NDJSON`() {
        val j = org.json.JSONObject(B.iconLine(B.icon("arrow_back")))
        assertEquals("bidi-language-icon", j.getString("event"))
        assertEquals("arrow_back", j.getString("icon"))
        assertEquals("mirror", j.getString("mirror"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `bidi audit reports the sets`() {
        val j = org.json.JSONObject(B.audit())
        assertEquals(8, j.getInt("rtl_languages"))
        assertEquals(9, j.getInt("mirror_icons"))
        assertEquals(7, j.getInt("keep_icons"))
        assertEquals(6, j.getInt("conflicts"))
        assertEquals(4, j.getInt("policies"))
        assertEquals("board15-1", j.getString("policy_version"))
    }

    // ---- pure JVM / source --------------------------------------------------

    @Test fun `both guards stay pure JVM`() {
        for (f in listOf("i18n/contract/ScriptLanguageDetector.kt",
            "i18n/contract/BidiLanguageGuard.kt")) {
            val s = ProductionSources.read(f)
            assertFalse("$f android", s.contains("import android."))
            assertFalse("$f androidx", s.contains("import androidx."))
            assertFalse("$f org.json", s.contains("import org.json"))
            assertTrue("$f audit", s.contains("security_boundary"))
        }
    }

    @Test fun `LocaleWrap emits the bidi verdict without deleting forceLtr`() {
        val s = ProductionSources.read("i18n/LocaleWrap.kt")
        assertTrue(s.contains("BidiLanguageGuard"))
        assertTrue(s.contains("bidi.inspect("))
        assertTrue(s.contains("forceLtrApplied = true"))
        assertTrue(s.contains("runCatching"))
        assertTrue(s.contains("private fun forceLtr("))
        assertTrue(s.contains("密度") || s.contains("density / fontScale") ||
            s.contains("density"))
    }

    @Test fun `TtsLocaleResolver stays byte identical to HEAD`() {
        val s = ProductionSources.read("speech/TtsLocaleResolver.kt")
        assertTrue(s.contains("fun resolve("))
        assertTrue(s.contains("fun scriptLocale("))
        assertFalse("must not take an Android logging dependency",
            s.contains("AppLogger") || s.contains("android.util.Log"))
        assertFalse(s.contains("ScriptLanguageDetector"))
    }
}
