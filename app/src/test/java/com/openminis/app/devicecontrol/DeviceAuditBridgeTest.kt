package com.openminis.app.devicecontrol

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.web.BrowserAuditBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceAuditBridgeTest {

    @Test
    fun `the reused chain can be recomputed from prev hash`() {
        val blocks = DeviceAuditBridge.buildChain(50)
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
        val r = DeviceAuditBridge.backref(rows = DeviceAuditBridge.STARTUP_ROWS)
        assertEquals(r.rows, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertEquals(0, r.missingFields)
        assertTrue(r.invariantViolations.isEmpty())
        assertTrue(r.mutationRed)
        assertTrue(r.clean)
    }

    /** The 1,000-row acceptance report. */
    @Test
    fun `full 1000 rows map to exactly one chain block each`() {
        val r = DeviceAuditBridge.backref(rows = DeviceAuditBridge.FULL_SUITE_ROWS)
        assertEquals(DeviceAuditBridge.FULL_SUITE_ROWS, r.rows)
        assertEquals(r.rows, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertEquals(0, r.missingFields)
        assertTrue(r.clean)
    }

    @Test
    fun `dropping chain seq collapses the back reference`() {
        val r = DeviceAuditBridge.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertTrue(r.missingFields > 0)
        assertFalse(r.bidirectionalUnique)
        assertFalse(r.clean)
    }

    @Test
    fun `a null valued correlation key counts as missing`() {
        val j = ActionJournal()
        j.record("t", "ui dump", "n", "safe", "fp", ActionCode.OK, 1L)
        val line = j.export().first()
        // The key is present but the value is null: a plain `contains("key")`
        // check would be a constructive tautology here.
        assertEquals(1, countKey(line, "chain_seq"))
        assertEquals(1, countKey(line, "event_hash"))
        assertFalse(DeviceAuditBridge.hasValue(line, "trace_id"))
        assertFalse(DeviceAuditBridge.hasValue(line, "chain_seq"))
    }

    @Test
    fun `attach adds the correlation fields exactly once`() {
        val j = ActionJournal()
        j.record("t", "ui dump", "n", "safe", "fp", ActionCode.OK, 1L)
        val bare = j.bareLine(j.last()!!)
        val block = DeviceAuditBridge.buildChain(1).first()
        val bridged = DeviceAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY,
        )
        for (key in listOf(
            "trace_id", "span_id", "session_id", "chain_seq", "event_hash",
            "evidence_class", "runtime_class", "side_effect", "replay_allowed",
        )) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue("$key must have a value", DeviceAuditBridge.hasValue(bridged, key))
        }
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
        assertTrue(bridged.contains("\"chain_seq\":${block.seq}"))
    }

    @Test
    fun `exportBridged produces unique non-null back references`() {
        val j = ActionJournal()
        val blocks = DeviceAuditBridge.buildChain(5)
        repeat(5) { i ->
            j.record(
                "t", "ui dump", "n$i", "safe", "fp$i", ActionCode.OK, 1L,
                chain = blocks[i],
                effect = DeviceOutcomePolicy.SideEffect.READ_ONLY,
            )
        }
        val lines = j.exportBridged(blocks)
        assertEquals(5, lines.size)
        for ((i, line) in lines.withIndex()) {
            assertEquals(1, countKey(line, "chain_seq"))
            assertTrue(DeviceAuditBridge.hasValue(line, "event_hash"))
            assertTrue(line.contains("\"chain_seq\":${blocks[i].seq}"))
            assertTrue(j.verifyReplay().isEmpty())
        }
        assertTrue(j.verifyTerminals())
    }

    @Test
    fun `a plain record without a chain stays honestly null`() {
        val j = ActionJournal()
        j.record("t", "ui dump", "n", "safe", "fp", ActionCode.OK, 1L)
        val line = j.export().first()
        assertTrue(line.contains("\"chain_seq\":null"))
        assertTrue(line.contains("\"evidence_class\":null"))
        assertFalse(DeviceAuditBridge.hasValue(line, "chain_seq"))
    }

    @Test
    fun `SIMULATED on DEVICE is rejected by the reused invariants`() {
        val block = DeviceAuditBridge.buildChain(1).first()
        val bad = DeviceAuditBridge.rowFor(
            block, DeviceOutcomePolicy.SideEffect.READ_ONLY,
        ).copy(
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        val v = DeviceAuditBridge.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test
    fun `UNKNOWN and DESTRUCTIVE device rows are never replayable`() {
        val block = DeviceAuditBridge.buildChain(1).first()
        val unknown = DeviceAuditBridge.rowFor(block, DeviceOutcomePolicy.SideEffect.UNKNOWN)
        val destructive = DeviceAuditBridge.rowFor(block, DeviceOutcomePolicy.SideEffect.DESTRUCTIVE)
        assertFalse(unknown.replayAllowed)
        assertFalse(destructive.replayAllowed)
        assertTrue(DeviceAuditBridge.invariants(listOf(unknown, destructive)).isEmpty())
    }

    @Test
    fun `the startup line states the zero to six overlap change`() {
        val line = DeviceAuditBridge.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"device-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"device_action_overlap_before\":0"))
        assertTrue(line.contains("\"device_action_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("reuses-BrowserAuditBridge-chain-and-RuntimeEvidenceLedger-enums"))
        assertTrue(line.length < 800)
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
