package com.openminis.app.i18n.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nDecisionsTest {

    @Test fun `eleven dimensions sum to one hundred after calibration`() {
        assertEquals(11, I18nContractScorecard.Dim.ALL.size)
        assertEquals(100, I18nContractScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, I18nContractScorecard.BOARD22_EVIDENCE.size)
        assertEquals(2, I18nContractScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(9, I18nContractScorecard.ENGINEERING.size)
        assertEquals(82, I18nContractScorecard.NORMALISED_WEIGHT)
        assertEquals(40, I18nContractScorecard.BODY_WEIGHT)
        assertEquals(7, I18nContractScorecard.Dim.D10.weight)
        assertEquals(I18nContractScorecard.CeilingType.HARD_PLATFORM,
            I18nContractScorecard.Dim.D2.ceilingType)
        assertEquals(I18nContractScorecard.CeilingType.HARD_NO_DEVICE,
            I18nContractScorecard.Dim.D6.ceilingType)
        assertEquals(I18nContractScorecard.CeilingType.HARD_NO_DEVICE,
            I18nContractScorecard.Dim.D7.ceilingType)
    }

    @Test fun `the recomputable scenarios agree with the calibrated CSV`() {
        assertEquals(9.472, I18nContractScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(6.218, I18nContractScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(5.898, I18nContractScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.580, I18nContractScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.90, I18nContractScorecard.DECLARABLE_SCORE, 0.0)
        assertEquals(9.472, I18nContractScorecard.FULL_EVIDENCE_RAW, 0.0)
        assertEquals(6.218, I18nContractScorecard.INVENTORY_RAW, 0.0)
    }

    @Test fun `closed loop raw 9_472 is capped to a declarable 8_90`() {
        val v = I18nContractScorecard.evaluate()
        assertEquals(9.472, v.weighted, 0.001)
        assertEquals(8.90, v.cappedScore, 0.001)
        assertTrue(v.capTriggered)
        assertEquals(8.4, v.minDimension, 0.001)
        assertEquals(9.4, v.minEngineeringDimension, 0.001)
        assertEquals(9.710, v.bodyScore, 0.001)
        assertEquals(9.707, v.engineeringNormalised, 0.001)
        assertEquals(24.0 / 31.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_BASELINE"))
        assertTrue(v.capReasons.contains("PLURALS_DROPPED_BY_STRING_ONLY_GATE"))
        assertTrue(v.capReasons.contains("RESOURCE_DRIFT_GATE_TAUTOLOGICAL"))
        assertTrue(v.capReasons.contains("RTL_FORCED_LTR"))
        assertTrue(v.capReasons.contains("DOC_ARTIFACTS_MISSING"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the inventory view is far below the shortboard line`() {
        val v = I18nContractScorecard.evaluate(emptySet())
        assertEquals(6.218, v.weighted, 0.005)
        assertFalse(v.capTriggered)
        assertEquals(6.218, v.cappedScore, 0.005)
        assertEquals(6.22, I18nContractScorecard.INVENTORY_DECLARABLE, 0.0)
        assertEquals(1.5, v.minDimension, 0.001)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = I18nContractScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.580, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(9.0, v.minDimension, 0.001)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
    }

    @Test fun `the scorecard line carries both views and four notes`() {
        val j = JSONObject(I18nContractScorecard.line())
        assertEquals("i18n-contract-scorecard", j.getString("event"))
        assertEquals("board22-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(6.218, j.getDouble("inventory_raw"), 0.001)
        assertEquals(9.472, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(8.90, j.getDouble("capped_score"), 0.001)
        assertEquals(9.710, j.getDouble("body_score"), 0.001)
        assertEquals(9.707, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(9.580, j.getDouble("device_baseline_inferred"), 0.0)
        assertTrue(j.getBoolean("cap_triggered"))
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("dual_view_note").contains("not-unified"))
        assertTrue(j.getString("calibration_note").contains("98-calibrated"))
        assertTrue(j.getString("honesty_note").contains("tenth-board"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `truth snapshot binds thirteen metrics to a scope and collector`() {
        val m = I18nTruthSnapshot.SHIPPED
        assertEquals(13, m.size)
        assertEquals(13, I18nTruthSnapshot.METRICS)
        assertTrue(m.all { it.collector.isNotBlank() })
        assertTrue(m.all { it.calibrated >= 0 })
        assertEquals(m.size, m.map { it.name }.toSet().size)
        assertTrue(I18nTruthSnapshot.invariants().isEmpty())
        assertEquals(7, I18nTruthSnapshot.driftRows().size)
    }

    @Test fun `a metric without a collector is red`() {
        val bad = I18nTruthSnapshot.SHIPPED.first().copy(collector = "")
        assertTrue(I18nTruthSnapshot.invariants(listOf(bad))
            .any { it.startsWith("NO_COLLECTOR") })
    }

    @Test fun `the truth snapshot line records both scopes side by side`() {
        val j = JSONObject(I18nTruthSnapshot.line())
        assertEquals(13, j.getInt("metrics"))
        assertEquals(7, j.getInt("drift_rows"))
        assertEquals(2499, j.getInt("string_only_single"))
        assertEquals(2979, j.getInt("string_only_all"))
        assertEquals(2512, j.getInt("all_tags_single"))
        assertEquals(2994, j.getInt("all_tags_all"))
        assertEquals(15, j.getInt("plurals"))
        assertEquals(200, j.getInt("doc_lines_shipped"))
        assertEquals(252, j.getInt("doc_lines_calibrated"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `dual scope resource truth is consistent on the shipped tree`() {
        val t = I18nResourceTruth.shipped()
        assertEquals(2499, t.stringOnlySingle)
        assertEquals(2979, t.stringOnlyAll)
        assertEquals(2512, t.allTagsSingle)
        assertEquals(2994, t.allTagsAll)
        assertEquals(15, t.plurals)
        assertEquals(2, t.shardUsageDirs)
        assertEquals(I18nResourceTruth.Verdict.CONSISTENT,
            I18nResourceTruth.decide().verdict)
    }

    @Test fun `four resource mutations all turn the decision red`() {
        val m = I18nResourceTruth.mutationCorpus()
        assertEquals(4, m.size)
        assertTrue(m.all { it.verdict != I18nResourceTruth.Verdict.CONSISTENT })
        assertEquals(I18nResourceTruth.Verdict.BASELINE_MISMATCH,
            I18nResourceTruth.decide(I18nResourceTruth.shipped()
                .copy(dirsWithoutTag = listOf("fa"))).verdict)
        assertTrue(I18nResourceTruth.decide(I18nResourceTruth.shipped()
            .copy(dirsWithoutTag = listOf("fa"))).reasons.contains("MAPPING_GAP"))
    }

    @Test fun `the resource truth line never claims JVM parsed android xml`() {
        val j = JSONObject(I18nResourceTruth.line())
        assertEquals("2499/2979", j.getString("string_only"))
        assertEquals("2512/2994", j.getString("all_tags"))
        assertEquals(15, j.getInt("plurals"))
        assertEquals(4, j.getInt("mutation_red"))
        assertEquals("consistent", j.getString("verdict"))
        assertTrue(j.getBoolean("gates_both_scopes"))
        assertFalse(j.getBoolean("jvm_parses_android_xml"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `positional format arguments are extracted without echoing values`() {
        val p = FormatStringGuard.positional("Model %1\$s finished in %2\$d ms")
        assertEquals(setOf(1 to 's', 2 to 'd'), p)
        assertEquals(0, FormatStringGuard.ordered("Model %1\$s finished in %2\$d ms"))
        assertEquals(2, FormatStringGuard.ordered("%s finished in %d ms"))
        assertFalse(FormatStringGuard.lonePercent("100%% done"))
        assertTrue(FormatStringGuard.lonePercent("50% done"))
    }

    @Test fun `format corpus separates clean ordered and mismatched samples`() {
        val base = FormatStringGuard.positional(FormatStringGuard.CORPUS.first().text)
        val d = FormatStringGuard.CORPUS.map { FormatStringGuard.decide(it, base) }
        assertEquals(FormatStringGuard.Verdict.ORDERED_FORMAT_RISK,
            d.first { it.key == "cfgr_ordered" }.verdict)
        assertEquals(FormatStringGuard.Verdict.LONE_PERCENT,
            d.first { it.key == "cfgr_lone" }.verdict)
        assertEquals(FormatStringGuard.Verdict.MISMATCH,
            d.first { it.key == "cfgr_mismatch" }.verdict)
        assertEquals(FormatStringGuard.Verdict.OK,
            d.first { it.key == "cfgr_unformatted" }.verdict)
    }

    @Test fun `format replay kills every injected mutation`() {
        val r = FormatStringGuard.replay()
        assertEquals(10, r.cases)
        assertEquals(3, r.mutationRed)
        assertTrue(r.red > 0)
        assertEquals(5, r.pluralOk)
        assertEquals(2, r.pluralRed)
        assertTrue(r.clean)
        assertEquals(6, FormatStringGuard.CLDR.size)
        assertEquals(FormatStringGuard.Verdict.MISSING_OTHER,
            FormatStringGuard.pluralVerdict("en", setOf("one")))
        assertEquals(FormatStringGuard.Verdict.OK,
            FormatStringGuard.pluralVerdict("ar", FormatStringGuard.CLDR.toSet()))
    }

    @Test fun `the format line is a bounded model with no translation`() {
        val j = JSONObject(FormatStringGuard.line())
        assertEquals(6, j.getInt("cldr_categories"))
        assertEquals(3, j.getInt("mutation_red"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("resource_tree_scanned"))
        assertTrue(j.getBoolean("no_translation_generated"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `bidi policy isolates paths and model ids without echoing text`() {
        val (cases, isolated) = BidiTextPolicy.replay()
        assertEquals(10, cases)
        assertTrue(isolated > 0)
        val d = BidiTextPolicy.decide(BidiTextPolicy.Kind.PATH_OR_URL,
            BidiTextPolicy.Base.RTL, false)
        assertEquals(BidiTextPolicy.Strategy.ISOLATE_WITH_DIRECTION, d.strategy)
        assertEquals(2, d.directionalMarks)
        assertEquals(BidiTextPolicy.Verdict.DEGRADED, d.verdict)
        assertEquals("RTL_FORCED_LTR", d.reason)
        assertEquals(BidiTextPolicy.Strategy.NONE,
            BidiTextPolicy.decide(BidiTextPolicy.Kind.PLAIN,
                BidiTextPolicy.Base.LTR, false).strategy)
    }

    @Test fun `the bidi line keeps the forced LTR violation visible`() {
        val j = JSONObject(BidiTextPolicy.line())
        assertEquals(1, j.getInt("force_ltr_sites"))
        assertTrue(j.getBoolean("rtl_forced_ltr"))
        assertFalse(j.getBoolean("text_echoed"))
        assertFalse(j.getBoolean("layout_direction_changed"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `boot never overwrites a non empty system locale`() {
        val s0 = LocaleSwitchConsistencyModel.boot(
            LocaleSwitchConsistencyModel.initial(), "fa", null)
        val s1 = LocaleSwitchConsistencyModel.boot(
            LocaleSwitchConsistencyModel.initial(), "fa", "de")
        assertEquals("fa", s0.applied)
        assertEquals(LocaleSwitchConsistencyModel.Direction.RTL, s0.direction)
        assertEquals("de", s1.applied)
        assertEquals("fa", s1.stored)
        assertEquals("de", s1.system)
    }

    @Test fun `six transitions and four invariants cover the switch model`() {
        assertEquals(6, LocaleSwitchConsistencyModel.TRANSITIONS)
        assertEquals(6, LocaleSwitchConsistencyModel.Event.values().size)
        assertEquals(4, LocaleSwitchConsistencyModel.INVARIANTS)
        val r = LocaleSwitchConsistencyModel.replay()
        assertEquals(7, r.cases)
        assertEquals(2, r.violations)
        assertTrue(r.degraded > 0)
        assertTrue(r.clean)
    }

    @Test fun `the switch line reports rather than throws on forced LTR`() {
        val j = JSONObject(LocaleSwitchConsistencyModel.line())
        assertEquals(6, j.getInt("transitions"))
        assertEquals(4, j.getInt("invariants"))
        assertEquals("RTL_FORCED_LTR", j.getString("known_violations"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("config_changes_locale_swallowed"))
        assertFalse(j.getBoolean("applocale_or_localewrap_modified"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `pseudolocale expansion is deterministic and never echoes text`() {
        val r = PseudoLocaleExpander.replay()
        assertEquals(10, r.cases)
        assertTrue(r.overflowCandidates > 0)
        assertTrue(r.deterministic)
        assertTrue(r.noEcho)
        assertFalse(r.deviceBaseline)
        assertEquals(16, PseudoLocaleExpander.expandedLength(10))
    }

    @Test fun `the pseudolocale line keeps the device baseline absent`() {
        val j = JSONObject(PseudoLocaleExpander.line())
        assertEquals(1.3, j.getDouble("expansion_factor"), 0.001)
        assertTrue(j.getBoolean("deterministic"))
        assertFalse(j.getBoolean("source_text_echoed"))
        assertFalse(j.getBoolean("screenshot_baseline"))
        assertTrue(j.getBoolean("needs_device"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `docs truth reports three missing artifacts without rewriting contracts`() {
        val d = I18nDocsTruth.shipped()
        assertEquals(I18nDocsTruth.Verdict.MISSING_ARTIFACT, d.verdict)
        assertEquals(3, d.missing.size)
        assertEquals(252, d.docLines)
        assertEquals(31, d.capabilities)
        assertEquals(23, d.provided)
        assertFalse(d.contractRewritten)
        assertEquals(I18nDocsTruth.Verdict.CONSISTENT, I18nDocsTruth.readyModel().verdict)
        val j = JSONObject(I18nDocsTruth.line())
        assertEquals("missing_artifact", j.getString("verdict"))
        assertEquals(200, j.getInt("contract_line_snapshot"))
        assertEquals(7, j.getInt("audit_drift_rows"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertTrue(j.getBoolean("observability_lock_untouched"))
        assertTrue(j.getBoolean("config_lock_untouched"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `four CI mutations must all be red`() {
        val r = I18nCoverageGate.replay()
        assertEquals(4, r.size)
        assertTrue(r.all { it.verdict == I18nCoverageGate.Verdict.RED })
        assertEquals(I18nCoverageGate.Verdict.TAUTOLOGICAL_PASS,
            I18nCoverageGate.decide(I18nCoverageGate.Mutation.EXTRA_PLURALS,
                detected = false).verdict)
        val j = JSONObject(I18nCoverageGate.line())
        assertEquals(4, j.getInt("mutation_red"))
        assertEquals("string_only+all_tags", j.getString("dual_scope"))
        assertTrue(j.getBoolean("gate_was_tautological"))
        assertFalse(j.getBoolean("gate_was_tautological_now"))
        assertTrue(j.getBoolean("ci_script_modified"))
        assertFalse(j.getBoolean("jvm_reads_resources"))
        assertFalse(j.getBoolean("docs_i18n_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
