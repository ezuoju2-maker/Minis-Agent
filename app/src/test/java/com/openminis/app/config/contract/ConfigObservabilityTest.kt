package com.openminis.app.config.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.diagnostics.contract.DiagnosticsAuditBridge
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigObservabilityTest {

    private val O = ConfigAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the seventeenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(10, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.CONFIG_OVERLAP_BEFORE)
        assertEquals(6, O.CONFIG_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "diagnostics_path_in_audit", "config_path_in_audit",
            "config_epoch_in_audit", "board21_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board21_implemented")) {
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

    @Test fun `the bridge delegates to board twenty and builds no parallel chain`() {
        assertEquals(DiagnosticsAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"config-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":30"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"config_overlap_before\":0"))
        assertTrue(line.contains("\"config_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"config_path_in_audit\":false"))
        assertTrue(line.contains("\"parallel_bridge_created\":false"))
        assertTrue(line.contains("\"bridge_depth\":17"))
        assertTrue(line.contains("\"zero_correlation_fields_added\":3"))
        assertTrue(line.contains("no-parallel-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1300)
        assertFalse(line.contains("\n"))
    }

    @Test fun `the fact matrix has 25 distinct keys`() {
        assertEquals(ConfigCapabilityProbe.FACTS_COUNT,
            ConfigCapabilityProbe.facts.size)
        assertEquals(ConfigCapabilityProbe.facts.size,
            ConfigCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, ConfigCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(10, ConfigCapabilityProbe.DECISION_LAYERS_COUNT)
        assertEquals(5, ConfigCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(4, ConfigCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = ConfigCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(10, d)
        assertEquals(9, ab)
        assertTrue(ConfigCapabilityProbe.invariants().isEmpty())
        assertEquals(0, ConfigCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = ConfigCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(ConfigCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = ConfigCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(ConfigCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = ConfigCapabilityProbe.disabledState()
        assertEquals(ConfigCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.exportCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationExports > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(ConfigCapabilityProbe.line())
        assertEquals("config-capability-probe", j.getString("event"))
        assertEquals("board21-2", j.getString("policy_version"))
        assertEquals(25, j.getInt("facts"))
        assertEquals("22/2/6", j.getString("surface_contract"))
        assertEquals(1, j.getInt("drift_rows"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, ConfigContractScorecard.Dim.ALL.size)
        assertEquals(100, ConfigContractScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, ConfigContractScorecard.BOARD21_EVIDENCE.size)
        assertEquals(2, ConfigContractScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(9, ConfigContractScorecard.ENGINEERING.size)
        assertEquals(82, ConfigContractScorecard.NORMALISED_WEIGHT)
        assertEquals(4, ConfigContractScorecard.BODY.size)
        assertEquals(42, ConfigContractScorecard.BODY_WEIGHT)
        assertEquals(ConfigContractScorecard.CeilingType.HARD_PLATFORM,
            ConfigContractScorecard.Dim.D2.ceilingType)
        assertEquals(ConfigContractScorecard.CeilingType.HARD_NO_DEVICE,
            ConfigContractScorecard.Dim.D5.ceilingType)
        assertEquals(ConfigContractScorecard.CeilingType.HARD_NO_MODEL,
            ConfigContractScorecard.Dim.D8.ceilingType)
    }

    @Test fun `the closed loop recomputes 9_366 raw but declares only 8_90`() {
        val v = ConfigContractScorecard.evaluate()
        assertEquals(9.366, v.weighted, 0.001)
        assertEquals(8.90, v.cappedScore, 0.001)
        assertTrue(v.capTriggered)
        assertEquals(8.4, v.minDimension, 0.001)
        assertEquals(8.6, v.minEngineeringDimension, 0.001)
        assertEquals(9.776, v.bodyScore, 0.001)
        assertEquals(23.0 / 30.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_BASELINE"))
        assertTrue(v.capReasons.contains("PRECEDENCE_IMPLICIT"))
        assertTrue(v.capReasons.contains("BUDGET_NOT_CONFIGURABLE"))
        assertTrue(v.capReasons.contains("HOT_SWAP_NO_EPOCH_PIN"))
        assertTrue(v.capReasons.contains("DOC_ARTIFACTS_MISSING"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the recomputable scenarios agree with the research CSV`() {
        assertEquals(9.366, ConfigContractScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(5.822, ConfigContractScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(5.382, ConfigContractScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.366, ConfigContractScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.90, ConfigContractScorecard.DECLARABLE_SCORE, 0.0)
        assertEquals(9.366, ConfigContractScorecard.FULL_EVIDENCE_RAW, 0.0)
        assertEquals(5.822, ConfigContractScorecard.INVENTORY_RAW, 0.0)
        assertTrue(ConfigContractScorecard.DECLARABLE_SCORE <
            RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(ConfigContractScorecard.FULL_EVIDENCE_RAW >
            RuntimeScorecard.CAP_NO_EVIDENCE)
    }

    @Test fun `the inventory view is far below the shortboard line`() {
        val v = ConfigContractScorecard.evaluate(emptySet())
        assertEquals(5.822, v.weighted, 0.005)
        assertFalse(v.capTriggered)
        assertEquals(5.822, v.cappedScore, 0.005)
        assertEquals(5.82, ConfigContractScorecard.INVENTORY_DECLARABLE, 0.0)
        assertTrue(v.minDimension < RuntimeScorecard.SHORTBOARD_MIN)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = ConfigContractScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.366, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(8.4, v.minDimension, 0.001)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = ConfigContractScorecard.evaluate()
        assertEquals(9.559, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(ConfigContractScorecard.line().contains(
            "\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(ConfigContractScorecard.line())
        assertEquals("config-contract-scorecard", j.getString("event"))
        assertEquals("board21-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(5.822, j.getDouble("inventory_raw"), 0.001)
        assertEquals(9.366, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(8.90, j.getDouble("capped_score"), 0.001)
        assertEquals(9.776, j.getDouble("body_score"), 0.001)
        assertEquals(9.559, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(23.0 / 30.0, j.getDouble("capability_rate"), 0.001)
        assertEquals(9.366, j.getDouble("device_baseline_inferred"), 0.0)
        assertTrue(j.getBoolean("cap_triggered"))
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("dual_view_note").contains("not-unified"))
        assertTrue(j.getString("honesty_note").contains("ninth-board"))
        assertTrue(j.getString("boundary_note").contains("no-uploader"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 20 no renormalisation rule`() {
        assertTrue(ConfigContractScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-20"))
        assertTrue(ConfigContractScorecard.line().contains(
            "D5-apply-async-no-fsync-D8-budget-not-configurable"))
    }
}
