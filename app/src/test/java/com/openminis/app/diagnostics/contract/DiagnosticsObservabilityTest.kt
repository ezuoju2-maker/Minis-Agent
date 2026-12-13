package com.openminis.app.diagnostics.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.distribution.contract.DistributionAuditBridge
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsObservabilityTest {

    private val O = DiagnosticsAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the sixteenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(9, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.DIAGNOSTICS_OVERLAP_BEFORE)
        assertEquals(6, O.DIAGNOSTICS_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "distribution_path_in_audit", "diagnostics_path_in_audit",
            "board20_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board20_implemented")) {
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

    @Test fun `the bridge delegates to board nineteen and builds no parallel chain`() {
        assertEquals(DistributionAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"diagnostics-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":29"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"diagnostics_overlap_before\":0"))
        assertTrue(line.contains("\"diagnostics_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"diagnostics_path_in_audit\":false"))
        assertTrue(line.contains("no-parallel-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1100)
        assertFalse(line.contains("\n"))
    }

    @Test fun `the fact matrix has 25 distinct keys`() {
        assertEquals(DiagnosticsCapabilityProbe.FACTS_COUNT,
            DiagnosticsCapabilityProbe.facts.size)
        assertEquals(DiagnosticsCapabilityProbe.facts.size,
            DiagnosticsCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, DiagnosticsCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(9, DiagnosticsCapabilityProbe.DECISION_LAYERS_COUNT)
        assertEquals(5, DiagnosticsCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(5, DiagnosticsCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = DiagnosticsCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(9, d)
        assertEquals(10, ab)
        assertTrue(DiagnosticsCapabilityProbe.invariants().isEmpty())
        assertEquals(0, DiagnosticsCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = DiagnosticsCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(DiagnosticsCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = DiagnosticsCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(DiagnosticsCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = DiagnosticsCapabilityProbe.disabledState()
        assertEquals(DiagnosticsCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.exportCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationExports > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(DiagnosticsCapabilityProbe.line())
        assertEquals("diagnostics-capability-probe", j.getString("event"))
        assertEquals("board20-2", j.getString("policy_version"))
        assertEquals(25, j.getInt("facts"))
        assertEquals("21/2/6", j.getString("surface_contract"))
        assertEquals(3, j.getInt("drift_rows"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, DiagnosticsScorecard.Dim.ALL.size)
        assertEquals(100, DiagnosticsScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, DiagnosticsScorecard.BOARD20_EVIDENCE.size)
        assertEquals(2, DiagnosticsScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(9, DiagnosticsScorecard.ENGINEERING.size)
        assertEquals(94, DiagnosticsScorecard.NORMALISED_WEIGHT)
        assertEquals(6, DiagnosticsScorecard.BODY.size)
        assertEquals(60, DiagnosticsScorecard.BODY_WEIGHT)
        assertEquals(DiagnosticsScorecard.CeilingType.HARD_PLATFORM,
            DiagnosticsScorecard.Dim.D2.ceilingType)
        assertEquals(DiagnosticsScorecard.CeilingType.HARD_NO_MODEL,
            DiagnosticsScorecard.Dim.D8.ceilingType)
        assertEquals(DiagnosticsScorecard.CeilingType.HARD_NO_METRIC,
            DiagnosticsScorecard.Dim.D9.ceilingType)
    }

    @Test fun `the closed loop recomputes 9_702 raw but declares only 8_90`() {
        val v = DiagnosticsScorecard.evaluate()
        assertEquals(9.702, v.weighted, 0.001)
        assertEquals(8.90, v.cappedScore, 0.001)
        assertTrue(v.capTriggered)
        assertEquals(8.0, v.minDimension, 0.0)
        assertEquals(9.5, v.minEngineeringDimension, 0.0)
        assertEquals(9.917, v.bodyScore, 0.001)
        assertEquals(22.0 / 29.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_BASELINE"))
        assertTrue(v.capReasons.contains("TRACE_CROSS_PROCESS_ABSENT"))
        assertTrue(v.capReasons.contains("SLO_NO_DENOMINATOR"))
        assertTrue(v.capReasons.contains("DOC_ARTIFACTS_MISSING"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the recomputable scenarios agree with the research CSV`() {
        assertEquals(9.702, DiagnosticsScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(8.580, DiagnosticsScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(7.032, DiagnosticsScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.622, DiagnosticsScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.90, DiagnosticsScorecard.DECLARABLE_SCORE, 0.0)
        assertEquals(9.702, DiagnosticsScorecard.FULL_EVIDENCE_RAW, 0.0)
        assertEquals(8.580, DiagnosticsScorecard.INVENTORY_RAW, 0.0)
        assertTrue(DiagnosticsScorecard.DECLARABLE_SCORE <
            RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(DiagnosticsScorecard.FULL_EVIDENCE_RAW >
            RuntimeScorecard.CAP_NO_EVIDENCE)
    }

    @Test fun `the inventory view matches the research step one conclusion`() {
        val v = DiagnosticsScorecard.evaluate(emptySet())
        assertEquals(8.580, v.weighted, 0.005)
        assertFalse(v.capTriggered)
        assertEquals(8.580, v.cappedScore, 0.005)
        assertEquals(8.58, DiagnosticsScorecard.INVENTORY_DECLARABLE, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = DiagnosticsScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.622, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(8.0, v.minDimension, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = DiagnosticsScorecard.evaluate()
        assertEquals(9.811, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(DiagnosticsScorecard.line().contains(
            "\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(DiagnosticsScorecard.line())
        assertEquals("diagnostics-scorecard", j.getString("event"))
        assertEquals("board20-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(8.580, j.getDouble("inventory_raw"), 0.001)
        assertEquals(9.702, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(8.90, j.getDouble("capped_score"), 0.001)
        assertEquals(9.917, j.getDouble("body_score"), 0.001)
        assertEquals(9.811, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(22.0 / 29.0, j.getDouble("capability_rate"), 0.001)
        assertEquals(9.622, j.getDouble("device_baseline_inferred"), 0.0)
        assertTrue(j.getBoolean("cap_triggered"))
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("dual_view_note").contains("not-unified"))
        assertTrue(j.getString("honesty_note").contains("eighth-board"))
        assertTrue(j.getString("boundary_note").contains("no-uploader"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 19 no renormalisation rule`() {
        assertTrue(DiagnosticsScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-19"))
        assertTrue(DiagnosticsScorecard.line().contains(
            "D8-trace-cross-process-D9-no-slo-denominator-D11-doc-truth-D2-platform-hard-ceiling"))
    }
}
