package com.openminis.app.data.session.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionDurabilityPlanTest {

    private val O = SessionDurabilityPlan

    @Test fun `the plan has seven explicit steps`() {
        assertEquals(7, O.plan().size)
        assertEquals(7, O.plan().map { it.step }.toSet().size)
    }

    @Test fun `WAL and sync mode are framework owned`() {
        for (s in listOf(SessionDurabilityPlan.Step.FRAMEWORK_WAL, SessionDurabilityPlan.Step.SYNC_MODE)) {
            assertEquals(SessionDurabilityPlan.Owner.FRAMEWORK,
                O.plan().first { it.step == s }.owner)
        }
        assertTrue(O.plan().first { it.step == SessionDurabilityPlan.Step.FRAMEWORK_WAL }.reason
            .contains("not-raw-PRAGMA"))
    }

    @Test fun `the write order is temp then force then rename`() {
        assertEquals(listOf(SessionDurabilityPlan.Step.TEMP_WRITE, SessionDurabilityPlan.Step.FORCE_FSYNC, SessionDurabilityPlan.Step.ATOMIC_RENAME),
            O.WRITE_ORDER)
    }

    @Test fun `a compliant sequence reports no violations`() {
        val r = O.checkSequence(O.WRITE_ORDER)
        assertEquals(1, r.ordered)
        assertEquals(1, r.forceBeforeRename)
        assertEquals(0, r.violations)
    }

    @Test fun `removing force before rename turns the mutation red`() {
        val r = O.checkSequence(
            listOf(SessionDurabilityPlan.Step.TEMP_WRITE, SessionDurabilityPlan.Step.ATOMIC_RENAME), forceFirst = false)
        assertEquals(0, r.forceBeforeRename)
        assertTrue(r.violations > 0)
    }

    @Test fun `1000 writes have exactly 20 deliberate violations`() {
        val r = O.corpus()
        assertEquals(O.CORPUS_WRITES, r.writes)
        assertEquals(980, r.ordered)
        assertEquals(20, r.violations)
        assertEquals(O.CORPUS_WRITES, r.forceBeforeRename)
        assertFalse(r.compliant)
    }

    @Test fun `checkpoint is optional while the write steps are required`() {
        assertFalse(O.plan().first { it.step == SessionDurabilityPlan.Step.CHECKPOINT_TRUNCATE }.required)
        assertTrue(O.plan().filter { it.step in O.WRITE_ORDER }.all { it.required })
    }

    @Test fun `the line is parseable NDJSON and asks for device verification`() {
        val j = JSONObject(O.line())
        assertEquals("session-durability-plan", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals(O.CORPUS_WRITES, j.getInt("writes"))
        assertEquals(20, j.getInt("violations"))
        assertTrue(j.getBoolean("device_verification_required"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
