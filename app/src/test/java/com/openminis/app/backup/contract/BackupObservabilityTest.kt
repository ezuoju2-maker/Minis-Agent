package com.openminis.app.backup.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import com.openminis.app.service.contract.ServiceAuditBridge
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupObservabilityTest {

    private val O = BackupAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the fourteenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(9, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.BACKUP_OVERLAP_BEFORE)
        assertEquals(6, O.BACKUP_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "backup_content_in_audit", "board18_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board18_implemented")) {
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

    @Test fun `the bridge delegates to board seventeen and builds no fourteenth chain`() {
        assertEquals(ServiceAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"backup-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"backup_overlap_before\":0"))
        assertTrue(line.contains("\"backup_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"backup_content_in_audit\":false"))
        assertTrue(line.contains("no-fourteenth-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1000)
        assertFalse(line.contains("\n"))
    }

    @Test fun `the fact matrix has 24 distinct keys`() {
        assertEquals(BackupCapabilityProbe.FACTS_COUNT, BackupCapabilityProbe.facts.size)
        assertEquals(BackupCapabilityProbe.facts.size,
            BackupCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, BackupCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(7, BackupCapabilityProbe.DECISION_LAYERS_COUNT)
        assertEquals(6, BackupCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(5, BackupCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = BackupCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(7, d)
        assertEquals(11, ab)
        assertTrue(BackupCapabilityProbe.invariants().isEmpty())
        assertEquals(0, BackupCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = BackupCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(BackupCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = BackupCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(BackupCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = BackupCapabilityProbe.disabledState()
        assertEquals(BackupCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.exportCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationExports > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(BackupCapabilityProbe.line())
        assertEquals("backup-capability-probe", j.getString("event"))
        assertEquals("board18-2", j.getString("policy_version"))
        assertEquals(24, j.getInt("facts"))
        assertEquals("19/2/6", j.getString("surface_contract"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `eleven dimensions sum to one hundred`() {
        assertEquals(11, BackupScorecard.Dim.ALL.size)
        assertEquals(100, BackupScorecard.Dim.WEIGHT_SUM)
        assertEquals(11, BackupScorecard.BOARD18_EVIDENCE.size)
        assertEquals(1, BackupScorecard.DEVICE_BASELINE_DIMS.size)
        assertEquals(92, BackupScorecard.NORMALISED_WEIGHT)
        assertEquals(10, BackupScorecard.ENGINEERING.size)
        assertEquals(7, BackupScorecard.BODY.size)
        assertEquals(BackupScorecard.CeilingType.HARD_NO_MODEL,
            BackupScorecard.Dim.D8.ceilingType)
    }

    @Test fun `the shipped build recomputes 8_93 raw but declares only 8_90`() {
        val v = BackupScorecard.evaluate()
        assertEquals(8.93, v.weighted, 0.001)
        assertEquals(8.90, v.cappedScore, 0.001)
        assertEquals(4.0, v.minDimension, 0.0)
        assertEquals(1.0, v.declaredOnlyMin, 0.0)
        assertEquals(7.5, v.minEngineeringDimension, 0.0)
        assertEquals(9.513, v.bodyScore, 0.001)
        assertEquals(20.0 / 27.0, v.capabilityRate, 0.0001)
        assertEquals(1, v.evidenceMissing.size)
        assertTrue(v.evidenceMissing.contains("device_baseline"))
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertTrue(v.platformHardCeiling)
        assertTrue(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("NO_DEVICE_BASELINE"))
        assertTrue(v.capReasons.contains("PRODUCER_REOPEN_MISSING"))
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D8_D10_D11"))
        assertTrue(v.capReasons.any { it.startsWith("SHORTBOARD") })
    }

    @Test fun `the recomputable scenarios agree with the research CSV`() {
        assertEquals(8.93, BackupScorecard.withEvidenceWeighted(), 0.001)
        assertEquals(8.35, BackupScorecard.declaredOnlyWeighted(), 0.001)
        assertEquals(3.69, BackupScorecard.conservativeWeighted(), 0.001)
        assertEquals(9.42, BackupScorecard.deviceBaselineWeighted(), 0.001)
        assertEquals(8.90, BackupScorecard.DECLARABLE_SCORE, 0.0)
        assertEquals(8.93, BackupScorecard.FULL_EVIDENCE_RAW, 0.0)
        assertTrue(BackupScorecard.DECLARABLE_SCORE < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(BackupScorecard.FULL_EVIDENCE_RAW > RuntimeScorecard.CAP_NO_EVIDENCE)
    }

    @Test fun `declared only breaks both claims`() {
        val v = BackupScorecard.evaluate(emptySet())
        assertEquals(8.35, v.weighted, 0.005)
        assertEquals(8.35, v.cappedScore, 0.005)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertEquals(12, v.evidenceMissing.size)
        assertTrue(v.capReasons.any { it.startsWith("MISSING_ENGINEERING") })
    }

    @Test fun `a device baseline is an inference not a claim`() {
        val v = BackupScorecard.evaluate(deviceBaseline = true)
        assertEquals(9.42, v.weighted, 0.001)
        assertEquals(8.9, v.cappedScore, 0.001)
        assertEquals(8.5, v.minDimension, 0.0)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
        assertFalse(v.noDeviceCeiling)
        assertTrue(v.capReasons.contains("EVIDENCE_FORM_CEILING_D8_D10_D11"))
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = BackupScorecard.evaluate()
        assertEquals(9.359, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(BackupScorecard.line().contains("\"renormalised_not_claimed\":true"))
    }

    @Test fun `the scorecard line is parseable NDJSON with all views`() {
        val j = JSONObject(BackupScorecard.line())
        assertEquals("backup-scorecard", j.getString("event"))
        assertEquals("board18-2", j.getString("policy_version"))
        assertEquals(11, j.getInt("dimensions"))
        assertEquals(100, j.getInt("weight_sum"))
        assertEquals(8.93, j.getDouble("weighted_all_11"), 0.001)
        assertEquals(8.90, j.getDouble("capped_score"), 0.001)
        assertEquals(9.513, j.getDouble("body_d1_d7_score"), 0.001)
        assertEquals(9.359, j.getDouble("normalised_comparability_view"), 0.001)
        assertEquals(0.741, j.getDouble("capability_rate"), 0.001)
        assertEquals(9.42, j.getDouble("device_baseline_inferred"), 0.0)
        assertFalse(j.getBoolean("claim_9_pass"))
        assertFalse(j.getBoolean("strict_claim_9_pass"))
        assertTrue(j.getBoolean("platform_hard_ceiling"))
        assertTrue(j.getBoolean("no_device_ceiling"))
        assertTrue(j.getBoolean("renormalised_not_claimed"))
        assertTrue(j.getString("honesty_note").contains("sixth-board"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the primary note keeps the boards 08 to 17 no renormalisation rule`() {
        assertTrue(BackupScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-17"))
        assertTrue(BackupScorecard.line().contains("board18-no-production-install"))
    }
}
