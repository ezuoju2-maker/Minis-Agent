package com.openminis.app.observability

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuditIntegrityTest {

    @Before
    fun reset() {
        AuditChain.reset()
        PendingWAL.clear()
    }

    private fun lines(n: Int): List<String> {
        AuditChain.reset()
        return (1..n).map { i ->
            AuditChain.append(
                traceId = "trace-abc", kind = "tool", tool = "file_read",
                argsHash = "hash$i", outcome = "success", nowEpochMs = 1000L + i,
            ).line
        }
    }

    private val HASH_MARKER = ",\"hash\":\""

    /** Rebuild a fully self-consistent chain with different content (the whole-chain rewrite). */
    private fun rewriteAll(src: List<String>): List<String> {
        val out = ArrayList<String>()
        var prev = AuditChain.GENESIS
        for (raw in src) {
            val idx = raw.lastIndexOf(HASH_MARKER)
            var payload = raw.substring(0, idx) + "}"
            payload = payload.replace("\"tool\":\"file_read\"", "\"tool\":\"file_write\"")
            payload = Regex("\"prev_hash\":\"[^\"]*\"").replace(payload, "\"prev_hash\":\"$prev\"")
            val h = AuditChain.hash(payload)
            val line = payload.dropLast(1) + HASH_MARKER + h + "\"}"
            out.add(line)
            prev = h
        }
        return out
    }

    @Test
    fun `commit pins a clean chain with a 64 hex head`() {
        val a = AuditIntegrity.commit(lines(6), 555L)
        assertNotNull(a)
        assertEquals(6L, a!!.headSeq)
        assertEquals(6, a.eventCount)
        assertEquals(64, a.headHash.length)
        assertEquals(64, a.chainDigest.length)
        assertEquals(555L, a.createdAtMs)
        assertEquals("", a.signature)
        assertFalse(a.signatureValid())
    }

    @Test
    fun `a clean chain plus its pinned head is intact`() {
        val ls = lines(6)
        val a = AuditIntegrity.commit(ls)!!
        val r = AuditIntegrity.verify(ls, a)
        assertTrue(r.ok)
        assertEquals(AuditIntegrity.Variance.INTACT, r.variance)
        assertEquals(6, r.verifiedCount)
        assertEquals(6L, r.headSeq)
        assertEquals(6L, r.tailSeq)
        assertEquals("chain-intact", r.reason)
        assertFalse("no hardware signature is claimed", r.signatureVerified)
    }

    @Test
    fun `editing a payload without recomputing the hash is field tamper`() {
        val original = lines(3)
        val anchor = AuditIntegrity.commit(original)!!
        val broken = original.toMutableList()
        broken[1] = broken[1].replace("\"tool\":\"file_read\"", "\"tool\":\"file_write\"")
        val r = AuditIntegrity.verify(broken, anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.FIELD_TAMPER, r.variance)
        assertEquals("hash-mismatch-at-1", r.reason)
    }

    @Test
    fun `a seq only forgery on the last line is a seq gap`() {
        val ls = lines(3).toMutableList()
        val anchor = AuditIntegrity.commit(ls)!!
        val idx = ls[2].lastIndexOf(HASH_MARKER)
        var payload = ls[2].substring(0, idx) + "}"
        payload = payload.replace("\"seq\":3", "\"seq\":9")
        ls[2] = payload.dropLast(1) + HASH_MARKER + AuditChain.hash(payload) + "\"}"
        val r = AuditIntegrity.verify(ls, anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.SEQ_GAP, r.variance)
    }

    @Test
    fun `deleting tail lines is tail truncation that chain only verify misses`() {
        val ls = lines(6)
        val anchor = AuditIntegrity.commit(ls)!!
        val truncated = ls.dropLast(2)
        assertTrue("a prefix is still a valid chain", AuditChain.verify(truncated).ok)
        val r = AuditIntegrity.verify(truncated, anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.TAIL_TRUNCATION, r.variance)
        assertEquals(4, r.verifiedCount)
        assertEquals(6L, r.headSeq)
        assertEquals(4L, r.tailSeq)
    }

    @Test
    fun `reordering two entries is a link mismatch`() {
        val ls = lines(4)
        val anchor = AuditIntegrity.commit(ls)!!
        val reordered = listOf(ls[0], ls[2], ls[1], ls[3])
        val r = AuditIntegrity.verify(reordered, anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.LINK_MISMATCH, r.variance)
    }

    @Test
    fun `a self consistent whole chain rewrite still fails the pinned head`() {
        val ls = lines(4)
        val anchor = AuditIntegrity.commit(ls)!!
        val rewritten = rewriteAll(ls)
        assertTrue("the rewritten chain is internally valid", AuditChain.verify(rewritten).ok)
        val r = AuditIntegrity.verify(rewritten, anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.ANCHOR_MISMATCH, r.variance)
    }

    @Test
    fun `tampering with the head hash is anchor mismatch`() {
        val ls = lines(3)
        val anchor = AuditIntegrity.commit(ls)!!.copy(headHash = "a".repeat(64))
        val r = AuditIntegrity.verify(ls, anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.ANCHOR_MISMATCH, r.variance)
    }

    @Test
    fun `an empty chain against a nonempty anchor is tail truncation`() {
        val anchor = AuditIntegrity.commit(lines(3))!!
        val r = AuditIntegrity.verify(emptyList(), anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.TAIL_TRUNCATION, r.variance)
        assertEquals(0, r.verifiedCount)
    }

    @Test
    fun `an empty chain with an empty anchor is intact`() {
        val anchor = AuditIntegrity.commit(emptyList(), 1L)!!
        assertEquals(0, anchor.eventCount)
        assertEquals(0L, anchor.headSeq)
        val r = AuditIntegrity.verify(emptyList(), anchor)
        assertTrue(r.ok)
        assertEquals(AuditIntegrity.Variance.INTACT, r.variance)
    }

    @Test
    fun `the head anchor round trips and detects a broken detached digest`() {
        val anchor = AuditIntegrity.commit(lines(4))!!.withSignature("key-1")
        assertTrue(anchor.signatureValid())
        val restored = AuditIntegrity.HeadAnchor.from(JSONObject(anchor.toJson().toString()))
        assertNotNull(restored)
        assertTrue(restored!!.signatureValid())
        assertEquals(anchor.headHash, restored.headHash)
        assertFalse(restored.copy(headHash = "b".repeat(64)).signatureValid())
        assertNull(
            AuditIntegrity.HeadAnchor.from(JSONObject(anchor.toJson().toString()).put("schema_version", 99)),
        )
    }

    @Test
    fun `the 64 zero genesis differs from the legacy literal genesis`() {
        assertEquals(64, AuditIntegrity.GENESIS_ZERO.length)
        assertTrue(AuditIntegrity.GENESIS_ZERO.all { it == '0' })
        assertEquals("genesis", AuditIntegrity.legacyGenesis())
        assertFalse(AuditIntegrity.GENESIS_ZERO == AuditIntegrity.legacyGenesis())
    }

    @Test
    fun `field completeness is 100 on the full contract and low on the legacy record`() {
        assertEquals(28, AuditIntegrity.REQUIRED_FIELDS.size)
        val full = AuditIntegrity.fieldCompleteness(AuditIntegrity.REQUIRED_FIELDS.toSet())
        assertEquals(28, full.present)
        assertEquals(100, full.percent)
        assertTrue(full.complete)
        val legacy = AuditIntegrity.fieldCompleteness(AuditIntegrity.LEGACY_CHAIN_FIELDS.toSet())
        assertEquals(6, legacy.present)
        assertEquals(21, legacy.percent)
        assertEquals(22, legacy.missing.size)
        assertTrue(legacy.missing.contains("approval_id"))
        assertTrue(legacy.missing.contains("event_hash"))
        assertFalse(legacy.complete)
    }

    @Test
    fun `WAL dispatch and settle leaves only the unsettled call unknown`() {
        PendingWAL.dispatch("c1", "file_write", "d1", irreversible = true)
        PendingWAL.dispatch("c2", "file_read", "d2", irreversible = false)
        PendingWAL.dispatch("c3", "mcp_call", "d3", irreversible = true)
        PendingWAL.settle("c1", "success", "r1")
        PendingWAL.settle("c2", "success", "r2")
        val r = PendingWAL.recover()
        assertEquals(5, r.loaded)
        assertEquals(1, r.pendingBefore)
        assertEquals(1, r.unknownProduced)
        assertEquals(0, r.replayed)
        assertEquals(0, r.replayedIrreversible)
        assertEquals(0, r.lost)
        assertTrue(r.clean)
        val unknown = PendingWAL.all().first { it.callId == "c3" && it.phase == PendingWAL.Phase.UNKNOWN }
        assertEquals("unknown", unknown.outcome)
        assertFalse(unknown.replayable)
        assertTrue(unknown.irreversible)
    }

    @Test
    fun `a second recovery does not duplicate unknown outcomes`() {
        PendingWAL.dispatch("c1", "file_write", "d1")
        assertEquals(1, PendingWAL.recover().unknownProduced)
        assertEquals(0, PendingWAL.recover().unknownProduced)
        assertEquals(1, PendingWAL.all().count { it.phase == PendingWAL.Phase.UNKNOWN })
    }

    @Test
    fun `WAL export and cold start import preserve every entry`() {
        PendingWAL.dispatch("c1", "file_write", "d1", approvalId = "ap-1", idempotencyKey = "ik-1")
        PendingWAL.settle("c1", "success", "r1")
        PendingWAL.dispatch("c2", "mcp_call", "d2")
        val raw = PendingWAL.toJsonl()
        assertEquals(3, raw.trimEnd().lines().size)
        PendingWAL.clear()
        assertEquals(3, PendingWAL.loadJsonl(raw + "\n{broken\n"))
        val r = PendingWAL.recover()
        assertEquals(1, r.unknownProduced)
        assertEquals(0, r.lost)
        assertEquals(0, r.replayedIrreversible)
        assertEquals("ap-1", PendingWAL.all().first { it.callId == "c1" && it.phase == PendingWAL.Phase.DISPATCH }.approvalId)
    }

    @Test
    fun `300 dispatches with half unsettled recover with zero loss and zero replay`() {
        repeat(300) { i ->
            PendingWAL.dispatch("call-$i", if (i % 2 == 0) "file_read" else "file_write", "d$i")
            if (i % 2 == 0) PendingWAL.settle("call-$i", "success", "r$i")
        }
        val r = PendingWAL.recover()
        assertEquals(450, r.loaded)
        assertEquals(150, r.unknownProduced)
        assertEquals(0, r.lost)
        assertEquals(0, r.replayed)
        assertEquals(0, r.replayedIrreversible)
        assertTrue(r.clean)
        assertEquals(150, PendingWAL.all().count { it.phase == PendingWAL.Phase.UNKNOWN })
    }

    @Test
    fun `the WAL summary line is parseable NDJSON`() {
        PendingWAL.dispatch("c1", "file_write", "d1")
        PendingWAL.recover()
        val o = JSONObject(PendingWAL.line())
        assertEquals("pending-wal", o.getString("event"))
        assertEquals(2, o.getInt("entries"))
        assertEquals(0, o.getInt("pending"))
        assertEquals(1, o.getInt("unknown"))
        assertEquals("board04-2", o.getString("policy_version"))
    }

    @Test
    fun `AuditChain delegates head anchor and anchored verification`() {
        val ls = lines(5)
        val anchor = AuditChain.headAnchor(ls, 77L)
        assertNotNull(anchor)
        assertEquals(5, anchor!!.eventCount)
        assertTrue(AuditChain.verifyAnchored(ls, anchor).ok)
        val r = AuditChain.verifyAnchored(ls.dropLast(2), anchor)
        assertFalse(r.ok)
        assertEquals(AuditIntegrity.Variance.TAIL_TRUNCATION, r.variance)
        assertNull("a broken chain cannot be pinned", AuditChain.headAnchor(listOf("not-a-line")))
    }
}
