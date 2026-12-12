package com.openminis.app.ui.chat.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiObservabilityTest {

    private val O = UiAuditBridge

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

    @Test fun `the three calibrations cover declared narrowed and corrected`() {
        assertEquals(3, UiContractCalibration.ROWS.size)
        assertEquals(1, UiContractCalibration.ROWS.count {
            it.state == UiContractCalibration.State.DECLARED })
        assertEquals(1, UiContractCalibration.ROWS.count {
            it.state == UiContractCalibration.State.SCOPE_NARROWED })
        assertEquals(1, UiContractCalibration.ROWS.count {
            it.state == UiContractCalibration.State.CORRECTED })
    }

    @Test fun `the shipped contract is self consistent and must not be rewritten`() {
        assertTrue(UiContractCalibration.contractSelfConsistent())
        assertEquals(23, UiSurfaceContract.Gap.values().size)
        assertEquals(23, UiSurfaceContract.GAPS.size)
        assertEquals(UiSurfaceContract.Gap.values().toList(),
            UiSurfaceContract.GAPS.map { it.gap })
        assertEquals("board14-1", UiSurfaceContract.POLICY_VERSION)
        assertEquals(45, UiSurfaceContract.requiredGates().size)
    }

    @Test fun `the calibration line keeps the shipped version`() {
        val j = JSONObject(UiContractCalibration.line())
        assertEquals("ui-contract-calibration", j.getString("event"))
        assertEquals("board14-2", j.getString("policy_version"))
        assertEquals("board14-1", j.getString("shipped_policy"))
        assertEquals(3, j.getInt("calibrations"))
        assertEquals(23, j.getInt("gap_enum_items"))
        assertEquals(23, j.getInt("gaps_rows"))
        assertTrue(j.getBoolean("contract_self_consistent"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertEquals(136, j.getInt("measured_ui_chat_main_kt"))
        assertEquals(171, j.getInt("measured_ui_chat_test_files"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the tenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(7, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
        }
        assertEquals(0, O.UI_OVERLAP_BEFORE)
        assertEquals(6, O.UI_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "chunk_text_in_audit", "render_path_rewired", "board14_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board14_implemented")) {
            assertEquals("$key duplicated", 1, countKey(twice, key))
        }
    }

    @Test fun `a null valued chain key counts as missing`() {
        assertFalse(O.hasValue("{\"event\":\"ui-x\",\"chain_seq\":null}", "chain_seq"))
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

    @Test fun `the bridge delegates to board thirteen and builds no tenth chain`() {
        assertEquals(com.openminis.app.data.session.contract.SessionAuditBridge.CHAIN_FIELD_NAMES,
            O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"ui-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"ui_overlap_before\":0"))
        assertTrue(line.contains("\"ui_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"chunk_text_in_audit\":false"))
        assertTrue(line.contains("\"board14_implemented\":true"))
        assertTrue(line.contains("no-tenth-bridge"))
        assertTrue(line.length < 1000)
    }

    @Test fun `the fact matrix has 24 distinct keys`() {
        assertEquals(UiCapabilityProbe.FACTS_COUNT, UiCapabilityProbe.facts.size)
        assertEquals(UiCapabilityProbe.facts.size,
            UiCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, UiCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(6, UiCapabilityProbe.ABSENT_CAPABILITIES_COUNT)
        assertEquals(8, UiCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(4, UiCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = UiCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(6, d)
        assertEquals(12, ab)
        assertTrue(UiCapabilityProbe.invariants().isEmpty())
        assertEquals(0, UiCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = UiCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(UiCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = UiCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(UiCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = UiCapabilityProbe.disabledState()
        assertEquals(UiCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.composeCommitCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationTokenReads > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(UiCapabilityProbe.line())
        assertEquals("ui-capability-probe", j.getString("event"))
        assertEquals("board14-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("facts"))
        assertEquals("15/2/6", j.getString("surface_contract"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, UiScorecard.Dim.ALL.size)
        assertEquals(100, UiScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, UiScorecard.BOARD14_EVIDENCE.size)
        assertEquals(3, UiScorecard.DEVICE_DEPENDENT.size)
        assertEquals(4, UiScorecard.NORMALISED_EXCLUDED.size)
        assertEquals(70, UiScorecard.NORMALISED_WEIGHT)
        assertEquals(10, UiScorecard.ENGINEERING.size)
        assertEquals(UiScorecard.CeilingType.HARD_CEILING,
            UiScorecard.Dim.D8.ceilingType)
    }

    @Test fun `the shipped build recomputes 8_665 with no 9 plus claim`() {
        val v = UiScorecard.evaluate()
        assertEquals(8.665, v.weighted, 0.001)
        assertEquals(4.0, v.minDimension, 0.0)
        assertEquals(7.0, v.minEngineeringDimension, 0.0)
        assertEquals(8.665, v.cappedScore, 0.001)
        assertEquals(16.0 / 23.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("real_device_trace"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_TRACE"))
        assertTrue(v.capReasons.contains("PERMANENT_HARD_CEILING_D8"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `even a full device trace cannot lift the strict view past 8_775`() {
        val v = UiScorecard.evaluate(realDeviceEvidence = true)
        assertEquals(8.775, v.weighted, 0.001)
        assertEquals(8.775, v.cappedScore, 0.001)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.capReasons.contains("PERMANENT_HARD_CEILING_D8"))
        assertFalse(v.capReasons.contains("NO_DEVICE_TRACE"))
    }

    @Test fun `the three recomputable scenarios agree with the research CSV`() {
        assertEquals(8.775, UiScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(6.105, UiScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(8.775, UiScorecard.FULL_EVIDENCE_SCENARIO, 0.0)
        assertEquals(6.105, UiScorecard.DECLARED_ONLY_SCENARIO, 0.0)
        assertEquals(6.4775, UiScorecard.CONSERVATIVE_SCENARIO, 0.0)
        assertTrue(UiScorecard.FULL_EVIDENCE_SCENARIO < RuntimeScorecard.CLAIM_THRESHOLD)
    }

    @Test fun `declared only breaks both claims`() {
        val v = UiScorecard.evaluate(emptySet())
        assertEquals(6.105, v.weighted, 0.005)
        assertEquals(6.105, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = UiScorecard.evaluate()
        assertEquals(680.5 / 70.0, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(UiScorecard.line().contains("\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(UiScorecard.line())
        assertEquals("ui-scorecard", j.getString("event"))
        assertEquals("board14-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(3, j.getInt("device_dependent_dimensions"))
        assertEquals(8.665, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(9.721, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(0.696, j.getDouble("capability_rate"), 0.001)
        assertEquals(8.775, j.getDouble("full_evidence_scenario"), 0.0)
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("honesty_note").contains("8.775-below-9.0"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 13 no renormalisation rule`() {
        assertTrue(UiScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-13"))
        assertTrue(UiScorecard.line().contains("board14-render-path-not-rewired"))
    }
}
