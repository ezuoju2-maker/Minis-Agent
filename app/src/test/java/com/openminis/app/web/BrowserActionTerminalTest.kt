package com.openminis.app.web

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Board 06 recheck: the production action path used to write only a "gate"
 * record and never settle it. These checks fail when a terminal state is
 * missing, when a settled side effect becomes replayable, or when a record
 * is settled twice.
 */
class BrowserActionTerminalTest {

    @Test
    fun `a gate record is settled exactly once into a terminal outcome`() {
        BrowserActionLedger.clear()
        val r = BrowserActionLedger.record("click", "allow", "gate", sideEffect = true)
        assertTrue(BrowserActionLedger.settle(r.seq, "ok"))
        val settled = BrowserActionLedger.snapshot().single()
        assertEquals("ok", settled.outcome)
        assertFalse(BrowserActionLedger.settle(r.seq, "error"))
        assertEquals(1, BrowserActionLedger.verifyTerminals().doubleSettles)
        assertFalse(BrowserActionLedger.verifyTerminals().ok)
    }

    @Test
    fun `an unsettled gate is detected by offline replay`() {
        BrowserActionLedger.clear()
        BrowserActionLedger.record("type", "allow", "gate", sideEffect = true)
        val v = BrowserActionLedger.verifyTerminals()
        assertEquals(1, v.unsettledGates)
        assertFalse(v.ok)
        assertTrue(v.violations.any { it.startsWith("unsettled-gate") })
    }

    @Test
    fun `a confirmed side effect is never replayable`() {
        val r = BrowserActionLedger.Record(
            9L, "browser_use", "click", "allow", "ok", true, 1L)
        assertFalse(BrowserActionLedger.replayAllowed(r))
        assertFalse(org.json.JSONObject(BrowserActionLedger.line(r))
            .getBoolean("replay_allowed"))
    }

    @Test
    fun `a gate record is not replayable either`() {
        val r = BrowserActionLedger.Record(
            10L, "browser_use", "click", "allow", "gate", false, 1L)
        assertFalse(BrowserActionLedger.replayAllowed(r))
    }

    @Test
    fun `a completed read only action stays replayable`() {
        val r = BrowserActionLedger.Record(
            11L, "browser_use", "get_text", "allow", "ok", false, 1L)
        assertTrue(BrowserActionLedger.replayAllowed(r))
        assertTrue(org.json.JSONObject(BrowserActionLedger.line(r))
            .getBoolean("replay_allowed"))
    }

    @Test
    fun `the terminal verdict line is single line NDJSON`() {
        BrowserActionLedger.clear()
        val v = BrowserActionLedger.verifyTerminals(
            listOf(BrowserActionLedger.Record(
                1L, "browser_use", "click", "allow", "ok", true, 1L)))
        assertTrue(v.ok)
        val line = BrowserActionLedger.line(v)
        val j = org.json.JSONObject(line)
        assertEquals("browser-ledger-terminal", j.getString("event"))
        assertTrue(j.getBoolean("ok"))
        assertEquals(0, j.getInt("replayable_side_effects"))
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `a clean settled run satisfies every terminal invariant`() {
        BrowserActionLedger.clear()
        repeat(40) { i ->
            val gate = BrowserActionLedger.record(
                "action-$i", "allow", "gate", sideEffect = i % 2 == 0)
            assertTrue(BrowserActionLedger.settle(gate.seq, "ok"))
        }
        val v = BrowserActionLedger.verifyTerminals()
        assertTrue(v.violations.toString(), v.ok)
        assertEquals(0, v.unsettledGates)
        assertEquals(0, v.replayableSideEffects)
        assertEquals(0, v.doubleSettles)
    }
}
