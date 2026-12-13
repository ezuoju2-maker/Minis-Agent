package com.openminis.app.board24.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import com.openminis.app.share.contract.ShareAuditBridge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Board24ObservabilityTest {

    private val O = Board24AuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the twentieth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(16, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id",
                "chain_seq", "event_hash")) assertFalse(O.hasValue(line, key))
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.BOARD24_OVERLAP_BEFORE)
        assertEquals(6, O.BOARD24_OVERLAP_AFTER)
        assertEquals(20, O.BRIDGE_DEPTH)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block,
            DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "board23_implemented", "board24_implemented",
            "board24_text_in_audit", "board24_path_in_audit")) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue(O.hasValue(bridged, key))
        }
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
    }

    @Test fun `attaching twice stays idempotent`() {
        val block = O.buildChain(1).first()
        val once = O.attach(O.shippedEvidenceLines()[1], block,
            DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        val twice = O.attach(once, block,
            DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        assertEquals(once, twice)
        for (key in listOf("trace_id", "chain_seq", "event_hash",
            "board24_implemented")) {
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
        assertTrue(full.clean)
    }

    @Test fun `dropping chain seq collapses the back reference`() {
        val r = O.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertFalse(r.clean)
    }

    @Test fun `the bridge delegates to board twenty three and builds no parallel chain`() {
        assertEquals(ShareAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"board24-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":36"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"board24_overlap_before\":0"))
        assertTrue(line.contains("\"board24_overlap_after\":6"))
        assertTrue(line.contains("\"board24_implemented\":true"))
        assertTrue(line.contains("\"parallel_bridge_created\":false"))
        assertTrue(line.contains("\"bridge_depth\":20"))
        assertTrue(line.contains("\"zero_correlation_fields_added\":3"))
        assertTrue(line.contains("no-parallel-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1400)
        assertFalse(line.contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        val S = Board24Scorecard
        assertEquals(11, Board24Scorecard.Dim.ALL.size)
        assertEquals(100, Board24Scorecard.Dim.WEIGHT_SUM)
        assertEquals(11, S.BOARD24_EVIDENCE.size)
        assertEquals(3, S.DEVICE_BASELINE_DIMS.size)
        assertEquals(8, S.ENGINEERING.size)
        assertEquals(88, S.NORMALISED_WEIGHT)
        assertEquals(42, S.BODY_WEIGHT)
        assertEquals(Board24Scorecard.CeilingType.HARD_PLATFORM_AND_NO_DEVICE,
            Board24Scorecard.Dim.D8.ceilingType)
        assertEquals(Board24Scorecard.CeilingType.HARD_NO_DEVICE,
            Board24Scorecard.Dim.D11.ceilingType)
    }

    @Test fun `the recomputable scenarios agree with the calibrated csv`() {
        val S = Board24Scorecard
        assertEquals(9.533, S.withEvidenceWeighted(), 0.001)
        assertEquals(7.594, S.declaredOnlyWeighted(), 0.001)
        assertEquals(8.563, S.conservativeWeighted(), 0.001)
        assertEquals(9.577, S.deviceBaselineWeighted(), 0.001)
        assertEquals(9.533, S.FULL_EVIDENCE_RAW, 0.0)
        assertEquals(8.90, S.DECLARABLE_SCORE, 0.0)
        assertEquals(9.587, S.NORMALISED_VIEW, 0.0)
    }

    @Test fun `closed loop raw 9_533 is capped to a declarable 8_90`() {
        val v = Board24Scorecard.evaluate()
        assertEquals(9.533, v.weighted, 0.001)
        assertEquals(8.90, v.cappedScore, 0.001)
        assertTrue(v.capTriggered)
        assertEquals(9.0, v.minDimension, 0.001)
        assertEquals(9.5, v.minEngineeringDimension, 0.001)
        assertEquals(9.457, v.bodyScore, 0.002)
        assertEquals(9.587, v.engineeringNormalised, 0.002)
        assertEquals(32.0 / 36.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_BASELINE"))
        assertTrue(v.capReasons.contains("NEW_SURFACES_REQUIRE_BUILD_NOT_EVIDENCE_ONLY"))
        assertTrue(v.capReasons.contains("NO_WORKFLOW_AUTO_MUTATION_STEP"))
        assertTrue(v.capReasons.contains("DOC_ARTIFACTS_MISSING"))
        assertFalse(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `inventory sits far below the shortboard line`() {
        val v = Board24Scorecard.evaluate(emptySet())
        assertEquals(7.594, v.weighted, 0.005)
        assertFalse(v.capTriggered)
        assertEquals(7.594, v.cappedScore, 0.005)
        assertEquals(7.59, Board24Scorecard.INVENTORY_DECLARABLE, 0.0)
        assertEquals(6.4, v.minDimension, 0.001)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD:6.4") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = Board24Scorecard.evaluate(deviceBaseline = true)
        assertEquals(9.577, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
    }

    @Test fun `the scorecard line carries both views and the cap reasons`() {
        val j = JSONObject(Board24Scorecard.line())
        assertEquals("board24-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(7.594, j.getDouble("inventory_raw"), 0.001)
        assertEquals(9.533, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(8.90, j.getDouble("capped_score"), 0.001)
        assertEquals(9.587, j.getDouble("normalised_comparability_view"), 0.002)
        assertEquals(9.577, j.getDouble("device_baseline_inferred"), 0.0)
        assertTrue(j.getBoolean("cap_triggered"))
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("dual_view_note").contains("not-unified"))
        assertTrue(j.getString("honesty_note").contains("twelfth-board"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = Board24Scorecard.evaluate()
        assertEquals(9.587, v.engineeringNormalised, 0.002)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(Board24Scorecard.line().contains(
            "\"renormalised_not_claimed\":true"))
    }

    @Test fun `the closed loop raw score never becomes a claim`() {
        val v = Board24Scorecard.evaluate()
        assertTrue(v.weighted > RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.cappedScore < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capTriggered)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
    }

    @Test fun `the fact matrix has 32 distinct keys`() {
        val P = Board24CapabilityProbe
        assertEquals(P.FACTS_COUNT, P.facts.size)
        assertEquals(P.facts.size, P.facts.map { it.key }.toSet().size)
        assertEquals(6, P.PLATFORM_FACTS_COUNT)
        assertEquals(16, P.DECISION_LAYERS_COUNT)
        assertEquals(6, P.NOT_SUITABLE_COUNT)
        assertEquals(4, P.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = Board24CapabilityProbe.counts()
        assertEquals(6, a); assertEquals(16, d); assertEquals(10, ab)
        assertTrue(Board24CapabilityProbe.invariants().isEmpty())
        assertEquals(0, Board24CapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = Board24CapabilityProbe.disabledState()
        assertEquals(Board24CapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationExports > 0)
    }

    @Test fun `probe line is parseable NDJSON`() {
        val j = JSONObject(Board24CapabilityProbe.line())
        assertEquals(32, j.getInt("facts"))
        assertEquals("31/2/3", j.getString("surface_contract"))
        assertEquals(1, j.getInt("drift_rows"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `docs truth reports three missing artifacts without rewriting contracts`() {
        val d = Board24DocsTruth.shipped()
        assertEquals(Board24DocsTruth.Verdict.MISSING_ARTIFACT, d.verdict)
        assertEquals(3, d.missing.size)
        assertEquals(36, d.gapEnumCount)
        assertEquals(33, d.gapsRows)
        assertFalse(d.driftRecorded)
        assertEquals(Board24DocsTruth.Verdict.CONSISTENT,
            Board24DocsTruth.readyModel().verdict)
        val j = JSONObject(Board24DocsTruth.line())
        assertEquals("missing_artifact", j.getString("verdict"))
        assertEquals(1, j.getInt("constant_drift_groups"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertTrue(j.getBoolean("observability_lock_untouched"))
        assertTrue(j.getBoolean("sharing_lock_untouched"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `every shipped evidence line is bounded NDJSON`() {
        for (line in O.shippedEvidenceLines()) {
            assertTrue(line.startsWith("{")); assertTrue(line.endsWith("}"))
            assertTrue(line.length <= 1800)
            assertFalse(line.contains("\n"))
            assertEquals("board24-2", JSONObject(line).getString("policy_version"))
            assertFalse(JSONObject(line).getBoolean("security_boundary"))
        }
    }
}
