package com.openminis.app.data.context

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactionLedgerTest {

    private fun anchor(
        sha: String = "a".repeat(64),
        value: String = "/var/minis/offloads/tools/shell_abc.txt",
    ) = CompactionAnchor(
        kind = CompactionAnchorKind.ARTIFACT,
        value = value,
        byteStart = 0,
        byteEnd = 4096,
        sha256 = sha,
        mime = "text/plain",
        tokenEstimate = 1200,
    )

    private fun event(
        pre: Int = 30_000,
        post: Int = 9_000,
        status: CompactionStatus = CompactionStatus.COMMITTED,
    ) = CompactionEvent(
        runId = "run-1",
        seq = 7,
        preTokens = pre,
        postTokens = post,
        trigger = CompactionTrigger.AUTO,
        strategy = CompactionStrategy.STACKED,
        status = status,
        durationMs = 1234L,
        rawEventRef = "events/run-1/7.jsonl",
        summarySha256 = "b".repeat(64),
        anchors = listOf(anchor()),
        failedAttempts = listOf("cmd=missing-bin exit=127", "cmd=denied exit=13"),
        note = "test",
        createdAtMs = 1000L,
    )

    @Test
    fun `event json round trip keeps every boundary field`() {
        val restored = CompactionEvent.from(JSONObject(event().toJson().toString()))
        assertNotNull(restored)
        assertEquals("run-1", restored!!.runId)
        assertEquals(7, restored.seq)
        assertEquals(30_000, restored.preTokens)
        assertEquals(9_000, restored.postTokens)
        assertEquals(CompactionTrigger.AUTO, restored.trigger)
        assertEquals(CompactionStrategy.STACKED, restored.strategy)
        assertEquals(CompactionStatus.COMMITTED, restored.status)
        assertEquals(1234L, restored.durationMs)
        assertEquals("events/run-1/7.jsonl", restored.rawEventRef)
        assertEquals(1, restored.anchors.size)
        assertEquals(4096, restored.anchors[0].byteEnd)
        assertEquals(2, restored.failedAttempts.size)
    }

    @Test
    fun `unknown schema version is refused`() {
        val json = JSONObject(event().toJson().toString()).put("schema_version", 99)
        assertNull(CompactionEvent.from(json))
    }

    @Test
    fun `token account and shrink band match AC-01`() {
        val e = event()
        assertEquals(21_000, e.savedTokens)
        assertEquals(0.70, e.shrinkRatio, 0.0001)
        assertTrue(e.inExpectedBand)
        assertTrue(e.effective)
        assertFalse(event(pre = 30_000, post = 28_500).inExpectedBand)
        assertFalse(event(pre = 30_000, post = 1_500).inExpectedBand)
    }

    private fun expectIllegalArgument(block: () -> Unit) {
        try {
            block()
            org.junit.Assert.fail("expected IllegalArgumentException")
        } catch (_: IllegalArgumentException) {
            return
        }
    }

    @Test
    fun `anchor rejects a short checksum and inverted byte range`() {
        expectIllegalArgument { anchor(sha = "abc") }
        expectIllegalArgument {
            CompactionAnchor(
                kind = CompactionAnchorKind.PATH,
                value = "/x",
                byteStart = 100,
                byteEnd = 10,
            )
        }
    }

    @Test
    fun `anchor json refuses a malformed checksum on import`() {
        val bad = anchor().toJson().put("sha256", "xyz")
        assertNull(CompactionAnchor.from(bad))
    }

    @Test
    fun `copy on write only commits a started boundary`() {
        val l = CompactionLedger()
        val begun = l.begin("run-1", 30_000, CompactionTrigger.POLICY, CompactionStrategy.TRC, "events/run-1/1.jsonl", 1000L)
        assertEquals(CompactionStatus.STARTED, begun.status)
        assertEquals(1, l.pending().size)
        assertEquals(0, l.committed().size)

        val done = l.commit(begun.seq, 9_000, anchors = listOf(anchor()), nowMs = 2500L)
        assertNotNull(done)
        assertEquals(CompactionStatus.COMMITTED, done!!.status)
        assertEquals(1500L, done.durationMs)
        assertEquals(0, l.pending().size)
        assertEquals(1, l.committed().size)
        assertNull("a boundary cannot be committed twice", l.commit(begun.seq, 8_000))
    }

    @Test
    fun `abort keeps the original token count and never frees the old history`() {
        val l = CompactionLedger()
        val begun = l.begin("run-1", 30_000, CompactionTrigger.AUTO, CompactionStrategy.SUMMARIZE, "events/run-1/1.jsonl", 1000L)
        val aborted = l.abort(begun.seq, "summary-call-failed", 1400L)
        assertNotNull(aborted)
        assertEquals(CompactionStatus.ABORTED, aborted!!.status)
        assertEquals(aborted.preTokens, aborted.postTokens)
        assertEquals(0, aborted.savedTokens)
        assertFalse(aborted.effective)
        assertEquals(0, l.committed().size)
    }

    @Test
    fun `cold start rolls leftover started boundaries back to aborted`() {
        val l = CompactionLedger()
        val committed = l.begin("run-1", 20_000, CompactionTrigger.AUTO, CompactionStrategy.TRC, "ref-1", 1000L)
        l.commit(committed.seq, 8_000, nowMs = 1100L)
        l.begin("run-1", 20_000, CompactionTrigger.PRESSURE, CompactionStrategy.STACKED, "ref-2", 2000L)
        assertEquals(1, l.pending().size)

        assertEquals(1, l.recover())
        assertEquals(0, l.pending().size)
        assertEquals(1, l.committed().size)
        assertEquals(1, l.all().count { it.status == CompactionStatus.ABORTED })
        assertEquals(CompactionStatus.COMMITTED, l.committed()[0].status)
    }

    @Test
    fun `reopen summary carries anchors and failure evidence`() {
        val l = CompactionLedger()
        val begun = l.begin("run-1", 30_000, CompactionTrigger.AUTO, CompactionStrategy.STACKED, "ref-1", 1000L)
        l.commit(
            begun.seq,
            9_000,
            anchors = listOf(anchor(), CompactionAnchor(CompactionAnchorKind.URL, "https://example.test/spec")),
            failedAttempts = listOf("cmd=missing-bin exit=127"),
            nowMs = 1100L,
        )
        val text = l.reopenSummary()
        assertTrue(text.contains("tokens 30000 -> 9000"))
        assertTrue(text.contains("/var/minis/offloads/tools/shell_abc.txt"))
        assertTrue(text.contains("sha256=" + "a".repeat(64)))
        assertTrue(text.contains("https://example.test/spec"))
        assertTrue(text.contains("cmd=missing-bin exit=127"))
        assertTrue(text.contains("raw_event_ref: ref-1"))
    }

    @Test
    fun `jsonl export replays with broken lines skipped`() {
        val l = CompactionLedger()
        val a = l.begin("run-1", 30_000, CompactionTrigger.AUTO, CompactionStrategy.TRC, "ref-1", 1000L)
        l.commit(a.seq, 9_000, anchors = listOf(anchor()), nowMs = 1100L)
        l.begin("run-1", 28_000, CompactionTrigger.PRESSURE, CompactionStrategy.STACKED, "ref-2", 2000L)
        val lines = l.toJsonl()

        val restored = CompactionLedger()
        assertEquals(2, restored.loadJsonl(lines + "\n{broken\n\n"))
        assertEquals(1, restored.committed().size)
        assertEquals(9_000, restored.committed()[0].postTokens)
        assertEquals(1, restored.pending().size)
        assertEquals(0, restored.loadJsonl("\n \n"))
        assertEquals(2, restored.size())
    }

    @Test
    fun `jsonl import is capped to maxEvents keeping the newest`() {
        val l = CompactionLedger()
        repeat(5) { i ->
            l.begin("run-1", 10_000, CompactionTrigger.AUTO, CompactionStrategy.TRC, "ref-$i", i.toLong())
        }
        val restored = CompactionLedger(maxEvents = 3)
        assertEquals(3, restored.loadJsonl(l.toJsonl()))
        assertEquals(listOf(3, 4, 5), restored.all().map { it.seq })
        assertEquals(6, restored.begin("run-2", 1_000, CompactionTrigger.MANUAL, CompactionStrategy.TRC, "ref-6").seq)
    }

    @Test
    fun `account sums only committed savings`() {
        val l = CompactionLedger()
        val a = l.begin("run-1", 30_000, CompactionTrigger.AUTO, CompactionStrategy.TRC, "ref-1", 1000L)
        l.commit(a.seq, 9_000, nowMs = 1100L)
        val b = l.begin("run-1", 20_000, CompactionTrigger.AUTO, CompactionStrategy.TRC, "ref-2", 2000L)
        l.abort(b.seq, "failed", 2100L)
        val acc = l.account()
        assertEquals(2, acc.events)
        assertEquals(1, acc.committed)
        assertEquals(1, acc.aborted)
        assertEquals(0, acc.started)
        assertEquals(30_000L, acc.preTokens)
        assertEquals(9_000L, acc.postTokens)
        assertEquals(21_000L, acc.savedTokens)
    }

    @Test
    fun `the real compaction guard writes a receipt on every decision`() {
        CompactionReceipts.ledger.clear()
        assertNull(CompactionGuard.rejectionReason(2_000, 30_000))
        assertTrue(CompactionGuard.rejectionReason(30_000, 30_000) != null)
        val events = CompactionReceipts.ledger.all()
        assertEquals(2, events.size)
        assertEquals(CompactionStatus.COMMITTED, events[0].status)
        assertEquals(30_000, events[0].preTokens)
        assertEquals(2_000, events[0].postTokens)
        assertEquals(CompactionTrigger.GUARD, events[0].trigger)
        assertTrue(events[0].rawEventRef.startsWith("guard:"))
        assertEquals(CompactionStatus.ABORTED, events[1].status)
        assertEquals(events[1].preTokens, events[1].postTokens)
    }

    @Test
    fun `judgeWithReceipt records the summary digest`() {
        CompactionReceipts.ledger.clear()
        assertTrue(CompactionGuard.judgeWithReceipt(2_000, 30_000, "summary body") is CompactionGuard.Verdict.Accept)
        val e = CompactionReceipts.ledger.all().last()
        assertEquals(CompactionLedger.sha256("summary body"), e.summarySha256)
        assertEquals(64, e.summarySha256.length)
    }
}
