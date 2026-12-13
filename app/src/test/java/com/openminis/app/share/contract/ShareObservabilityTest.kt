package com.openminis.app.share.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.i18n.contract.I18nAuditBridge
import com.openminis.app.provider.contract.ProviderAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.sandbox.RuntimeScorecard
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareObservabilityTest {

    private val O = ShareAuditBridge

    private fun countKey(line: String, key: String): Int {
        val marker = "\"" + key + "\":"
        var count = 0
        var at = line.indexOf(marker)
        while (at >= 0) { count++; at = line.indexOf(marker, at + marker.length) }
        return count
    }

    @Test fun `the nineteenth zero correlation field instance is proven`() {
        val lines = O.shippedEvidenceLines()
        assertEquals(10, lines.size)
        for (line in lines) {
            for (key in listOf("trace_id", "span_id", "session_id",
                "chain_seq", "event_hash")) {
                assertFalse(O.hasValue(line, key))
            }
            assertTrue(line.contains("\"security_boundary\":false"))
        }
        assertEquals(0, O.SHARE_OVERLAP_BEFORE)
        assertEquals(6, O.SHARE_OVERLAP_AFTER)
    }

    @Test fun `attach adds every chain field exactly once`() {
        val bare = O.shippedEvidenceLines().first()
        val block = O.buildChain(1).first()
        val bridged = O.attach(bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf("trace_id", "span_id", "session_id", "chain_seq",
            "event_hash", "evidence_class", "runtime_class",
            "i18n_in_security_boundary", "resource_parse_scope",
            "board22_implemented", "board23_implemented",
            "share_text_logged", "share_path_in_audit", "share_uri_in_audit")) {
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
        for (key in listOf("trace_id", "chain_seq", "event_hash",
            "board23_implemented")) {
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

    @Test fun `the bridge delegates to board twenty two and builds no parallel chain`() {
        assertEquals(I18nAuditBridge.CHAIN_FIELD_NAMES, O.CHAIN_FIELD_NAMES)
        assertEquals(3, O.buildChain(3).size)
    }

    @Test fun `startup line states the zero to six overlap change`() {
        val line = O.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"share-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":32"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"share_overlap_before\":0"))
        assertTrue(line.contains("\"share_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"share_text_logged\":false"))
        assertTrue(line.contains("\"share_path_in_audit\":false"))
        assertTrue(line.contains("\"parallel_bridge_created\":false"))
        assertTrue(line.contains("\"bridge_depth\":19"))
        assertTrue(line.contains("\"zero_correlation_fields_added\":4"))
        assertTrue(line.contains("no-parallel-bridge"))
        assertTrue(line.contains("\"security_boundary\":false"))
        assertTrue(line.length < 1300)
        assertFalse(line.contains("\n"))
    }

    @Test fun `the fact matrix has 25 distinct keys`() {
        assertEquals(ShareCapabilityProbe.FACTS_COUNT,
            ShareCapabilityProbe.facts.size)
        assertEquals(ShareCapabilityProbe.facts.size,
            ShareCapabilityProbe.facts.map { it.key }.toSet().size)
        assertEquals(6, ShareCapabilityProbe.PLATFORM_FACTS_COUNT)
        assertEquals(10, ShareCapabilityProbe.DECISION_LAYERS_COUNT)
        assertEquals(5, ShareCapabilityProbe.NOT_SUITABLE_COUNT)
        assertEquals(4, ShareCapabilityProbe.NO_DEVICE_COUNT)
    }

    @Test fun `probe counts and invariants are clean`() {
        val (a, d, ab) = ShareCapabilityProbe.counts()
        assertEquals(6, a)
        assertEquals(10, d)
        assertEquals(9, ab)
        assertTrue(ShareCapabilityProbe.invariants().isEmpty())
        assertEquals(0, ShareCapabilityProbe.facts.count {
            it.evidenceClass == RuntimeEvidenceLedger.EvidenceClass.MEASURED })
    }

    @Test fun `a tampered probe fact is caught`() {
        val bad = ShareCapabilityProbe.facts.first().copy(value = "-1")
        assertTrue(ShareCapabilityProbe.invariants(listOf(bad))
            .any { it.startsWith("MINUS_ONE_SENTINEL") })
        val nulled = ShareCapabilityProbe.facts.first().copy(value = null, reason = null)
        assertTrue(ShareCapabilityProbe.invariants(listOf(nulled))
            .any { it.startsWith("NULL_WITHOUT_REASON") })
    }

    @Test fun `10000 disabled ticks have zero side effects with a live control`() {
        val d = ShareCapabilityProbe.disabledState()
        assertEquals(ShareCapabilityProbe.DISABLED_TICKS, d.ticks)
        assertTrue(d.zeroSideEffects)
        assertTrue(d.clean)
        assertEquals(0, d.exportCount)
        assertTrue(d.enabledControlNet > 0)
        assertTrue(d.mutationExports > 0)
    }

    @Test fun `the probe line is parseable NDJSON`() {
        val j = JSONObject(ShareCapabilityProbe.line())
        assertEquals("share-capability-probe", j.getString("event"))
        assertEquals("board23-2", j.getString("policy_version"))
        assertEquals(25, j.getInt("facts"))
        assertEquals("25/1/6", j.getString("surface_contract"))
        assertEquals(6, j.getInt("drift_groups"))
        assertEquals(0, j.getInt("invariant_violations"))
        assertTrue(j.getBoolean("disabled_zero_side_effects"))
        assertTrue(j.getBoolean("simulated_evidence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the closed loop raw score never becomes a claim`() {
        val v = ShareScorecard.evaluate()
        assertTrue(v.weighted > RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.cappedScore < RuntimeScorecard.CLAIM_THRESHOLD)
        assertTrue(v.capTriggered)
        assertFalse(v.claim9Pass)
        assertFalse(v.strictClaim9Pass)
    }

    @Test fun `the normalised comparability view is printed but not claimed`() {
        val v = ShareScorecard.evaluate()
        assertEquals(9.675, v.engineeringNormalised, 0.001)
        assertTrue(v.engineeringNormalised > 9.0)
        assertTrue(ShareScorecard.line().contains(
            "\"renormalised_not_claimed\":true"))
    }

    @Test fun `the primary note keeps the boards 08 to 22 no renormalisation rule`() {
        assertTrue(ShareScorecard.line().contains(
            "strict-all-11-weighted-no-renormalisation-same-as-board08-22"))
        assertTrue(ShareScorecard.line().contains(
            "normalised-8.514-over-88"))
        assertTrue(ShareScorecard.line().contains(
            "closed-loop-9.630-cap-triggered"))
    }

    @Test fun `every shipped evidence line is bounded NDJSON`() {
        for (line in O.shippedEvidenceLines()) {
            assertTrue(line.startsWith("{"))
            assertTrue(line.endsWith("}"))
            assertTrue(line.length <= 1700)
            assertFalse(line.contains("\n"))
            val j = JSONObject(line)
            assertEquals("board23-2", j.getString("policy_version"))
            assertFalse(j.getBoolean("security_boundary"))
        }
    }

    @Test fun `cap reasons keep the six real short boards visible`() {
        val reasons = ShareScorecard.evaluate().capReasons
        for (r in listOf("NO_DEVICE_BASELINE", "INGRESS_VERDICT_NOT_ON_HOT_PATH",
            "CLIPBOARD_OVERSIZE_FAIL_OPEN", "CLIPDATA_WINDOW_BLINDSpot_BEFORE_FIX",
            "NO_AUDIT_BRIDGE_BEFORE_FIX", "GATE_NOT_MUTATION_SELFTEST",
            "SHARE_SHEET_NO_DEVICE_BASELINE")) {
            assertTrue("$r missing", reasons.contains(r))
        }
    }
}
