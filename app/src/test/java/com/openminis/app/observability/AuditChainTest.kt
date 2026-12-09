package com.openminis.app.observability

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AuditChainTest {

    @Before fun reset() = AuditChain.reset()

    private fun lines(n: Int): List<String> = (1..n).map { i ->
        AuditChain.append(
            traceId = "trace-abc", kind = "tool", tool = "file_read",
            argsHash = "hash$i", outcome = "success", nowEpochMs = 1000L + i,
        ).line
    }

    @Test
    fun `sha256 is fixed width lowercase hex and deterministic`() {
        val h = AuditChain.hash("hello")
        assertEquals(64, h.length)
        assertTrue(h.all { it in '0'..'9' || it in 'a'..'f' })
        assertEquals(h, AuditChain.hash("hello"))
        assertTrue(h != AuditChain.hash("hello!"))
    }

    @Test
    fun `append numbers records and the first prev hash is genesis`() {
        val a = AuditChain.append("t", "tool", "file_read", nowEpochMs = 7L)
        val b = AuditChain.append("t", "tool", "file_write", nowEpochMs = 8L)
        assertEquals(1L, a.seq)
        assertEquals(2L, b.seq)
        assertTrue(a.payload.contains("\"prev_hash\":\"genesis\""))
        assertTrue(b.payload.contains("\"prev_hash\":\"${a.hash}\""))
    }

    @Test
    fun `the line is parseable NDJSON with no plaintext arguments`() {
        val l = AuditChain.append("t", "tool", "file_read", argsHash = "deadbeef").line
        val json = org.json.JSONObject(l)
        assertEquals(1, json.getInt("seq"))
        assertEquals("deadbeef", json.getString("args_hash"))
        assertEquals(64, json.getString("hash").length)
        assertFalse(l.contains("\n"))
    }

    @Test
    fun `a clean chain verifies`() {
        val r = AuditChain.verify(lines(6))
        assertTrue(r.ok)
        assertEquals(6, r.verifiedCount)
        assertEquals(-1, r.firstBrokenIndex)
        assertEquals("chain-intact", r.reason)
    }

    @Test
    fun `an empty chain is trivially intact`() {
        val r = AuditChain.verify(emptyList())
        assertTrue(r.ok)
        assertEquals(0, r.verifiedCount)
    }

    @Test
    fun `a resumed chain fragment accepts its first prev hash as an external anchor`() {
        val all = lines(5)
        val fragment = all.drop(2) // starts above seq=1, prev_hash != genesis
        val r = AuditChain.verify(fragment)
        assertTrue(r.ok)
        assertEquals(3, r.verifiedCount)
    }

    @Test
    fun `editing a payload without recomputing the hash breaks the chain`() {
        val ls = lines(3).toMutableList()
        ls[1] = ls[1].replace("\"tool\":\"file_read\"", "\"tool\":\"file_write\"")
        val r = AuditChain.verify(ls)
        assertFalse(r.ok)
        assertEquals("hash-mismatch", r.reason)
        assertEquals(1, r.firstBrokenIndex)
    }

    @Test
    fun `editing a hash field breaks the chain`() {
        val ls = lines(3).toMutableList()
        ls[2] = ls[2].dropLast(3) + "0\"}"
        val r = AuditChain.verify(ls)
        assertFalse(r.ok)
        assertEquals("hash-mismatch", r.reason)
    }

    @Test
    fun `deleting a middle entry is detected`() {
        val ls = lines(4)
        val r = AuditChain.verify(listOf(ls[0], ls[2], ls[3]))
        assertFalse(r.ok)
        assertEquals("prev-hash-mismatch", r.reason)
        assertEquals(1, r.firstBrokenIndex)
    }

    @Test
    fun `inserting a forged entry is detected`() {
        val ls = lines(3)
        val r = AuditChain.verify(listOf(ls[0], ls[0], ls[1], ls[2]))
        assertFalse(r.ok)
        assertEquals("prev-hash-mismatch", r.reason)
    }

    @Test
    fun `reordering entries is detected`() {
        val ls = lines(3)
        val r = AuditChain.verify(listOf(ls[1], ls[0], ls[2]))
        assertFalse(r.ok)
        assertEquals("prev-hash-mismatch", r.reason)
    }

    @Test
    fun `a sequence gap is detected even when the hash is recomputed`() {
        val ls = lines(3).toMutableList()
        val original = ls[1]
        val idx = original.lastIndexOf(",\"hash\":\"")
        val payload = original.substring(0, idx) + "}"
        val forgedPayload = payload.replace("\"seq\":2", "\"seq\":9")
        ls[1] = forgedPayload.dropLast(1) + ",\"hash\":\"" + AuditChain.hash(forgedPayload) + "\"}"
        val r = AuditChain.verify(ls)
        assertFalse(r.ok)
        assertEquals("seq-gap", r.reason)
    }

    @Test
    fun `a naive splice is caught while whole chain rewrite stays a documented limit`() {
        // Hash chaining detects edits/inserts/deletes/reordering, but an
        // operator who can rewrite EVERY line can recompute the whole chain.
        // External anchoring (a pinned Merkle root / signature) is the next
        // control, not something this object claims to provide. What it does
        // guarantee is that a splice into an otherwise intact chain is seen.
        val naive = lines(3).toMutableList()
        naive[2] = naive[0]
        assertFalse(AuditChain.verify(naive).ok)
        assertEquals("prev-hash-mismatch", AuditChain.verify(naive).reason)
    }

    @Test
    fun `resume restores seq and prev hash across a process restart`() {
        val before = lines(3)
        AuditChain.reset()
        assertTrue(AuditChain.needsResume())
        assertTrue(AuditChain.resume(before.last()))
        assertFalse(AuditChain.needsResume())
        val after = AuditChain.append("t", "tool", "file_read", nowEpochMs = 99L).line
        val r = AuditChain.verify(before + after)
        assertTrue(r.ok)
        assertEquals(4, r.verifiedCount)
        assertEquals(4L, AuditChain.stats().nextSeq - 1)
    }

    @Test
    fun `resume with no file starts a fresh chain`() {
        assertTrue(AuditChain.resume(null))
        val l = AuditChain.append("t", "tool", "x").line
        assertTrue(l.contains("\"prev_hash\":\"genesis\""))
    }

    @Test
    fun `an unparseable tail is a recorded failure not a silent genesis`() {
        assertFalse(AuditChain.resume("not a chained line"))
        assertEquals(1, AuditChain.stats().failuresToLog)
    }

    @Test
    fun `heartbeat and failure to log are visible in stats`() {
        AuditChain.resume(null)
        AuditChain.heartbeat()
        AuditChain.noteFailureToLog()
        val s = AuditChain.stats()
        assertEquals(1, s.heartbeats)
        assertEquals(1, s.failuresToLog)
        assertEquals(2L, s.nextSeq)
    }

    @Test
    fun `the summary line is parseable NDJSON`() {
        AuditChain.resume(null)
        AuditChain.append("t", "guard", "x")
        val json = org.json.JSONObject(AuditChain.line())
        assertEquals("audit-chain", json.getString("event"))
        assertEquals(2, json.getInt("next_seq"))
        assertEquals(false, json.getBoolean("needs_resume"))
    }

    @Test
    fun `reset clears every piece of chain state`() {
        lines(3)
        AuditChain.noteFailureToLog()
        AuditChain.reset()
        val s = AuditChain.stats()
        assertEquals(1L, s.nextSeq)
        assertEquals(AuditChain.GENESIS, s.lastHash)
        assertEquals(0, s.failuresToLog)
        assertTrue(s.needsResume)
    }

    @Test
    fun `the chain is wired into the event sink without replacing events jsonl`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("AuditChain.append("))
        assertTrue(vm.contains("AuditChain.resume("))
        assertTrue(vm.contains("AuditChain.needsResume()"))
        assertTrue(vm.contains("AuditChain.FILE_NAME"))
        assertTrue(vm.contains("\"events.jsonl\""))
    }

    @Test
    fun `the pure object exposes canonical verify and resume as source contracts`() {
        val s = ProductionSources.read("observability/AuditChain.kt")
        for (marker in listOf("fun canonical(", "fun verify(", "fun resume(", "fun heartbeat(", "GENESIS")) {
            assertTrue("AuditChain missing $marker", s.contains(marker))
        }
        assertFalse("AuditChain must stay pure JVM", s.contains("import android"))
    }
}
