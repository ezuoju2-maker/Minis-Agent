package com.openminis.app.i18n.contract

import com.openminis.app.config.contract.ConfigAuditBridge
import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class I18nObservabilityTest {

    private val O = I18nAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the eighteenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(10, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id", "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.I18N_OVERLAP_BEFORE)
        assertEquals(6, O.I18N_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "diagnostics_path_in_audit", "config_path_in_audit",
            "i18n_in_security_boundary", "resource_parse_scope",
            "board22_implemented")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash", "board22_implemented")) {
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

    @Test fun `the bridge delegates to board twenty one and builds no parallel chain`() {
        assertEquals(ConfigAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"i18n-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":31"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"i18n_overlap_before\":0"))
        assertTrue(line.contains("\"i18n_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"i18n_in_security_boundary\":false"))
        assertTrue(line.contains("\"resource_parse_scope\":\"all_tags\""))
        assertTrue(line.contains("\"parallel_bridge_created\":false"))
        assertTrue(line.contains("\"bridge_depth\":18"))
        assertTrue(line.contains("\"zero_correlation_fields_added\":3"))
        assertTrue(line.contains("no-parallel-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1300)
        assertFalse(line.contains("\n"))
    }

    @Test fun `the fact matrix has 25 distinct keys`() {
        assertEquals(I18nCapabilityProbe.FACTS_COUNT,
            I18nCapabilityProbe.facts.size)
        assertEquals(I18nCapabilityProbe.facts.size,
            I18nCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, I18nCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(10, I18nCapabilityProbe.DECISION_LAYERS_COUNT)
        assertEquals(5, I18nCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(4, I18nCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = I18nCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(10, d)
        assertEquals(9, ab)
        assertTrue(I18nCapabilityProbe.invariants().isEmpty())
        assertEquals(0, I18nCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = I18nCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(I18nCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = I18nCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(I18nCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = I18nCapabilityProbe.disabledState()
        assertEquals(I18nCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.exportCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationExports > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(I18nCapabilityProbe.line())
        assertEquals("i18n-capability-probe", j.getString("event"))
        assertEquals("board22-2", j.getString("policy_version"))
        assertEquals(25, j.getInt("facts"))
        assertEquals("23/2/6", j.getString("surface_contract"))
        assertEquals(7, j.getInt("drift_rows"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the closed loop raw score never becomes a claim`() {
        val v = I18nContractScorecard.evaluate()
        assertTrue(v.weighted > RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.cappedScore < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capTriggered)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = I18nContractScorecard.evaluate()
        assertEquals(9.707, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(I18nContractScorecard.line().contains(
            "\"renormalised_not_claimed\":true"))
    }

    @Test fun `the primary note keeps the boards 08 to 21 no renormalisation rule`() {
        assertTrue(I18nContractScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-21"))
        assertTrue(I18nContractScorecard.line().contains(
            "research-csv-weight-sum-98-calibrated-D10-5-to-7"))
        assertTrue(I18nContractScorecard.line().contains(
            "inventory-6.218-far-below-shortboard"))
    }

    @Test fun `every shipped evidence line is bounded NDJSON`() {
        for (line in O.shippedEvidenceLines()) {
            assertTrue(line.startsWith("{"))
            assertTrue(line.endsWith("}"))
            assertTrue(line.length <= 1600)
            assertFalse(line.contains("\n"))
            val j = JSONObject(line)
            assertEquals("board22-2", j.getString("policy_version"))
            assertFalse(j.getBoolean("security_boundary"))
        }
    }

    @Test fun `cap reasons keep the four real short boards visible`() {
        val reasons = I18nContractScorecard.evaluate().capReasons
        for (r in listOf("NO_DEVICE_BASELINE", "PLURALS_DROPPED_BY_STRING_ONLY_GATE",
            "RESOURCE_DRIFT_GATE_TAUTOLOGICAL", "RTL_FORCED_LTR",
            "PSEUDOLOCALE_NO_DEVICE_BASELINE")) {
            assertTrue("$r missing", reasons.contains(r))
        }
    }
}
