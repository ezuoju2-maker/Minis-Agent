package com.openminis.app.memory.guard

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.memory.governor.MemoryWritePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryAuditBridgeTest {

    @Test
    fun `the reused chain can be recomputed from prev hash`() {
        val blocks = MemoryAuditBridge.buildChain(50)
        var prev = "genesis"
        for (b in blocks) {
            assertEquals(prev, b.prevHash)
            assertEquals(
                BrowserAuditBridge.hash("${b.prevHash}|${b.eventId}|${b.seq}|${b.sessionId}"),
                b.hash,
            )
            prev = b.hash
        }
        assertEquals(blocks.size, blocks.distinctBy { it.hash }.size)
    }

    @Test
    fun `startup back reference report is clean`() {
        val r = MemoryAuditBridge.backref(rows = MemoryAuditBridge.STARTUP_ROWS)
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
        val r = MemoryAuditBridge.backref(rows = MemoryAuditBridge.FULL_SUITE_ROWS)
        assertEquals(MemoryAuditBridge.FULL_SUITE_ROWS, r.rows)
        assertEquals(r.rows, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertEquals(0, r.missingFields)
        assertTrue(r.clean)
    }

    @Test
    fun `dropping chain seq collapses the back reference`() {
        val r = MemoryAuditBridge.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertTrue(r.missingFields > 0)
        assertFalse(r.bidirectionalUnique)
        assertFalse(r.clean)
    }

    @Test
    fun `shipped memory evidence lines have zero correlation fields before bridging`() {
        val recall = MemoryWritePolicy.RecallDecision(
            MemoryWritePolicy.RecallVerdict.OK, "ok", "user:profile",
            emptyList(), emptyList(), 0, 24_000)
        val lines = listOf(
            MemoryIngressGuard.audit(),
            MemorySurfaceContract.line(),
            MemoryWritePolicy.line(recall),
            MemoryWriteGuard.line(),
        )
        for (line in lines) {
            assertFalse(MemoryAuditBridge.hasValue(line, "trace_id"))
            assertFalse(MemoryAuditBridge.hasValue(line, "chain_seq"))
            assertFalse(MemoryAuditBridge.hasValue(line, "event_hash"))
        }
    }

    @Test
    fun `attach adds the correlation fields exactly once`() {
        val bare = MemoryIngressGuard.audit()
        val block = MemoryAuditBridge.buildChain(1).first()
        val bridged = MemoryAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf(
            "trace_id", "span_id", "session_id", "chain_seq", "event_hash",
            "evidence_class", "runtime_class", "side_effect", "replay_allowed",
            "untrusted_content", "body_or_secret_in_audit",
        )) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue("$key must be readable", MemoryAuditBridge.hasValue(bridged, key))
        }
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
        assertTrue(bridged.contains("\"chain_seq\":${block.seq}"))
        assertTrue(bridged.contains("\"untrusted_content\":true"))
        assertTrue(bridged.contains("\"body_or_secret_in_audit\":false"))
    }

    @Test
    fun `a null valued correlation key counts as missing`() {
        val withNull = "{\"event\":\"memory-x\",\"chain_seq\":null,\"event_hash\":null}"
        assertFalse(MemoryAuditBridge.hasValue(withNull, "chain_seq"))
        assertFalse(MemoryAuditBridge.hasValue(withNull, "event_hash"))
        assertEquals(1, countKey(withNull, "chain_seq"))
    }

    @Test
    fun `SIMULATED on DEVICE is rejected by the reused invariants`() {
        val block = MemoryAuditBridge.buildChain(1).first()
        val bad = MemoryAuditBridge.rowFor(
            block, DeviceOutcomePolicy.SideEffect.READ_ONLY).copy(
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        val v = MemoryAuditBridge.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test
    fun `unknown and destructive memory rows are never replayable`() {
        val block = MemoryAuditBridge.buildChain(1).first()
        val unknown = MemoryAuditBridge.rowFor(block, DeviceOutcomePolicy.SideEffect.UNKNOWN)
        val destructive = MemoryAuditBridge.rowFor(block, DeviceOutcomePolicy.SideEffect.DESTRUCTIVE)
        assertFalse(unknown.replayAllowed)
        assertFalse(destructive.replayAllowed)
        assertTrue(MemoryAuditBridge.invariants(listOf(unknown, destructive)).isEmpty())
    }

    @Test
    fun `startup line states the zero to six overlap change`() {
        val line = MemoryAuditBridge.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"memory-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"memory_overlap_before\":0"))
        assertTrue(line.contains("\"memory_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"body_or_secret_in_audit\":false"))
        assertTrue(line.contains("reuses-BrowserAuditBridge-chain-and-McpAuditBridge-hasValue-jvm-only"))
        assertTrue(line.length < 950)
    }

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
}
