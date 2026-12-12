package com.openminis.app.data.session.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRetentionPolicyTest {

    private val O = SessionRetentionPolicy
    private fun state(
        age: Int = 10, count: Int = 5, pinned: Boolean = false,
        running: Boolean = false, edit: Boolean = false, use: Boolean = false,
        marker: Boolean = false, writes: Int = 0,
    ) = SessionRetentionPolicy.State("s", age, count, pinned, running, edit, use, marker, writes)

    @Test fun `a young session is kept`() {
        assertEquals(SessionRetentionPolicy.Action.KEEP, O.decide(state()).action)
    }

    @Test fun `pinned running editing and in use sessions are protected`() {
        for (s in listOf(state(pinned = true), state(running = true),
            state(edit = true), state(use = true))) {
            val v = O.decide(s)
            assertEquals(SessionRetentionPolicy.Action.PROTECT, v.action)
            assertFalse(v.destructive)
        }
    }

    @Test fun `an aged compacted session becomes a trim candidate`() {
        val v = O.decide(state(age = 400, count = 100, marker = true))
        assertEquals(SessionRetentionPolicy.Action.TRIM, v.action)
        assertTrue(v.destructive)
        assertFalse(v.executesHere)
    }

    @Test fun `an aged uncompacted session is archived first`() {
        assertEquals(SessionRetentionPolicy.Action.ARCHIVE,
            O.decide(state(age = 200, count = 100)).action)
    }

    @Test fun `protection outranks the trim threshold`() {
        val v = O.decide(state(age = 499, count = 199, pinned = true, marker = true))
        assertEquals(SessionRetentionPolicy.Action.PROTECT, v.action)
        assertFalse(v.destructive)
        assertEquals(SessionRetentionPolicy.Protection.PINNED, v.protection)
    }

    @Test fun `maintenance switches to vacuum at 500 writes`() {
        assertEquals(SessionRetentionPolicy.Action.RECLAIM_WAL, O.maintenance(499))
        assertEquals(SessionRetentionPolicy.Action.VACUUM, O.maintenance(500))
    }

    @Test fun `the 1000 session corpus never destroys a protected session`() {
        val r = O.corpus()
        assertEquals(O.CORPUS_CASES, r.cases)
        assertTrue(r.allClassified)
        assertTrue(r.maintenanceClassified)
        assertTrue(r.noProtectedDestruction)
        assertEquals(0, r.protectedDestructive)
    }

    @Test fun `all policy branches and maintenance actions are exercised`() {
        val r = O.corpus()
        assertTrue(r.protected > 0)
        assertTrue(r.kept > 0)
        assertTrue(r.archived > 0)
        assertTrue(r.trimmed > 0)
        assertTrue(r.walReclaims > 0)
        assertTrue(r.vacuums > 0)
    }

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = JSONObject(O.line(O.decide(state(pinned = true))))
        assertEquals("session-retention-policy", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals("protect", j.getString("action"))
        assertEquals("pinned", j.getString("protection"))
        assertFalse(j.getBoolean("executes_here"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the audit line reports no protected destruction`() {
        val j = JSONObject(O.audit())
        assertEquals(O.CORPUS_CASES, j.getInt("cases"))
        assertTrue(j.getBoolean("no_protected_destruction"))
        assertTrue(j.getBoolean("all_classified"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
