package com.openminis.app.data.session.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionWriteGateTest {

    private val O = SessionWriteGate
    private fun key(id: String, sort: Int, at: Long) =
        SessionOrderGuard.MessageKey(id, sort, at)

    @Test fun `a clean append mandates a DB generated sequence id`() {
        val v = O.decide("S", "m1", 0, 100L, emptyList())
        assertEquals(SessionWriteGate.Decision.INSERT, v.decision)
        assertEquals(SessionWriteGate.SqlAction.INSERT_WITH_SEQUENCE_ID, v.sqlAction)
        assertTrue(v.writesRow)
        assertTrue(v.enforcesSequenceId)
        assertFalse(v.mustReReadMax)
    }

    @Test fun `an idempotent retry updates in place and preserves the position`() {
        val v = O.decide("S", "m1", 99, 200L, listOf(key("m1", 4, 100L)))
        assertEquals(SessionWriteGate.Decision.UPDATE_IN_PLACE, v.decision)
        assertEquals(SessionWriteGate.SqlAction.UPSERT_IN_PLACE, v.sqlAction)
        assertEquals(4, v.effectiveSortOrder)
        assertTrue(v.preservesOriginalPosition)
        assertFalse(v.enforcesSequenceId)
    }

    @Test fun `an unchanged payload writes nothing`() {
        val v = O.decide("S", "m1", 99, 200L,
            listOf(key("m1", 4, 100L)), payloadChanged = false)
        assertEquals(SessionWriteGate.Decision.REUSE_SAME, v.decision)
        assertEquals(SessionWriteGate.SqlAction.NONE, v.sqlAction)
        assertFalse(v.writesRow)
    }

    @Test fun `a clock rollback is rejected before the DAO sees it`() {
        val v = O.decide("S", "m1", 99, 5L, listOf(key("m1", 4, 100L)))
        assertEquals(SessionWriteGate.Decision.REJECT_STALE, v.decision)
        assertEquals(SessionWriteGate.SqlAction.NONE, v.sqlAction)
        assertFalse(v.writesRow)
    }

    @Test fun `an occupied slot forces a re-read of MAX rather than a tie`() {
        val v = O.decide("S", "new", 4, 100L, listOf(key("other", 4, 90L)))
        assertEquals(SessionWriteGate.Decision.COLLISION_RETRY, v.decision)
        assertTrue(v.mustReReadMax)
        assertEquals(SessionWriteGate.SqlAction.NONE, v.sqlAction)
        assertEquals(5, v.effectiveSortOrder)
    }

    @Test fun `two different ORDER BY contracts are reported as inconsistent`() {
        val v = O.decide("S", "m1", 0, 100L, emptyList(),
            primaryOrderBy = "ORDER BY sort_order ASC",
            pagingOrderBy = "ORDER BY created_at ASC, id ASC")
        assertFalse(v.orderingConsistent)
        assertTrue(v.reason.contains("two-ordering-contracts"))
    }

    @Test fun `10k write corpus classifies every decision without a sort tie`() {
        val r = O.corpus()
        assertEquals(O.CORPUS_CASES, r.cases)
        assertTrue(r.allDecisionsClassified)
        assertEquals(0, r.duplicateEffectiveSort)
        assertTrue(r.inserts > 0)
        assertTrue(r.sequenceIdRequired > 0)
        assertTrue(r.collisions > 0)
    }

    @Test fun `the injected inconsistent order is exactly one diagnostic case`() {
        assertEquals(1, O.corpus().orderingInconsistent)
    }

    @Test fun `the corpus exercises stale rejection and in place updates`() {
        val r = O.corpus()
        assertTrue(r.staleRejected > 0)
        assertTrue(r.inPlaceUpdates > 0)
        assertTrue(r.reuses > 0)
    }

    @Test fun `the verdict line is parseable NDJSON without payload text`() {
        val v = O.decide("S", "m1", 0, 100L, emptyList())
        val j = JSONObject(O.line(v))
        assertEquals("session-write-gate", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals("insert", j.getString("decision"))
        assertEquals("insert_with_sequence_id", j.getString("sql_action"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("parts_json"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the audit line is parseable and reports the corpus totals`() {
        val j = JSONObject(O.audit())
        assertEquals("session-write-gate-audit", j.getString("event"))
        assertEquals(O.CORPUS_CASES, j.getInt("cases"))
        assertTrue(j.getBoolean("all_decisions_classified"))
        assertEquals(0, j.getInt("duplicate_effective_sort"))
        assertFalse(j.getBoolean("security_boundary"))
    }

    @Test fun `the gate agrees with the shipped guard on allocation`() {
        val existing = listOf(key("a", 0, 10L), key("b", 1, 20L))
        val alloc = SessionOrderGuard.allocate("s", "c", 2, existing)
        val v = O.decide("s", "c", 2, 30L, existing)
        assertEquals(alloc.effectiveSortOrder, v.effectiveSortOrder)
        assertEquals(SessionOrderGuard.Allocate.INSERT, alloc.decision)
    }
}
