package com.openminis.app.provider.contract

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.memory.guard.MemoryAuditBridge
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderAuditBridgeTest {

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

    @Test
    fun `the seventh zero correlation field instance is proven`() {
        val lines = ProviderAuditBridge.shippedEvidenceLines()
        assertEquals(5, lines.size)
        for (line in lines) {
            assertFalse(ProviderAuditBridge.hasValue(line, "trace_id"))
            assertFalse(ProviderAuditBridge.hasValue(line, "span_id"))
            assertFalse(ProviderAuditBridge.hasValue(line, "session_id"))
            assertFalse(ProviderAuditBridge.hasValue(line, "chain_seq"))
            assertFalse(ProviderAuditBridge.hasValue(line, "event_hash"))
        }
        assertEquals(0, ProviderAuditBridge.PROVIDER_OVERLAP_BEFORE)
        assertEquals(6, ProviderAuditBridge.PROVIDER_OVERLAP_AFTER)
    }

    @Test
    fun `attach adds every correlation field exactly once`() {
        val bare = ProviderAuditBridge.shippedEvidenceLines().first()
        val block = ProviderAuditBridge.buildChain(1).first()
        val bridged = ProviderAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf(
            "trace_id", "span_id", "session_id", "chain_seq", "event_hash",
            "evidence_class", "runtime_class", "side_effect", "replay_allowed",
            "untrusted_content", "body_or_secret_in_audit",
            "prompt_or_key_in_audit", "vendor_replay", "board12_contract_only",
        )) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue("$key must be readable",
                ProviderAuditBridge.hasValue(bridged, key))
        }
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
        assertTrue(bridged.contains("\"prompt_or_key_in_audit\":false"))
        assertTrue(bridged.contains("\"vendor_replay\":false"))
        assertTrue(bridged.contains("\"board12_contract_only\":true"))
    }

    @Test
    fun `attaching twice stays idempotent`() {
        val bare = ProviderAuditBridge.shippedEvidenceLines()[2]
        val block = ProviderAuditBridge.buildChain(1).first()
        val once = ProviderAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        val twice = ProviderAuditBridge.attach(
            once, block, DeviceOutcomePolicy.SideEffect.IDEMPOTENT)
        assertEquals(once, twice)
        for (key in listOf("trace_id", "chain_seq", "event_hash",
            "prompt_or_key_in_audit")) {
            assertEquals("$key duplicated", 1, countKey(twice, key))
        }
    }

    @Test
    fun `a null valued correlation key counts as missing`() {
        val withNull = "{\"event\":\"provider-x\"," +
            "\"chain_seq\":null,\"event_hash\":null}"
        assertFalse(ProviderAuditBridge.hasValue(withNull, "chain_seq"))
        assertFalse(ProviderAuditBridge.hasValue(withNull, "event_hash"))
        assertEquals(1, countKey(withNull, "chain_seq"))
    }

    @Test
    fun `startup back reference report is clean`() {
        val r = ProviderAuditBridge.backref(rows = ProviderAuditBridge.STARTUP_ROWS)
        assertEquals(r.rows, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertEquals(0, r.missingFields)
        assertTrue(r.invariantViolations.isEmpty())
        assertTrue(r.mutationRed)
        assertTrue(r.clean)
    }

    @Test
    fun `full 1000 rows map to exactly one chain block each`() {
        val r = ProviderAuditBridge.backref(rows = ProviderAuditBridge.FULL_SUITE_ROWS)
        assertEquals(1_000, r.rows)
        assertEquals(1_000, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertTrue(r.clean)
    }

    @Test
    fun `dropping chain seq collapses the back reference`() {
        val r = ProviderAuditBridge.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertTrue(r.missingFields > 0)
        assertFalse(r.clean)
    }

    @Test
    fun `SIMULATED on DEVICE is rejected by the reused invariants`() {
        val block = ProviderAuditBridge.buildChain(1).first()
        val bad = ProviderAuditBridge.rowFor(
            block, DeviceOutcomePolicy.SideEffect.READ_ONLY).copy(
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        assertTrue(ProviderAuditBridge.invariants(listOf(bad))
            .any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test
    fun `the bridge delegates to board ten not a seventh chain`() {
        assertTrue(ProviderAuditBridge.CHAIN_FIELD_NAMES ==
            MemoryAuditBridge.CHAIN_FIELD_NAMES)
        assertTrue(ProviderAuditBridge.buildChain(3).size == 3)
    }

    @Test
    fun `startup line states the zero to six overlap change`() {
        val line = ProviderAuditBridge.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"provider-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"provider_overlap_before\":0"))
        assertTrue(line.contains("\"provider_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"prompt_or_key_in_audit\":false"))
        assertTrue(line.contains("\"vendor_replay\":false"))
        assertTrue(line.contains("\"board12_contract_only\":true"))
        assertTrue(line.contains("delegates-board10-MemoryAuditBridge-to-board06-chain-no-seventh-bridge"))
        assertTrue(line.length < 1000)
    }
}
