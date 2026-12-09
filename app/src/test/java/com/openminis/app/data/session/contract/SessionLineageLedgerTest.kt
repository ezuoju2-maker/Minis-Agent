package com.openminis.app.data.session.contract

import com.openminis.app.ProductionSources
import com.openminis.app.data.session.contract.SessionLineageLedger.AppendResult
import com.openminis.app.data.session.contract.SessionLineageLedger.EventKind
import com.openminis.app.data.session.contract.SessionLineageLedger.ForkResult
import com.openminis.app.data.session.contract.SessionLineageLedger.Reconstruction
import com.openminis.app.data.session.contract.SessionLineageLedger.SessionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SessionLineageLedgerTest {

    private val L = SessionLineageLedger

    @Before fun reset() = L.reset()

    private fun ev(seq: Long, kind: EventKind = EventKind.USER_MESSAGE, fp: String = "f$seq") =
        SessionEvent(seq, kind, "ref$seq", fp)

    private fun seed(session: String = "s", n: Int = 3): List<SessionEvent> {
        val out = ArrayList<SessionEvent>(n)
        for (i in 1..n) {
            val e = ev(i.toLong())
            assertEquals(AppendResult.OK, L.append(session, e).result)
            out.add(e)
        }
        return out
    }

    // ---- append monotonic sequence ------------------------------------------

    @Test fun `first event starts at seq one`() {
        val v = L.append("s", ev(1))
        assertEquals(AppendResult.OK, v.result)
        assertTrue(v.accepted)
        assertEquals(1L, v.seq)
        assertEquals(1L, v.expectedSeq)
        assertEquals(1, v.totalEvents)
    }

    @Test fun `sequential appends stay accepted`() {
        seed("s", 5)
        assertEquals(5, L.events("s").size)
        assertEquals(5L, L.events("s").last().seq)
    }

    @Test fun `a duplicate seq is rejected`() {
        seed("s", 2)
        val v = L.append("s", ev(2, fp = "other"))
        assertEquals(AppendResult.DUPLICATE_SEQ, v.result)
        assertFalse(v.accepted)
        assertEquals(2, L.events("s").size)
    }

    @Test fun `a seq gap is rejected`() {
        seed("s", 2)
        val v = L.append("s", ev(9))
        assertEquals(AppendResult.SEQ_GAP, v.result)
        assertEquals(3L, v.expectedSeq)
        assertFalse(v.accepted)
    }

    @Test fun `a rejected append does not advance the log`() {
        seed("s", 2)
        L.append("s", ev(9))
        assertEquals(AppendResult.OK, L.append("s", ev(3)).result)
        assertEquals(3L, L.events("s").last().seq)
    }

    @Test fun `sessions are independent`() {
        seed("a", 2); seed("b", 4)
        assertEquals(2, L.events("a").size)
        assertEquals(4, L.events("b").size)
        assertEquals(2, L.size())
    }

    @Test fun `session keys are trimmed and case insensitive`() {
        seed("  Session-A ", 2)
        assertEquals(2, L.events("session-a").size)
        assertEquals(1, L.size())
    }

    @Test fun `reset clears every log`() {
        seed("s", 3)
        L.reset()
        assertEquals(0, L.size())
        assertTrue(L.events("s").isEmpty())
    }

    // ---- projection replay ---------------------------------------------------

    @Test fun `replay derives messages in seq order`() {
        seed("s", 3)
        val p = L.replay("s")
        assertEquals(listOf("f1", "f2", "f3"), p.messages)
        assertTrue(p.clean)
        assertEquals(3L, p.lastSeq)
    }

    @Test fun `log only events never enter the projection`() {
        L.append("s", ev(1, EventKind.TURN_START, "ts"))
        L.append("s", ev(2, EventKind.USER_MESSAGE, "u1"))
        L.append("s", ev(3, EventKind.TITLE, "title"))
        L.append("s", ev(4, EventKind.CHECKPOINT, "ck"))
        L.append("s", ev(5, EventKind.TURN_END, "te"))
        val p = L.replay("s")
        assertEquals(listOf("u1"), p.messages)
        assertEquals(4, p.logOnlyEvents)
    }

    @Test fun `title and checkpoint kinds are log only`() {
        assertFalse(ev(1, EventKind.TITLE).modelVisible)
        assertFalse(ev(1, EventKind.CHECKPOINT).modelVisible)
        assertFalse(ev(1, EventKind.TURN_START).modelVisible)
        assertTrue(ev(1, EventKind.ASSISTANT_MESSAGE).modelVisible)
        assertTrue(ev(1, EventKind.TOOL_CALL).modelVisible)
        assertTrue(ev(1, EventKind.COMPACTION).modelVisible)
    }

    @Test fun `replay reports a gap in an external list`() {
        val p = L.replay("s", listOf(ev(1), ev(2), ev(5)))
        assertEquals(2, p.gaps)
        assertFalse(p.clean)
        assertEquals(5L, p.lastSeq)
    }

    @Test fun `replay reports duplicate seq`() {
        val p = L.replay("s", listOf(ev(1), ev(1), ev(2)))
        assertEquals(1, p.duplicates)
        assertEquals(2, p.size)
        assertFalse(p.clean)
    }

    @Test fun `replay reports out of order events`() {
        val p = L.replay("s", listOf(ev(2), ev(1), ev(3)))
        assertEquals(1, p.outOfOrder)
        assertEquals(listOf("f1", "f2", "f3"), p.messages)
    }

    @Test fun `replay of an empty log is empty and clean`() {
        val p = L.replay("s")
        assertEquals(0, p.size)
        assertTrue(p.clean)
        assertEquals(0L, p.lastSeq)
    }

    @Test fun `deriveMessages matches replay messages`() {
        seed("s", 4)
        assertEquals(L.replay("s").messages, L.deriveMessages("s"))
    }

    // ---- request reconstruction invariant ------------------------------------

    @Test fun `identical derived and actual lists match`() {
        val v = L.reconstructionCheck("s", listOf("a", "b"), listOf("a", "b"))
        assertEquals(Reconstruction.MATCH, v.result)
        assertFalse(v.desynced)
        assertEquals(-1, v.firstDiffIndex)
        assertEquals("log-reconstruction-match", v.reason)
    }

    @Test fun `a changed element is a desync at the first difference`() {
        val v = L.reconstructionCheck("s", listOf("a", "b", "c"), listOf("a", "x", "c"))
        assertEquals(Reconstruction.DESYNC, v.result)
        assertTrue(v.desynced)
        assertEquals(1, v.firstDiffIndex)
    }

    @Test fun `a missing trailing message is a desync`() {
        val v = L.reconstructionCheck("s", listOf("a", "b"), listOf("a"))
        assertEquals(Reconstruction.DESYNC, v.result)
        assertEquals(1, v.firstDiffIndex)
    }

    @Test fun `an extra actual message is a desync`() {
        val v = L.reconstructionCheck("s", listOf("a"), listOf("a", "b"))
        assertEquals(Reconstruction.DESYNC, v.result)
        assertEquals(1, v.firstDiffIndex)
    }

    @Test fun `two empty lists match`() {
        assertEquals(Reconstruction.MATCH,
            L.reconstructionCheck("s", emptyList(), emptyList()).result)
    }

    @Test fun `a reconstruction line is parseable NDJSON`() {
        val v = L.reconstructionCheck("s", listOf("a"), listOf("b"))
        val j = org.json.JSONObject(L.reconstructionLine(v))
        assertEquals("session-lineage-reconstruction", j.getString("event"))
        assertEquals("desync", j.getString("result"))
        assertEquals(0, j.getInt("first_diff_index"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- prefix fork with lineage --------------------------------------------

    private fun forkEvents(n: Int): List<SessionEvent> = (1..n).map { ev(it.toLong()) }

    @Test fun `a valid boundary produces lineage metadata`() {
        val v = L.fork("src", "child", 2L, forkEvents(4))
        assertEquals(ForkResult.OK, v.result)
        assertTrue(v.accepted)
        assertNotNull(v.lineage)
        assertEquals("src", v.lineage!!.parentSessionId)
        assertEquals("child", v.lineage.childSessionId)
        assertEquals(2L, v.lineage.boundarySeq)
        assertEquals(2, v.lineage.seedLength)
        assertEquals(2, v.lineage.forkedEvents)
    }

    @Test fun `a boundary at the last seq forks the whole log`() {
        val v = L.fork("src", "child", 4L, forkEvents(4))
        assertEquals(4, v.lineage!!.seedLength)
    }

    @Test fun `an empty source is rejected`() {
        val v = L.fork("src", "child", 1L, emptyList())
        assertEquals(ForkResult.EMPTY_SOURCE, v.result)
        assertFalse(v.accepted)
        assertNull(v.lineage)
    }

    @Test fun `a zero boundary is invalid`() {
        assertEquals(ForkResult.INVALID_BOUNDARY,
            L.fork("src", "child", 0L, forkEvents(3)).result)
    }

    @Test fun `a boundary past the last seq is invalid`() {
        assertEquals(ForkResult.INVALID_BOUNDARY,
            L.fork("src", "child", 99L, forkEvents(3)).result)
    }

    @Test fun `a negative boundary is invalid`() {
        assertEquals(ForkResult.INVALID_BOUNDARY,
            L.fork("src", "child", -1L, forkEvents(3)).result)
    }

    @Test fun `an explicit open turn at the boundary is rejected`() {
        val v = L.fork("src", "child", 2L, forkEvents(4), turnOpenAtBoundary = true)
        assertEquals(ForkResult.OPEN_TURN, v.result)
        assertNull(v.lineage)
    }

    @Test fun `an unbalanced turn inside the prefix is rejected`() {
        val events = listOf(
            ev(1, EventKind.TURN_START),
            ev(2, EventKind.USER_MESSAGE),
            ev(3, EventKind.ASSISTANT_MESSAGE),
        )
        assertEquals(ForkResult.OPEN_TURN,
            L.fork("src", "child", 3L, events).result)
    }

    @Test fun `a balanced turn prefix is allowed`() {
        val events = listOf(
            ev(1, EventKind.TURN_START),
            ev(2, EventKind.USER_MESSAGE),
            ev(3, EventKind.TURN_END),
            ev(4, EventKind.USER_MESSAGE),
        )
        val v = L.fork("src", "child", 3L, events)
        assertEquals(ForkResult.OK, v.result)
        assertEquals(3, v.lineage!!.seedLength)
    }

    @Test fun `fork falls back to the in memory log when no list is passed`() {
        seed("src", 3)
        val v = L.fork("src", "child", 2L)
        assertEquals(ForkResult.OK, v.result)
        assertEquals(2, v.lineage!!.seedLength)
    }

    @Test fun `a fork line is parseable NDJSON`() {
        val j = org.json.JSONObject(L.forkLine(L.fork("src", "child", 2L, forkEvents(4))))
        assertEquals("session-lineage-fork", j.getString("event"))
        assertEquals("ok", j.getString("result"))
        assertEquals("child", j.getString("child"))
        assertEquals(2L, j.getLong("boundary_seq"))
        assertEquals(2, j.getInt("seed_length"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    // ---- audit / source ------------------------------------------------------

    @Test fun `append line is parseable NDJSON`() {
        val j = org.json.JSONObject(L.line(L.append("s", ev(1))))
        assertEquals("session-lineage-append", j.getString("event"))
        assertEquals("board13-1", j.getString("policy_version"))
        assertEquals("ok", j.getString("result"))
        assertEquals(1L, j.getLong("seq"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `projection line is parseable NDJSON`() {
        seed("s", 2)
        val j = org.json.JSONObject(L.projectionLine(L.replay("s")))
        assertEquals("session-lineage-replay", j.getString("event"))
        assertEquals(2, j.getInt("messages"))
        assertEquals(0, j.getInt("gaps"))
        assertTrue(j.getBoolean("clean"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `audit reports the state machine sizes`() {
        seed("s", 2)
        val j = org.json.JSONObject(L.audit())
        assertEquals(9, j.getInt("event_kinds"))
        assertEquals(5, j.getInt("append_results"))
        assertEquals(5, j.getInt("fork_results"))
        assertEquals(2, j.getInt("reconstruction_states"))
        assertEquals(20000, j.getInt("max_events_per_session"))
        assertEquals(1, j.getInt("sessions_in_memory"))
        assertEquals("board13-1", j.getString("policy_version"))
    }

    @Test fun `the ledger stays pure JVM`() {
        val s = ProductionSources.read("data/session/contract/SessionLineageLedger.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("fun append("))
        assertTrue(s.contains("fun replay("))
        assertTrue(s.contains("fun deriveMessages("))
        assertTrue(s.contains("fun reconstructionCheck("))
        assertTrue(s.contains("fun fork("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `ChatRepository and SessionForkManager consume the ledger`() {
        val repo = ProductionSources.read("data/repository/ChatRepository.kt")
        assertTrue(repo.contains("SessionLineageLedger"))
        assertTrue(repo.contains("ledger.append("))
        assertTrue(repo.contains("ledger.reconstructionCheck("))
        assertTrue(repo.contains("ledger.deriveMessages("))
        val fork = ProductionSources.read("data/SessionForkManager.kt")
        assertTrue(fork.contains("SessionLineageLedger"))
        assertTrue(fork.contains("ledger.fork("))
        assertTrue(fork.contains("ledger.forkLine("))
    }
}
