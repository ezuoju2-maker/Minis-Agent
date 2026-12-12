package com.openminis.app.data.session.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionReplicaCarrierTest {

    private val O = SessionReplicaCarrier

    private fun clock(vararg p: Pair<String, Long>) = SessionReplicaCarrier.VectorClock(p.toMap())

    @Test fun `merge takes the per replica maximum`() {
        val m = O.merge(clock("a" to 2L, "b" to 1L), clock("a" to 1L, "c" to 4L))
        assertEquals(2L, m.counter("a"))
        assertEquals(1L, m.counter("b"))
        assertEquals(4L, m.counter("c"))
    }

    @Test fun `a negative counter is refused`() {
        try {
            SessionReplicaCarrier.VectorClock(mapOf("a" to -1L))
            org.junit.Assert.fail("expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("negative"))
        }
    }

    @Test fun `concurrent clocks are detected`() {
        assertEquals(SessionReplicaCarrier.Order.CONCURRENT,
            O.compare(clock("a" to 2L), clock("b" to 2L)))
        assertEquals(SessionReplicaCarrier.Order.AFTER,
            O.compare(clock("a" to 2L, "b" to 1L), clock("a" to 1L, "b" to 1L)))
        assertEquals(SessionReplicaCarrier.Order.BEFORE,
            O.compare(clock("a" to 1L), clock("a" to 2L)))
        assertEquals(SessionReplicaCarrier.Order.EQUAL, O.compare(clock("a" to 1L), clock("a" to 1L)))
    }

    @Test fun `unknown root fields are tolerated not rejected`() {
        val v = O.parseRootFields("schema=2,session_id=s,seq=1,future_field=9")
        assertTrue(v.accepted)
        assertEquals(3, v.knownFields)
        assertEquals(1, v.unknownFields)
        assertTrue(v.forwardCompatible)
    }

    @Test fun `an empty root is a parse verdict not an exception`() {
        assertFalse(O.parseRootFields("").accepted)
        assertFalse(O.parseRootFields("  ").accepted)
    }

    @Test fun `the 1000 case corpus satisfies all three algebraic laws`() {
        val r = O.corpus()
        assertEquals(O.CORPUS_CASES, r.cases)
        assertEquals(0, r.violations)
        assertEquals(O.CORPUS_CASES, r.commutative)
        assertEquals(O.CORPUS_CASES, r.associative)
        assertEquals(O.CORPUS_CASES, r.idempotent)
        assertTrue(r.algebraicLawsHold)
    }

    @Test fun `the corpus detects concurrency and forward compatibility`() {
        val r = O.corpus()
        assertTrue(r.concurrentDetected > 0)
        assertEquals(250, r.forwardCompatible)
        assertTrue(r.doesNotClaimConvergence)
    }

    @Test fun `the line is parseable NDJSON and refuses a convergence claim`() {
        val j = JSONObject(O.line())
        assertEquals("session-replica-carrier", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals(O.CORPUS_CASES, j.getInt("cases"))
        assertEquals(0, j.getInt("violations"))
        assertTrue(j.getBoolean("algebraic_laws_hold"))
        assertTrue(j.getBoolean("does_not_claim_convergence"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }
}
