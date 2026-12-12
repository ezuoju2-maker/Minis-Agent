package com.openminis.app.service.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import com.openminis.app.scheduled.contract.ScheduledAuditBridge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceObservabilityTest {

    private val O = ServiceAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the thirteenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(9, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.SERVICE_OVERLAP_BEFORE)
        assertEquals(6, O.SERVICE_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "notification_content_in_audit", "board17_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board17_implemented")) {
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

    @Test fun `the bridge delegates to board sixteen and builds no thirteenth chain`() {
        assertEquals(ScheduledAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"service-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"service_overlap_before\":0"))
        assertTrue(line.contains("\"service_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"notification_content_in_audit\":false"))
        assertTrue(line.contains("no-thirteenth-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1000)
        assertFalse(line.contains("\n"))
    }

    @Test fun `the fact matrix has 24 distinct keys`() {
        assertEquals(ServiceCapabilityProbe.FACTS_COUNT, ServiceCapabilityProbe.facts.size)
        assertEquals(ServiceCapabilityProbe.facts.size,
            ServiceCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, ServiceCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(6, ServiceCapabilityProbe.INSTALLED_GAPS_COUNT)
        assertEquals(7, ServiceCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(5, ServiceCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = ServiceCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(6, d)
        assertEquals(12, ab)
        assertTrue(ServiceCapabilityProbe.invariants().isEmpty())
        assertEquals(0, ServiceCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = ServiceCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(ServiceCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = ServiceCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(ServiceCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = ServiceCapabilityProbe.disabledState()
        assertEquals(ServiceCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.fgsStartCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationFgsStarts > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(ServiceCapabilityProbe.line())
        assertEquals("service-capability-probe", j.getString("event"))
        assertEquals("board17-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("facts"))
        assertEquals("18/2/6", j.getString("surface_contract"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, ServiceScorecard.Dim.ALL.size)
        assertEquals(100, ServiceScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, ServiceScorecard.BOARD17_EVIDENCE.size)
        assertEquals(1, ServiceScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(94, ServiceScorecard.NORMALISED_WEIGHT)
        assertEquals(10, ServiceScorecard.ENGINEERING.size)
        assertEquals(ServiceScorecard.CeilingType.HARD_NO_MODEL,
            ServiceScorecard.Dim.D8.ceilingType)
    }

    @Test fun `the shipped build recomputes 8_95 raw but declares only 8_90`() {
        val v = ServiceScorecard.evaluate()
        assertEquals(8.95, v.weighted, 0.001)
        assertEquals(8.90, v.cappedScore, 0.001)
        assertEquals(4.0, v.minDimension, 0.0)
        assertEquals(1.0, v.declaredOnlyMin, 0.0)
        assertEquals(8.0, v.minEngineeringDimension, 0.0)
        assertEquals(19.0 / 26.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_BASELINE"))
        assertTrue(v.capReasons.contains("DURABLE_EXECUTION_BODY_MISSING"))
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D8_D9"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the recomputable scenarios agree with the research CSV`() {
        assertEquals(8.95, ServiceScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(8.12, ServiceScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(3.67, ServiceScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.39, ServiceScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.90, ServiceScorecard.DECLARABLE_SCORE, 0.0)
        assertEquals(8.95, ServiceScorecard.FULL_EVIDENCE_RAW, 0.0)
        assertTrue(ServiceScorecard.DECLARABLE_SCORE < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(ServiceScorecard.FULL_EVIDENCE_RAW > RuntimeScorecard.CAP_NO_EVIDENCE)
    }

    @Test fun `declared only breaks both claims`() {
        val v = ServiceScorecard.evaluate(emptySet())
        assertEquals(8.12, v.weighted, 0.005)
        assertEquals(8.12, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = ServiceScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.39, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(8.5, v.minDimension, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D8_D9"))
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = ServiceScorecard.evaluate()
        assertEquals(9.27, v.engineeringNormalised, 0.01)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(ServiceScorecard.line().contains("\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(ServiceScorecard.line())
        assertEquals("service-scorecard", j.getString("event"))
        assertEquals("board17-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(8.95, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(8.90, j.getDouble("capped_score"), 0.001)
        assertEquals(9.266, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(0.731, j.getDouble("capability_rate"), 0.001)
        assertEquals(9.39, j.getDouble("device_baseline_inferred"), 0.0)
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("honesty_note").contains("fifth-board"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 16 no renormalisation rule`() {
        assertTrue(ServiceScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-16"))
        assertTrue(ServiceScorecard.line().contains("board17-no-production-install"))
    }
}
