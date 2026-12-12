package com.openminis.app.web

import com.openminis.app.sandbox.RuntimeEvidenceLedger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserAuditBridgeTest {

    @Test
    fun `chain blocks can be recomputed from prev hash and payload`() {
        val blocks = BrowserAuditBridge.buildChain(50)
        var prev = "genesis"
        for (b in blocks) {
            assertEquals(prev, b.prevHash)
            assertEquals(
                BrowserAuditBridge.hash("$prev|${b.eventId}|${b.seq}|${b.sessionId}"),
                b.hash,
            )
            prev = b.hash
        }
        assertEquals(blocks.size, blocks.distinctBy { it.hash }.size)
    }

    @Test
    fun `the startup back reference report is clean`() {
        val r = BrowserAuditBridge.backref(rows = BrowserAuditBridge.STARTUP_ROWS)
        assertEquals(BrowserAuditBridge.STARTUP_ROWS, r.rows)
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
        val r = BrowserAuditBridge.backref(rows = BrowserAuditBridge.FULL_SUITE_ROWS)
        assertEquals(BrowserAuditBridge.FULL_SUITE_ROWS, r.rows)
        assertEquals(r.rows, r.backrefUnique)
        assertEquals(1.0, r.backrefUniqueRate, 0.0)
        assertTrue(r.bidirectionalUnique)
        assertEquals(0, r.missingFields)
        assertTrue(r.clean)
    }

    @Test
    fun `dropping chain seq collapses the back reference`() {
        val r = BrowserAuditBridge.backref(rows = 200, mutation = true)
        assertEquals(0, r.backrefUnique)
        assertTrue(r.missingFields > 0)
        assertFalse(r.bidirectionalUnique)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `a null valued correlation key counts as missing`() {
        val block = BrowserAuditBridge.buildChain(1).first()
        val bare = WebFetchAuditLine.build(host = "example.com", status = 200)
        val row = BrowserAuditBridge.rowFromAuditLine(bare, block)
        assertEquals(5, row.missingFields.size)
        assertTrue(row.missingFields.contains("chain_seq"))
        assertEquals(null, row.chainSeq)
    }

    @Test
    fun `a populated web fetch line can name exactly one chain block`() {
        val block = BrowserAuditBridge.buildChain(1).first()
        val line = WebFetchAuditLine.build(
            host = "example.com", status = 200,
            traceId = "tr-1", spanId = "sp-1", sessionId = block.sessionId,
            chainSeq = block.seq, eventHash = block.hash,
            evidenceClass = "SIMULATED", runtimeClass = "JVM",
            sideEffect = "READ_ONLY", replayAllowed = true,
        )
        val row = BrowserAuditBridge.rowFromAuditLine(line, block)
        assertTrue("missing: ${row.missingFields}", row.missingFields.isEmpty())
        assertEquals(block.seq, row.chainSeq)
        assertEquals(block.hash, row.eventHash)
        assertTrue(line.contains("\"evidence_class\":\"SIMULATED\""))
        assertTrue(line.contains("\"runtime_class\":\"JVM\""))
    }

    @Test
    fun `SIMULATED on DEVICE is detected`() {
        val b = BrowserAuditBridge.buildChain(1).first()
        val bad = BrowserAuditBridge.rowFor(b).copy(
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.SIMULATED,
            runtimeClass = RuntimeEvidenceLedger.RuntimeClass.DEVICE,
            deviceFingerprint = "fp",
        )
        assertTrue(BrowserAuditBridge.invariants(listOf(bad))
            .any { it.startsWith("SIMULATED_ON_DEVICE") })
    }

    @Test
    fun `MEASURED without a fingerprint is detected`() {
        val b = BrowserAuditBridge.buildChain(1).first()
        val bad = BrowserAuditBridge.rowFor(b).copy(
            evidenceClass = RuntimeEvidenceLedger.EvidenceClass.MEASURED,
        )
        val v = BrowserAuditBridge.invariants(listOf(bad))
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_FINGERPRINT") })
        assertTrue(v.any { it.startsWith("MEASURED_WITHOUT_CHAIN_SEQ") }.not())
    }

    @Test
    fun `UNKNOWN and DESTRUCTIVE side effects are never replayable`() {
        val b = BrowserAuditBridge.buildChain(1).first()
        val unknown = BrowserAuditBridge.rowFor(b).copy(
            sideEffect = BrowserAuditBridge.SideEffect.UNKNOWN,
            replayAllowed = true,
        )
        val destructive = BrowserAuditBridge.rowFor(b).copy(
            sideEffect = BrowserAuditBridge.SideEffect.DESTRUCTIVE,
            replayAllowed = true,
        )
        val v = BrowserAuditBridge.invariants(listOf(unknown, destructive))
        assertTrue(v.any { it.startsWith("UNKNOWN_REPLAY_ALLOWED") })
        assertTrue(v.any { it.startsWith("DESTRUCTIVE_REPLAY_ALLOWED") })
    }

    @Test
    fun `a clean READ_ONLY row has no invariant violations`() {
        val b = BrowserAuditBridge.buildChain(1).first()
        val row = BrowserAuditBridge.rowFor(b)
        assertFalse(row.replayAllowed.not())
        assertTrue(BrowserAuditBridge.invariants(listOf(row)).isEmpty())
    }

    @Test
    fun `the wide event projection is internally consistent`() {
        val p = BrowserAuditBridge.projection()
        assertEquals(
            BrowserAuditBridge.WIDE_CONTRACT_FIELDS,
            BrowserAuditBridge.CHAIN_FIELDS + BrowserAuditBridge.WIDE_ONLY_FIELDS.size,
        )
        assertEquals(6, BrowserAuditBridge.INTERSECTION_FIELDS)
        assertEquals(0, BrowserAuditBridge.WEB_FETCH_OVERLAP_BEFORE)
        assertEquals(6, BrowserAuditBridge.WEB_FETCH_OVERLAP_AFTER)
        assertTrue(p.contains("\"web_fetch_overlap_before\":0"))
        assertTrue(p.contains("\"web_fetch_overlap_after\":6"))
    }

    @Test
    fun `the startup line reports back reference and evidence reuse`() {
        val line = BrowserAuditBridge.line(rows = 200)
        assertTrue(line.startsWith("{\"event\":\"web-audit-bridge\""))
        assertTrue(line.contains("\"startup_probe_rows\":200"))
        assertTrue(line.contains("\"full_suite_rows\":1000"))
        assertTrue(line.contains("\"backref_unique_rate\":1.000"))
        assertTrue(line.contains("\"missing_fields\":0"))
        assertTrue(line.contains("\"invariant_violations\":0"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("reuses-RuntimeEvidenceLedger-enums-jvm-only"))
        assertTrue(line.length < 800)
    }
}
