package com.openminis.app.skills.guard

import com.openminis.app.devicecontrol.DeviceOutcomePolicy
import com.openminis.app.sandbox.RuntimeEvidenceLedger
import com.openminis.app.skills.manifest.SkillManifest
import com.openminis.app.web.BrowserAuditBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillAuditBridgeTest {

    @Test
    fun `the reused chain can be recomputed from prev hash`() {
        val blocks = SkillAuditBridge.buildChain(50)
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
        val r = SkillAuditBridge.backref(rows = SkillAuditBridge.STARTUP_ROWS)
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
        val r = SkillAuditBridge.backref(rows = SkillAuditBridge.FULL_SUITE_ROWS)
        assertEquals(SkillAuditBridge.FULL_SUITE_ROWS, r.rows)
        assertEquals(r.rows, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertEquals(0, r.missingFields)
        assertTrue(r.clean)
    }

    @Test
    fun `dropping chain seq collapses the back reference`() {
        val r = SkillAuditBridge.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertTrue(r.missingFields > 0)
        assertFalse(r.bidirectionalUnique)
        assertFalse(r.clean)
    }

    @Test
    fun `shipped skill evidence lines have zero correlation fields before bridging`() {
        val registration = SkillManifest.Registration(
            accepted = emptyList(), rejected = emptyList(), generation = 1, conflicts = 0)
        val lines = listOf(
            SkillDefinitionGuard.audit(),
            SkillSurfaceContract.line(),
            SkillManifest.line(registration),
        )
        for (line in lines) {
            assertFalse(SkillAuditBridge.hasValue(line, "trace_id"))
            assertFalse(SkillAuditBridge.hasValue(line, "chain_seq"))
            assertFalse(SkillAuditBridge.hasValue(line, "event_hash"))
        }
    }

    @Test
    fun `attach adds the correlation fields exactly once`() {
        val bare = SkillDefinitionGuard.audit()
        val block = SkillAuditBridge.buildChain(1).first()
        val bridged = SkillAuditBridge.attach(
            bare, block, DeviceOutcomePolicy.SideEffect.READ_ONLY)
        for (key in listOf(
            "trace_id", "span_id", "session_id", "chain_seq", "event_hash",
            "evidence_class", "runtime_class", "side_effect", "replay_allowed",
            "untrusted_content",
        )) {
            assertEquals("$key must appear once", 1, countKey(bridged, key))
            assertTrue("$key must have a value", SkillAuditBridge.hasValue(bridged, key))
        }
        assertTrue(bridged.contains("\"event_hash\":\"${block.hash}\""))
        assertTrue(bridged.contains("\"chain_seq\":${block.seq}"))
        assertTrue(bridged.contains("\"untrusted_content\":true"))
    }

    @Test
    fun `a null valued correlation key counts as missing`() {
        val withNull = "{\"event\":\"skill-x\",\"chain_seq\":null,\"event_hash\":null}"
        assertFalse(SkillAuditBridge.hasValue(withNull, "chain_seq"))
        assertFalse(SkillAuditBridge.hasValue(withNull, "event_hash"))
        assertEquals(1, countKey(withNull, "chain_seq"))
    }

    @Test
    fun `SIMULATED on DEVICE is rejected by the reused invariants`() {
        val block = SkillAuditBridge.buildChain(1).first()
        val bad = SkillAuditBridge.rowFor(
            block, DeviceOutcomePolicy.SideEffect.READ_ONLY).copy(
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        val v = SkillAuditBridge.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test
    fun `unknown and destructive skill rows are never replayable`() {
        val block = SkillAuditBridge.buildChain(1).first()
        val unknown = SkillAuditBridge.rowFor(block, DeviceOutcomePolicy.SideEffect.UNKNOWN)
        val destructive = SkillAuditBridge.rowFor(block, DeviceOutcomePolicy.SideEffect.DESTRUCTIVE)
        assertFalse(unknown.replayAllowed)
        assertFalse(destructive.replayAllowed)
        assertTrue(SkillAuditBridge.invariants(listOf(unknown, destructive)).isEmpty())
    }

    @Test
    fun `the startup line states the zero to six overlap change`() {
        val line = SkillAuditBridge.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"skill-audit-bridge\""))
        assertTrue(line.contains("\"wide_contract_fields\":28"))
        assertTrue(line.contains("\"chain_fields\":6"))
        assertTrue(line.contains("\"skill_overlap_before\":0"))
        assertTrue(line.contains("\"skill_overlap_after\":6"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("reuses-BrowserAuditBridge-chain-and-McpAuditBridge-hasValue-jvm-only"))
        assertTrue(line.length < 900)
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
