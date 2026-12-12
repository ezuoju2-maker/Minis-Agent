package com.openminis.app.scheduled.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.i18n.contract.LanguageAuditBridge
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduledObservabilityTest {

    private val O = ScheduledAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the four calibrations cover all recorded states`() {
        assertEquals(4, ScheduledContractCalibration.ROWS.size)
        assertEquals(1, ScheduledContractCalibration.ROWS.count {
            it.state == ScheduledContractCalibration.State.RECALLED_SCOPE })
        assertEquals(1, ScheduledContractCalibration.ROWS.count {
            it.state == ScheduledContractCalibration.State.STALE_CONSTANT })
        assertEquals(1, ScheduledContractCalibration.ROWS.count {
            it.state == ScheduledContractCalibration.State.COMMENT_ONLY })
        assertEquals(1, ScheduledContractCalibration.ROWS.count {
            it.state == ScheduledContractCalibration.State.REGISTERED_ONLY })
    }

    @Test fun `the shipped 25 row contract is self consistent`() {
        assertTrue(ScheduledContractCalibration.contractSelfConsistent())
        assertEquals(25, ScheduledTaskSurfaceContract.Gap.values().size)
        assertEquals(25, ScheduledTaskSurfaceContract.GAPS.size)
        assertEquals(ScheduledTaskSurfaceContract.Gap.values().toList(),
            ScheduledTaskSurfaceContract.GAPS.map { it.gap })
        assertEquals(47, ScheduledTaskSurfaceContract.requiredGates().size)
        assertEquals("board16-1", ScheduledTaskSurfaceContract.POLICY_VERSION)
        assertEquals(145, ScheduledContractCalibration.CONTRACT_TEST_CONSTANT)
        assertEquals(253, ScheduledContractCalibration.MEASURED_SCHEDULED_TESTS)
        assertTrue(ScheduledContractCalibration.CONTRACT_TEST_CONSTANT !=
            ScheduledContractCalibration.MEASURED_SCHEDULED_TESTS)
    }

    @Test fun `the stale evidence guard is false until the prose is fixed`() {
        // The drift is real and registered, not silently claimed as fixed.
        assertFalse(ScheduledContractCalibration.staleEvidenceGuard())
    }

    @Test fun `the calibration line keeps the shipped version`() {
        val j = JSONObject(ScheduledContractCalibration.line())
        assertEquals("scheduled-contract-calibration", j.getString("event"))
        assertEquals("board16-2", j.getString("policy_version"))
        assertEquals("board16-1", j.getString("shipped_policy"))
        assertEquals(4, j.getInt("calibrations"))
        assertEquals(25, j.getInt("gap_enum_items"))
        assertEquals(47, j.getInt("required_gates"))
        assertTrue(j.getBoolean("contract_self_consistent"))
        assertTrue(j.getBoolean("test_constant_stale"))
        assertFalse(j.getBoolean("shipped_contract_rewritten"))
        assertFalse(j.getBoolean("shipped_version_rewritten"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the twelfth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(8, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
        }
        assertEquals(0, O.SCHEDULED_OVERLAP_BEFORE)
        assertEquals(6, O.SCHEDULED_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "task_label_in_audit", "board16_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board16_implemented")) {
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

    @Test fun `the bridge delegates to board fifteen and builds no twelfth chain`() {
        assertEquals(LanguageAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"scheduled-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"scheduled_overlap_before\":0"))
        assertTrue(line.contains("\"scheduled_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"task_label_in_audit\":false"))
        assertTrue(line.contains("no-twelfth-bridge"))
        assertTrue(line.length < 1000)
    }

    @Test fun `the fact matrix has 24 distinct keys`() {
        assertEquals(ScheduledCapabilityProbe.FACTS_COUNT, ScheduledCapabilityProbe.facts.size)
        assertEquals(ScheduledCapabilityProbe.facts.size,
            ScheduledCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, ScheduledCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(5, ScheduledCapabilityProbe.INSTALLED_GAPS_COUNT)
        assertEquals(8, ScheduledCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(5, ScheduledCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = ScheduledCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(5, d)
        assertEquals(13, ab)
        assertTrue(ScheduledCapabilityProbe.invariants().isEmpty())
        assertEquals(0, ScheduledCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = ScheduledCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(ScheduledCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = ScheduledCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(ScheduledCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = ScheduledCapabilityProbe.disabledState()
        assertEquals(ScheduledCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.alarmArmCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationAlarmArms > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(ScheduledCapabilityProbe.line())
        assertEquals("scheduled-capability-probe", j.getString("event"))
        assertEquals("board16-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("facts"))
        assertEquals("17/2/6", j.getString("surface_contract"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, ScheduledScorecard.Dim.ALL.size)
        assertEquals(100, ScheduledScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, ScheduledScorecard.BOARD16_EVIDENCE.size)
        assertEquals(2, ScheduledScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(86, ScheduledScorecard.NORMALISED_WEIGHT)
        assertEquals(9, ScheduledScorecard.ENGINEERING.size)
        assertEquals(ScheduledScorecard.CeilingType.HARD_CEILING_NO_DEVICE,
            ScheduledScorecard.Dim.D7.ceilingType)
    }

    @Test fun `the shipped build recomputes 8_57 with no 9 plus claim`() {
        val v = ScheduledScorecard.evaluate()
        assertEquals(8.57, v.weighted, 0.001)
        assertEquals(4.0, v.minDimension, 0.0)
        assertEquals(8.5, v.minEngineeringDimension, 0.0)
        assertEquals(8.57, v.cappedScore, 0.001)
        assertEquals(18.0 / 25.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_cross_timezone_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_CROSS_TIMEZONE_BASELINE"))
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D7_D8_D9"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the three recomputable scenarios agree with the research CSV`() {
        assertEquals(8.57, ScheduledScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(7.44, ScheduledScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(3.04, ScheduledScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.24, ScheduledScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.57, ScheduledScorecard.FULL_EVIDENCE_SCENARIO, 0.0)
        assertEquals(7.44, ScheduledScorecard.DECLARED_ONLY_SCENARIO, 0.0)
        assertEquals(3.04, ScheduledScorecard.CONSERVATIVE_SCENARIO, 0.0)
        assertEquals(9.31, ScheduledScorecard.NORMALISED_VIEW, 0.0)
        assertTrue(ScheduledScorecard.FULL_EVIDENCE_SCENARIO < RuntimeScorecard.CLAIM_THRESHOLD)
    }

    @Test fun `declared only breaks both claims`() {
        val v = ScheduledScorecard.evaluate(emptySet())
        assertEquals(7.44, v.weighted, 0.005)
        assertEquals(7.44, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = ScheduledScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.24, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(8.5, v.minDimension, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D7_D8_D9"))
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = ScheduledScorecard.evaluate()
        assertEquals(9.31, v.engineeringNormalised, 0.01)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(ScheduledScorecard.line().contains("\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(ScheduledScorecard.line())
        assertEquals("scheduled-scorecard", j.getString("event"))
        assertEquals("board16-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(2, j.getInt("device_baseline_dimensions"))
        assertEquals(8.57, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(9.31, j.getDouble("normalised_comparability_view"), 0.01)
        assertEquals(0.72, j.getDouble("capability_rate"), 0.001)
        assertEquals(9.24, j.getDouble("device_baseline_inferred"), 0.0)
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("honesty_note").contains("fourth-board"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 15 no renormalisation rule`() {
        assertTrue(ScheduledScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-15"))
        assertTrue(ScheduledScorecard.line().contains("board16-no-production-install"))
    }
}
