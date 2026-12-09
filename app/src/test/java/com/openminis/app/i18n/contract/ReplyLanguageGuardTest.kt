package com.openminis.app.i18n.contract

import com.openminis.app.ProductionSources
import com.openminis.app.i18n.contract.ReplyLanguageGuard.Mode
import com.openminis.app.i18n.contract.ReplyLanguageGuard.Verdict
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReplyLanguageGuardTest {

    private val G = ReplyLanguageGuard

    // ---- directive ----------------------------------------------------------

    @Test fun `auto pins the answer to the latest user message`() {
        val d = G.directive("auto")
        assertEquals(Mode.AUTO_MATCH_INPUT, d.mode)
        assertTrue(d.injectable)
        assertTrue(d.text.contains("latest message"))
        assertTrue(d.text.contains("quoted"))
        assertTrue(d.text.contains("用户最新一条消息"))
        assertTrue(d.text.startsWith("\n\n"))
        assertEquals("soul-lang-auto-match-input", d.reason)
    }

    @Test fun `blank soul lang is treated as auto`() {
        assertEquals(Mode.AUTO_MATCH_INPUT, G.directive("").mode)
        assertEquals(Mode.AUTO_MATCH_INPUT, G.directive("  ").mode)
    }

    @Test fun `auto is case insensitive and trimmed`() {
        assertEquals(Mode.AUTO_MATCH_INPUT, G.directive("  AUTO ").mode)
    }

    @Test fun `zh pins Chinese`() {
        val d = G.directive("zh")
        assertEquals(Mode.FIXED, d.mode)
        assertTrue(d.isFixed)
        assertEquals("zh", d.tag)
        assertEquals("Chinese", d.languageName)
        assertTrue(d.text.contains("Always answer in Chinese"))
        assertTrue(d.text.contains("始终用中文回答"))
        assertEquals("soul-lang-fixed-zh", d.reason)
    }

    @Test fun `en pins English`() {
        val d = G.directive("EN")
        assertEquals(Mode.FIXED, d.mode)
        assertEquals("en", d.tag)
        assertEquals("English", d.languageName)
        assertTrue(d.text.contains("Always answer in English"))
        assertTrue(d.text.contains("始终用英文回答"))
    }

    @Test fun `an unknown lang falls back to auto`() {
        val d = G.directive("fr")
        assertEquals(Mode.FALLBACK_AUTO, d.mode)
        assertTrue(d.injectable)
        assertTrue(d.text.contains("latest message"))
        assertEquals("unknown-soul-lang-fallback-auto", d.reason)
    }

    @Test fun `every directive keeps proper nouns and code`() {
        for (lang in listOf("auto", "zh", "en", "xx")) {
            val t = G.directive(lang).text
            assertTrue("$lang mentions originals",
                t.contains("proper nouns") || t.contains("专有名词"))
        }
    }

    // ---- coverage -----------------------------------------------------------

    @Test fun `23 UI tags against 3 soul values leaves a 20 tag gap`() {
        assertEquals(23, G.UI_TAGS.size)
        assertEquals(3, G.SOUL_LANGS.size)
        assertEquals(20, G.coverageGap())
    }

    @Test fun `fa is a supported UI tag but not a soul lang`() {
        assertTrue(G.isUiTag("fa"))
        assertTrue(G.isUiTag("zh-Hant"))
        assertTrue(G.isUiTag("pt-BR"))
        assertFalse(G.isSoulLang("fa"))
        assertFalse(G.isSoulLang("zh-Hant"))
    }

    @Test fun `soul langs are exactly auto zh en`() {
        assertEquals(setOf("auto", "zh", "en"), G.SOUL_LANGS)
        assertTrue(G.isSoulLang("auto"))
        assertTrue(G.isSoulLang(" ZH "))
        assertFalse(G.isSoulLang("fr"))
    }

    // ---- verify -------------------------------------------------------------

    @Test fun `a matching language is accepted`() {
        val v = G.verify("zh", "zh", 0.95)
        assertEquals(Verdict.MATCH, v.verdict)
        assertFalse(v.shouldRetry)
        assertFalse(v.drift)
        assertEquals("answer-language-matches", v.reason)
    }

    @Test fun `a region subtag is not a drift`() {
        assertEquals(Verdict.MATCH, G.verify("zh", "zh-Hans", 0.9).verdict)
        assertEquals(Verdict.MATCH, G.verify("pt-BR", "pt", 0.9).verdict)
        assertEquals(Verdict.MATCH, G.verify("zh-Hant", "zh-HK", 0.9).verdict)
    }

    @Test fun `a drift triggers exactly one retry`() {
        val v = G.verify("de", "en", 0.99)
        assertEquals(Verdict.DRIFT, v.verdict)
        assertTrue(v.drift)
        assertTrue(v.shouldRetry)
        assertEquals("answer-language-drift-retry-once", v.reason)
    }

    @Test fun `a drift after the retry is not retried again`() {
        val v = G.verify("de", "en", 0.99, retriesUsed = 1)
        assertEquals(Verdict.DRIFT, v.verdict)
        assertFalse(v.shouldRetry)
        assertEquals("answer-language-drift-retry-exhausted", v.reason)
    }

    @Test fun `settle accepts a still drifting answer after the retry`() {
        val v = G.settle(G.verify("de", "en", 0.99, retriesUsed = 1))
        assertFalse(v.shouldRetry)
        assertEquals("answer-language-drift-accepted-after-retry", v.reason)
    }

    @Test fun `settle leaves a first drift retryable`() {
        val v = G.settle(G.verify("de", "en", 0.99))
        assertTrue(v.shouldRetry)
    }

    @Test fun `low confidence is unverified and never retried`() {
        val v = G.verify("de", "en", 0.59)
        assertEquals(Verdict.UNVERIFIED, v.verdict)
        assertFalse(v.shouldRetry)
        assertEquals("confidence-below-threshold", v.reason)
    }

    @Test fun `exactly the confidence floor is verified`() {
        assertEquals(Verdict.DRIFT, G.verify("de", "en", G.MIN_CONFIDENCE).verdict)
    }

    @Test fun `a missing or undetermined language is ambiguous`() {
        assertEquals(Verdict.AMBIGUOUS, G.verify("", "de", 1.0).verdict)
        assertEquals(Verdict.AMBIGUOUS, G.verify("de", "", 1.0).verdict)
        assertEquals(Verdict.AMBIGUOUS, G.verify("de", "und", 1.0).verdict)
    }

    @Test fun `underscores are normalised like hyphens`() {
        assertEquals(Verdict.MATCH, G.verify("pt_BR", "pt-BR", 1.0).verdict)
    }

    // ---- audit lines --------------------------------------------------------

    @Test fun `the directive line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.line(G.directive("zh")))
        assertEquals("reply-language", j.getString("event"))
        assertEquals("board15-1", j.getString("policy_version"))
        assertEquals("fixed", j.getString("mode"))
        assertEquals("zh", j.getString("tag"))
        assertEquals(23, j.getInt("ui_tags"))
        assertEquals(3, j.getInt("soul_langs"))
        assertEquals(20, j.getInt("coverage_gap"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the directive line never carries prompt text`() {
        val s = G.line(G.directive("auto"))
        assertFalse(s.contains("Always answer"))
        assertFalse(s.contains("用户最新"))
        assertFalse(s.contains("\n"))
    }

    @Test fun `the verify line is parseable NDJSON`() {
        val j = org.json.JSONObject(G.verifyLine(G.verify("de", "en", 0.9)))
        assertEquals("reply-language-verify", j.getString("event"))
        assertEquals("drift", j.getString("verdict"))
        assertEquals("de", j.getString("expected"))
        assertEquals("en", j.getString("observed"))
        assertTrue(j.getBoolean("should_retry"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `audit reports the policy constants`() {
        val j = org.json.JSONObject(G.audit())
        assertEquals(23, j.getInt("ui_tags"))
        assertEquals(3, j.getInt("soul_langs"))
        assertEquals(20, j.getInt("coverage_gap"))
        assertEquals(0.60, j.getDouble("min_confidence"), 0.0001)
        assertEquals(1, j.getInt("max_retries"))
        assertEquals(3, j.getInt("modes"))
        assertEquals(4, j.getInt("verdicts"))
        assertEquals("board15-1", j.getString("policy_version"))
    }

    // ---- pure JVM / wiring --------------------------------------------------

    @Test fun `the guard stays pure JVM`() {
        val s = ProductionSources.read("i18n/contract/ReplyLanguageGuard.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import androidx."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun directive("))
        assertTrue(s.contains("fun verify("))
        assertTrue(s.contains("fun settle("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `identitySection really reads metadata lang now`() {
        val s = ProductionSources.read("agent/SoulStore.kt")
        assertTrue(s.contains("file?.metadata?.lang"))
        assertTrue(s.contains("ReplyLanguageGuard"))
        assertTrue(s.contains("replyDirective.text"))
        assertEquals(3, s.split("replyDirective.text").size - 1)
    }

    @Test fun `all three identity return paths inject the directive`() {
        val s = ProductionSources.read("agent/SoulStore.kt")
        val fn = s.substringAfter("fun identitySection(context: Context): String {")
            .substringBefore("private fun scrubInjections(")
        assertEquals(3, fn.split("return identityTrimmed").size - 1)
        assertEquals(3, fn.split("replyDirective.text").size - 1)
    }

    @Test fun `the old styleBlock wording is preserved`() {
        assertTrue(ProductionSources.read("agent/SoulStore.kt")
            .contains("default match-the-user's-language rule"))
    }
}
