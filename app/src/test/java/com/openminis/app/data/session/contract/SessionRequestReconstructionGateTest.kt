package com.openminis.app.data.session.contract

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRequestReconstructionGateTest {

    private val O = SessionRequestReconstructionGate

    @Test fun `identical fingerprints are a checked match`() {
        val v = O.check("S", listOf("a", "b"), listOf("a", "b"))
        assertEquals(SessionRequestReconstructionGate.Outcome.MATCH, v.outcome)
        assertTrue(v.checked)
        assertFalse(v.desynced)
    }

    @Test fun `a cold ledger is an explicit skip and never a match`() {
        val v = O.check("S", emptyList(), listOf("a", "b"), ledgerKnown = false)
        assertEquals(SessionRequestReconstructionGate.Outcome.SKIPPED_EMPTY_LEDGER, v.outcome)
        assertFalse(v.checked)
        assertFalse(v.desynced)
        assertTrue(v.reason.contains("check-not-run"))
    }

    @Test fun `the old size gate now reports a counted skip`() {
        val v = O.check("S", listOf("a", "b"), listOf("a"))
        assertEquals(SessionRequestReconstructionGate.Outcome.SKIPPED_SIZE_GATE, v.outcome)
        assertFalse(v.checked)
        assertTrue(v.reason.contains("explicit-skip"))
        assertEquals(1, v.firstDiffIndex)
    }

    @Test fun `a first element divergence is a plain desync`() {
        val v = O.check("S", listOf("a", "b"), listOf("x", "b"))
        assertEquals(SessionRequestReconstructionGate.Outcome.DESYNC, v.outcome)
        assertTrue(v.checked)
        assertTrue(v.desynced)
        assertEquals(0, v.firstDiffIndex)
    }

    @Test fun `a divergence after a common prefix is classified separately`() {
        val v = O.check("S", listOf("a", "b", "c"), listOf("a", "b", "x"))
        assertEquals(SessionRequestReconstructionGate.Outcome.PREFIX_DESYNC, v.outcome)
        assertTrue(v.checked)
        assertEquals(2, v.firstDiffIndex)
    }

    @Test fun `a desync never blocks the request`() {
        assertFalse(O.check("S", listOf("a"), listOf("x")).blocksRequest)
        assertFalse(O.check("S", emptyList(), listOf("x"), false).blocksRequest)
    }

    @Test fun `the 1000 case corpus has no silent skip`() {
        val r = O.corpus()
        assertEquals(O.CORPUS_CASES, r.cases)
        assertTrue(r.allClassified)
        assertTrue(r.noSilentSkip)
        assertEquals(r.matches + r.desyncs + r.prefixDesyncs, r.checked)
    }

    @Test fun `mutations and skips are all exercised`() {
        val r = O.corpus()
        assertTrue(r.desyncs + r.prefixDesyncs > 0)
        assertTrue(r.skippedEmpty > 0)
        assertTrue(r.skippedSize > 0)
        assertTrue(r.matches > 0)
    }

    @Test fun `the verdict line is parseable NDJSON`() {
        val j = JSONObject(O.line(O.check("S", listOf("a"), listOf("a"))))
        assertEquals("session-request-reconstruction", j.getString("event"))
        assertEquals("board13-2", j.getString("policy_version"))
        assertEquals("match", j.getString("outcome"))
        assertTrue(j.getBoolean("checked"))
        assertFalse(j.getBoolean("blocks_request"))
        assertFalse(j.getBoolean("security_boundary"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the audit line reports no silent skip`() {
        val j = JSONObject(O.audit())
        assertEquals(O.CORPUS_CASES, j.getInt("cases"))
        assertTrue(j.getBoolean("no_silent_skip"))
        assertFalse(j.getBoolean("security_boundary"))
    }
}
