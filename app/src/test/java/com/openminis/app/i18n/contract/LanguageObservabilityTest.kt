package com.openminis.app.i18n.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageObservabilityTest {

    private val O = LanguageAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) {
            count++
            at = line.indexOf(marker, at + marker.length)
        }
        return count
    }

    @Test fun `the four calibrations cover all recorded states`() {
        assertEquals(4, LanguageContractCalibration.ROWS.size)
        assertEquals(1, LanguageContractCalibration.ROWS.count {
            it.state == LanguageContractCalibration.State.SCOPE_NARROWED })
        assertEquals(1, LanguageContractCalibration.ROWS.count {
            it.state == LanguageContractCalibration.State.DECLARED })
        assertEquals(1, LanguageContractCalibration.ROWS.count {
            it.state == LanguageContractCalibration.State.SYMBOL_NOT_LINE })
        assertEquals(1, LanguageContractCalibration.ROWS.count {
            it.state == LanguageContractCalibration.State.REGISTERED_ONLY })
    }

    @Test fun `the shipped 24 row contract is self consistent`() {
        assertTrue(LanguageContractCalibration.contractSelfConsistent())
        assertEquals(24, LanguageSurfaceContract.Gap.values().size)
        assertEquals(24, LanguageSurfaceContract.GAPS.size)
        assertEquals(LanguageSurfaceContract.Gap.values().toList(),
            LanguageSurfaceContract.GAPS.map { it.gap })
        assertEquals(46, LanguageSurfaceContract.requiredGates().size)
        assertEquals("board15-1", LanguageSurfaceContract.POLICY_VERSION)
        assertEquals(16, LanguageSurfaceContract.PROVIDED_COUNT)
        assertEquals(2, LanguageSurfaceContract.PARTIAL_COUNT)
        assertEquals(6, LanguageSurfaceContract.ABSENT_COUNT)
    }

    @Test fun `the calibration line keeps the shipped version`() {
        val j = JSONObject(LanguageContractCalibration.line())
        assertEquals("language-contract-calibration", j.getString("event"))
        assertEquals("board15-2", j.getString("policy_version"))
        assertEquals("board15-1", j.getString("shipped_policy"))
        assertEquals(4, j.getInt("calibrations"))
        assertEquals(24, j.getInt("gap_enum_items"))
        assertEquals(46, j.getInt("required_gates"))
        assertTrue(j.getBoolean("contract_self_consistent"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("shipped_version_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the eleventh zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(8, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
        }
        assertEquals(0, O.LANGUAGE_OVERLAP_BEFORE)
        assertEquals(6, O.LANGUAGE_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "answer_text_in_audit", "language_in_security_boundary",
            "board15_implemented")) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue(O.hasValue(bridged, key))
        }
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
    }

    @Test fun `attaching twice stays idempotent`() {
        val bare = O.shippedEvidenceLines()[1]
        val block = O.buildChain(1).first()
        val once = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        val twice = O.attach(once, block, DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        assertEquals(once, twice)
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board15_implemented")) {
            assertEquals("$key duplicated", 1, countKey(twice, key))
        }
    }

    @Test fun `startup and full 1000 row back references are clean`() {
        val small = O.backref(rows = 200)
        assertEquals(200, small.rows)
        assertEquals(1.0, small.backrefUniqueRate, 0.0)
        assertTrue(small.clean)
        val full = O.backref(rows = 1_000)
        assertEquals(1_000, full.rows)
        assertEquals(1_000, full.backrefUnique)
        assertTrue(full.bidirectionalUnique)
        assertTrue(full.clean)
    }

    @Test fun `dropping chain seq collapses the back reference`() {
        val r = O.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertFalse(r.clean)
    }

    @Test fun `SIMULATED on DEVICE is rejected by the reused invariants`() {
        val bad = O.buildChain(1).first().let {
            ProviderAuditBridge.rowFor(it, DeviceOutcomePolicy.SideEffect.READ_ONLY).copy(
                evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
                runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
                deviceFingerprint = "fp",
            )
        }
        assertTrue(O.invariants(listOf(bad)).any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test fun `the bridge delegates to board fourteen and builds no eleventh chain`() {
        assertEquals(com.openminis.app.ui.chat.contract.UiAuditBridge.CHAIN_FIELD_NAMES,
            O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"language-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"language_overlap_before\":0"))
        assertTrue(line.contains("\"language_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"answer_text_in_audit\":false"))
        assertTrue(line.contains("\"language_in_security_boundary\":false"))
        assertTrue(line.contains("no-eleventh-bridge"))
        assertTrue(line.length < 1000)
    }

    @Test fun `the fact matrix has 24 distinct keys`() {
        assertEquals(LanguageCapabilityProbe.FACTS_COUNT, LanguageCapabilityProbe.facts.size)
        assertEquals(LanguageCapabilityProbe.facts.size,
            LanguageCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, LanguageCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(5, LanguageCapabilityProbe.INSTALLED_GAPS_COUNT)
        assertEquals(8, LanguageCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(5, LanguageCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = LanguageCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(5, d)
        assertEquals(13, ab)
        assertTrue(LanguageCapabilityProbe.invariants().isEmpty())
        assertEquals(0, LanguageCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = LanguageCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(LanguageCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = LanguageCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(LanguageCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = LanguageCapabilityProbe.disabledState()
        assertEquals(LanguageCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.languageIdCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationTokenReads > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(LanguageCapabilityProbe.line())
        assertEquals("language-capability-probe", j.getString("event"))
        assertEquals("board15-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("facts"))
        assertEquals("16/2/6", j.getString("surface_contract"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, LanguageScorecard.Dim.ALL.size)
        assertEquals(100, LanguageScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, LanguageScorecard.BOARD15_EVIDENCE.size)
        assertEquals(2, LanguageScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(80, LanguageScorecard.NORMALISED_WEIGHT)
        assertEquals(9, LanguageScorecard.ENGINEERING.size)
        assertEquals(LanguageScorecard.CeilingType.HARD_CEILING_NO_DEVICE,
            LanguageScorecard.Dim.D7.ceilingType)
    }

    @Test fun `the shipped build recomputes 8_36 with no 9 plus claim`() {
        val v = LanguageScorecard.evaluate()
        assertEquals(8.36, v.weighted, 0.001)
        assertEquals(4.0, v.minDimension, 0.0)
        assertEquals(7.5, v.minEngineeringDimension, 0.0)
        assertEquals(8.36, v.cappedScore, 0.001)
        assertEquals(17.0 / 24.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_screenshot_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_SCREENSHOT_BASELINE"))
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D7_D8"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the three recomputable scenarios agree with the research CSV`() {
        assertEquals(8.36, LanguageScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(6.44, LanguageScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(2.895, LanguageScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.36, LanguageScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.36, LanguageScorecard.FULL_EVIDENCE_SCENARIO, 0.0)
        assertEquals(6.44, LanguageScorecard.DECLARED_ONLY_SCENARIO, 0.0)
        assertEquals(2.895, LanguageScorecard.CONSERVATIVE_SCENARIO, 0.0)
        assertEquals(9.45, LanguageScorecard.NORMALISED_VIEW, 0.0)
        assertTrue(LanguageScorecard.FULL_EVIDENCE_SCENARIO < RuntimeScorecard.CLAIM_THRESHOLD)
    }

    @Test fun `declared only breaks both claims`() {
        val v = LanguageScorecard.evaluate(emptySet())
        assertEquals(6.44, v.weighted, 0.005)
        assertEquals(6.44, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = LanguageScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.36, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(7.5, v.minDimension, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D7_D8"))
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = LanguageScorecard.evaluate()
        assertEquals(9.45, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(LanguageScorecard.line().contains("\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(LanguageScorecard.line())
        assertEquals("language-scorecard", j.getString("event"))
        assertEquals("board15-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(2, j.getInt("device_baseline_dimensions"))
        assertEquals(8.36, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(9.45, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(0.708, j.getDouble("capability_rate"), 0.001)
        assertEquals(9.36, j.getDouble("device_baseline_inferred"), 0.0)
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("honesty_note").contains("third-board"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 14 no renormalisation rule`() {
        assertTrue(LanguageScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-14"))
        assertTrue(LanguageScorecard.line().contains("board15-no-production-install"))
    }
}
