package com.openminis.app.data.session.contract

import com.openminis.app.data.session.contract.SessionLineageLedger.EventKind
import com.openminis.app.data.session.contract.SessionLineageLedger.SessionEvent
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionForkLineageTest {

    private val O = SessionForkLineage
    private val kinds = listOf(
        EventKind.TURN_START, EventKind.USER_MESSAGE, EventKind.TITLE,
        EventKind.ASSISTANT_MESSAGE, EventKind.TURN_END, EventKind.TURN_START,
        EventKind.TOOL_CALL, EventKind.TOOL_RESULT, EventKind.CHECKPOINT,
        EventKind.TURN_END, EventKind.USER_MESSAGE, EventKind.ASSISTANT_MESSAGE,
    )
    private val events: List<SessionEvent> = kinds.mapIndexed { i, k ->
        SessionEvent(i + 1L, k, "ref-$i", "fp-$i", if (i % 3 == 0) "t-$i" else null)
    }

    @Test fun `a closed turn boundary yields durable lineage columns`() {
        val v = O.decide("parent", "child", 5L, events)
        assertEquals(SessionForkLineage.Result.OK, v.result)
        assertTrue(v.accepted)
        assertEquals("parent", v.row!!.parentSessionId)
        assertEquals("child", v.row.childSessionId)
        assertEquals(5L, v.row.boundarySeq)
        assertEquals(5, v.row.seedLength)
        assertTrue(v.row.modelVisibleSeedLength <= v.row.seedLength)
    }

    @Test fun `a boundary outside the log is rejected`() {
        val v = O.decide("parent", "child", 99L, events)
        assertEquals(SessionForkLineage.Result.INVALID_BOUNDARY, v.result)
        assertFalse(v.accepted)
    }

    @Test fun `a boundary inside an open turn is rejected`() {
        val v = O.decide("parent", "child", 8L, events, turnOpenAtBoundary = true)
        assertEquals(SessionForkLineage.Result.OPEN_TURN, v.result)
        assertFalse(v.accepted)
    }

    @Test fun `an empty source log is rejected`() {
        assertEquals(SessionForkLineage.Result.EMPTY_SOURCE,
            O.decide("parent", "child", 1L, emptyList()).result)
    }

    @Test fun `a missing or identical parent is rejected before calling fork`() {
        assertEquals(SessionForkLineage.Result.PARENT_MISSING,
            O.decide("", "child", 5L, events).result)
        assertEquals(SessionForkLineage.Result.PARENT_MISSING,
            O.decide("same", "same", 5L, events).result)
    }

    @Test fun `the 1000 case corpus classifies every verdict`() {
        val r = O.corpus()
        assertEquals(O.CORPUS_CASES, r.cases)
        assertTrue(r.allClassified)
        assertTrue(r.accepted > 0)
        assertTrue(r.boundaryRejected > 0)
        assertTrue(r.openTurnRejected > 0)
        assertTrue(r.parentMissing > 0)
        assertEquals(r.accepted, r.replayClean)
    }

    @Test fun `the seed length never exceeds the prefix length`() {
        for (b in 1L..12L) {
            val v = O.decide("p", "c", b, events)
            if (v.accepted) assertTrue(v.row!!.modelVisibleSeedLength <= v.row.seedLength)
        }
    }

    @Test fun `the verdict line is parseable NDJSON`() {
        val v = O.decide("parent", "child", 5L, events)
        val j = JSONObject(O.line(v))
        assertEquals("session-fork-lineage", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals("ok", j.getString("result"))
        assertEquals(5, j.getInt("seed_length"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the audit line reports the corpus totals`() {
        val j = JSONObject(O.audit())
        assertEquals(O.CORPUS_CASES, j.getInt("cases"))
        assertTrue(j.getBoolean("all_classified"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
