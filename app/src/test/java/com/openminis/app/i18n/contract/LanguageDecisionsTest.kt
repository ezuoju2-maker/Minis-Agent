package com.openminis.app.i18n.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageDecisionsTest {

    private val zh: ReplyLanguageVerifier.LanguageIdProvider =
        ReplyLanguageVerifier.LanguageIdProvider { ReplyLanguageVerifier.IdResult("zh", 0.95) }

    @Test fun `the shipped guard still owns the verdict semantics`() {
        val v = ReplyLanguageGuard.verify("zh", "en", 0.93)
        assertEquals(ReplyLanguageGuard.Verdict.DRIFT, v.verdict)
        assertTrue(v.shouldRetry)
        assertEquals("answer-language-drift-retry-once", v.reason)
    }

    @Test fun `a matching answer never retries`() {
        val d = ReplyLanguageVerifier.decide("zh", "中文回答", zh)
        assertEquals(ReplyLanguageGuard.Verdict.MATCH, d.verdict)
        assertFalse(d.shouldRetry)
        assertEquals(0, d.retriesUsed)
    }

    @Test fun `a drift with one retry used settles instead of looping`() {
        val en = ReplyLanguageVerifier.LanguageIdProvider {
            ReplyLanguageVerifier.IdResult("en", 0.93)
        }
        val d = ReplyLanguageVerifier.decide("zh", "answer", en, retriesUsed = 1)
        assertTrue(d.drift)
        assertFalse(d.shouldRetry)
        val settled = ReplyLanguageVerifier.settle(
            ReplyLanguageVerifier.decide("zh", "answer", en, retriesUsed = 0))
        assertTrue(settled.shouldRetry)
    }

    @Test fun `a low confidence id is unverified and does not retry`() {
        val weak = ReplyLanguageVerifier.LanguageIdProvider {
            ReplyLanguageVerifier.IdResult("en", 0.59)
        }
        val d = ReplyLanguageVerifier.decide("zh", "answer", weak)
        assertEquals(ReplyLanguageGuard.Verdict.UNVERIFIED, d.verdict)
        assertFalse(d.shouldRetry)
    }

    @Test fun `an undetermined id is ambiguous and does not retry`() {
        val und = ReplyLanguageVerifier.LanguageIdProvider {
            ReplyLanguageVerifier.IdResult("und", 0.99)
        }
        val d = ReplyLanguageVerifier.decide("zh", "answer", und)
        assertEquals(ReplyLanguageGuard.Verdict.AMBIGUOUS, d.verdict)
        assertFalse(d.shouldRetry)
    }

    @Test fun `chinese script variants share the primary subtag`() {
        val hant = ReplyLanguageVerifier.LanguageIdProvider {
            ReplyLanguageVerifier.IdResult("zh-Hant", 0.95)
        }
        assertEquals(ReplyLanguageGuard.Verdict.MATCH,
            ReplyLanguageVerifier.decide("zh-CN", "answer", hant).verdict)
    }

    @Test fun `the retry directive never appears without a retry`() {
        assertEquals("", ReplyLanguageVerifier.retryDirective(
            ReplyLanguageVerifier.decide("zh", "中文", zh)))
        val en = ReplyLanguageVerifier.LanguageIdProvider {
            ReplyLanguageVerifier.IdResult("en", 0.93)
        }
        val d = ReplyLanguageVerifier.decide("zh", "answer", en)
        assertTrue(ReplyLanguageVerifier.retryDirective(d).contains("zh"))
        assertTrue(ReplyLanguageVerifier.retryDirective(d).contains("proper nouns"))
    }

    @Test fun `the head middle tail sampler keeps the shipped window volume`() {
        val long = "中文".repeat(200) + "العربية".repeat(200)
        val parts = ReplyLanguageVerifier.segments(long)
        assertEquals(3, parts.size)
        assertEquals(198, parts.sumOf { it.length })
        assertTrue(parts.sumOf { it.length } <= ScriptLanguageDetector.SAMPLE_WINDOW)
    }

    @Test fun `a chinese head with an arabic tail is not a confident single id`() {
        val provider = ReplyLanguageVerifier.LanguageIdProvider { t ->
            if (t.contains("العربية")) ReplyLanguageVerifier.IdResult("ar", 0.93)
            else ReplyLanguageVerifier.IdResult("zh", 0.95)
        }
        val answer = "中文".repeat(200) + "العربية".repeat(400)
        val id = ReplyLanguageVerifier.confidentId(provider, answer)
        assertEquals("ar", id.tag)
        assertTrue(id.confidence < 0.90)
        assertEquals(ReplyLanguageGuard.Verdict.DRIFT,
            ReplyLanguageVerifier.decide("zh", answer, provider).verdict)
    }

    @Test fun `the 20 case offline replay issues exactly five retries`() {
        val r = ReplyLanguageVerifier.replay()
        assertEquals(20, r.cases)
        assertEquals(5, r.driftInjections)
        assertEquals(5, r.retriesIssued)
        assertEquals(1, r.maxRetriesPerCase)
        assertEquals(0, r.loops)
        assertEquals(17, r.matches)
        assertEquals(1, r.unverified)
        assertEquals(2, r.ambiguous)
        assertEquals(0, r.violations)
        assertTrue(r.retryOnceHonoured)
    }

    @Test fun `the verify audit line never contains answer text`() {
        val line = ReplyLanguageVerifier.audit()
        val j = JSONObject(line)
        assertEquals("reply-language-verify-audit", j.getString("event"))
        assertEquals("board15-2", j.getString("policy_version"))
        assertTrue(j.getBoolean("retry_once_honoured"))
        assertFalse(j.getBoolean("installed_in_production"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(line.contains("中文"))
        assertFalse(line.contains("\n"))
    }

    @Test fun `the decision line is bounded NDJSON`() {
        val line = ReplyLanguageVerifier.line(
            ReplyLanguageVerifier.decide("zh", "中文回答", zh))
        val j = JSONObject(line)
        assertEquals("reply-language-verify", j.getString("event"))
        assertEquals("match", j.getString("verdict"))
        assertFalse(j.getBoolean("answer_text_in_audit"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(line.length <= 340)
    }

    @Test fun `the poisoned security fixture is caught at file level`() {
        val hits = ReplyLanguagePolicyGuard.inspect("ToolGate.kt",
            ReplyLanguagePolicyGuard.poisonedFixture())
        assertEquals(2, hits.size)
        assertTrue(hits.all { it.boundarySymbol == "Tool" })
        assertTrue(hits.any { it.violation.startsWith("LANGUAGE_IN_BOUNDARY") })
    }

    @Test fun `the benign fixture has no boundary symbol`() {
        assertEquals(null, ReplyLanguagePolicyGuard.boundarySymbol(
            ReplyLanguagePolicyGuard.benignFixture()))
        assertTrue(ReplyLanguagePolicyGuard.inspect("ReplyLanguageVerifier.kt",
            ReplyLanguagePolicyGuard.benignFixture()).isEmpty())
    }

    @Test fun `the 1000 file static audit has zero production violations`() {
        val r = ReplyLanguagePolicyGuard.corpus()
        assertEquals(1000, r.files)
        assertEquals(2, r.injectedFindings)
        assertEquals(0, r.productionViolations)
        assertEquals(1, r.retryConstant)
        assertTrue(r.clean)
    }

    @Test fun `the policy guard line declares its injection`() {
        val j = JSONObject(ReplyLanguagePolicyGuard.line())
        assertEquals("reply-language-policy-guard", j.getString("event"))
        assertEquals(3001, j.getInt("scanned_lines"))
        assertEquals(2, j.getInt("injected_findings"))
        assertEquals(0, j.getInt("production_violations"))
        assertTrue(j.getBoolean("poisoned_fixture_caught"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `fa with forceLtr exposes all five conflicts`() {
        val d = BidiDirectionPolicy.decide("fa")
        assertTrue(d.localeIsRtl)
        assertFalse(d.allowRtl)
        assertTrue(d.degradedForcedLtr)
        assertEquals(5, d.conflicts.size)
        assertTrue(d.conflicts.contains(
            BidiLanguageGuard.Conflict.RTL_LOCALE_FORCED_LTR))
        assertEquals(BidiLanguageGuard.DirectionPolicy.FORCED_LTR, d.policy)
        assertTrue(d.reason.contains("not-silent"))
    }

    @Test fun `fa with a full render capability set has only the pseudolocale conflict`() {
        val d = BidiDirectionPolicy.decide("fa", forceLtrApplied = false,
            hasLocalLayoutDirection = true, hasBidiFormatter = true,
            hasMirrorIconPolicy = true)
        assertTrue(d.allowRtl)
        assertTrue(d.isolateSpans)
        assertTrue(d.mirrorIcons)
        assertFalse(d.degradedForcedLtr)
        assertEquals(1, d.conflicts.size)
        assertEquals(BidiLanguageGuard.Conflict.NO_PSEUDOLOCALE, d.conflicts.single())
    }

    @Test fun `en is ltr with no forced rtl degradation`() {
        val d = BidiDirectionPolicy.decide("en")
        assertFalse(d.localeIsRtl)
        assertFalse(d.allowRtl)
        assertFalse(d.degradedForcedLtr)
        assertEquals(BidiLanguageGuard.DirectionPolicy.LTR, d.policy)
    }

    @Test fun `icon mirroring follows the shipped guard`() {
        assertEquals(BidiLanguageGuard.Mirror.MIRROR,
            BidiLanguageGuard.icon("arrow_back").mirror)
        assertEquals(BidiLanguageGuard.Mirror.KEEP,
            BidiLanguageGuard.icon("play").mirror)
        assertEquals(BidiLanguageGuard.Mirror.REVIEW,
            BidiLanguageGuard.icon("unknown_x").mirror)
    }

    @Test fun `all 23 ui tags contain exactly one rtl tag`() {
        val r = BidiDirectionPolicy.corpus()
        assertEquals(23, r.tags)
        assertEquals(1, r.rtlTags)
        assertEquals(0, r.allowedRtl)
        assertEquals(1, r.degraded)
        assertEquals(0, r.isolated)
        assertEquals(0, r.violations)
        assertTrue(r.rtlCoverageExact)
    }

    @Test fun `the decision table does not drift from the locale config tag set`() {
        assertTrue(BidiDirectionPolicy.tagSetDifference(
            ReplyLanguageGuard.UI_TAGS).isEmpty())
        assertFalse(BidiDirectionPolicy.tagSetDifference(
            ReplyLanguageGuard.UI_TAGS + "zz").isEmpty())
    }

    @Test fun `the bidi audit line is bounded NDJSON`() {
        val j = JSONObject(BidiDirectionPolicy.audit())
        assertEquals("bidi-direction-policy-audit", j.getString("event"))
        assertEquals(1, j.getInt("rtl_tags"))
        assertTrue(j.getBoolean("rtl_coverage_exact"))
        assertFalse(j.getBoolean("rtl_installed_in_production"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the catalogue covers all 23 tags plus auto`() {
        assertEquals(23, ReplyLanguageCatalog.NAMES.size)
        assertEquals(24, ReplyLanguageCatalog.ENTRIES.size)
        assertEquals(20, ReplyLanguageCatalog.shippedGap())
        assertEquals(0, ReplyLanguageCatalog.catalogueGap())
        assertTrue(ReplyLanguageCatalog.NAMES.keys.containsAll(
            ReplyLanguageGuard.UI_TAGS))
    }

    @Test fun `every ui tag renders a fixed directive with its self name`() {
        for (t in ReplyLanguageGuard.UI_TAGS) {
            val d = ReplyLanguageCatalog.render(t)
            assertEquals(t, d.tag)
            assertTrue(d.isFixed)
            assertTrue("$t must name itself", d.text.contains(d.languageName))
        }
    }

    @Test fun `auto and unknown tags keep their shipped semantics`() {
        assertEquals(ReplyLanguageCatalog.Resolution.AUTO,
            ReplyLanguageCatalog.render("auto").resolution)
        assertEquals(ReplyLanguageCatalog.Resolution.FALLBACK_AUTO,
            ReplyLanguageCatalog.render("zz").resolution)
        assertTrue(ReplyLanguageCatalog.render("auto").text.contains("latest user message"))
    }

    @Test fun `legacy soul lang values stay forward compatible`() {
        for (v in listOf("auto", "zh", "en", "fa")) {
            assertTrue(ReplyLanguageCatalog.forwardCompatible(v))
        }
        assertFalse(ReplyLanguageCatalog.forwardCompatible("zz"))
    }

    @Test fun `the catalogue audit declares config untouched`() {
        val j = JSONObject(ReplyLanguageCatalog.audit())
        assertEquals("reply-language-catalog", j.getString("event"))
        assertEquals(23, j.getInt("fixed_directives"))
        assertEquals(20, j.getInt("shipped_coverage_gap"))
        assertEquals(0, j.getInt("catalogue_gap"))
        assertTrue(j.getBoolean("forward_compatible_legacy"))
        assertFalse(j.getBoolean("installed_in_config"))
        assertFalse(j.getBoolean("config_builtins_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the segmented sampler keeps the window volume`() {
        val long = "中文".repeat(200) + "العربية".repeat(200)
        val parts = ScriptProfileSampler.sample(long)
        assertEquals(3, parts.size)
        assertEquals(198, parts.sumOf { it.length })
    }

    @Test fun `the head blind spot is detected on a chinese head arabic tail`() {
        val v = ScriptProfileSampler.decide("中文".repeat(150) + "العربية".repeat(80))
        assertTrue(v.tailRtlPresent)
        assertTrue(v.headBlindSpot)
        assertEquals("head-window-blind-spot-detected", v.reason)
    }

    @Test fun `a pure chinese text has no rtl blind spot`() {
        val v = ScriptProfileSampler.decide("中文".repeat(200))
        assertFalse(v.tailRtlPresent)
        assertFalse(v.headBlindSpot)
        assertEquals(ScriptLanguageDetector.Detection.SINGLE, v.merged.detection)
    }

    @Test fun `the 12 fixture corpus is clean`() {
        val r = ScriptProfileSampler.corpus()
        assertEquals(12, r.fixtures)
        assertTrue(r.caught > 0)
        assertTrue(r.blindSpots == r.caught)
        assertEquals(0, r.violations)
        assertTrue(r.clean)
    }

    @Test fun `the sampler audit line declares no detector install`() {
        val j = JSONObject(ScriptProfileSampler.audit())
        assertEquals("script-profile-sampler-audit", j.getString("event"))
        assertEquals(12, j.getInt("fixtures"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("installed_in_detector"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
