package com.openminis.app.agent.loop

import com.openminis.app.agent.ToolProgressSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RunProgressWatchdogTest {

    private fun ok(text: String) = RunProgressWatchdog.Evidence(
        ok = true,
        digest = ToolProgressSignature.signature(text, null),
    )

    private fun failed(text: String) = RunProgressWatchdog.Evidence(
        ok = false,
        digest = ToolProgressSignature.signature(text, null),
    )

    @Test
    fun `fresh evidence is progress and never escalates`() {
        val w = RunProgressWatchdog()
        val first = w.onTurn(0, listOf(ok("file a written")))
        assertEquals(1, first.newEvidence)
        assertEquals(0, first.stalledTurns)
        assertEquals(0, first.lastProgressTurn)
        assertEquals(RunProgressWatchdog.Level.NONE, first.level)

        val second = w.onTurn(1, listOf(ok("file b written")))
        assertEquals(1, second.newEvidence)
        assertEquals(0, second.stalledTurns)
        assertNull(w.takeNotice(2))
    }

    @Test
    fun `repeated evidence stalls and warns at the threshold`() {
        val w = RunProgressWatchdog(warnAt = 3, escalateAt = 6)
        val repeat = listOf(ok("still waiting"))
        w.onTurn(0, repeat) // first sighting is new evidence
        w.onTurn(1, repeat)
        w.onTurn(2, repeat)
        val third = w.onTurn(3, repeat)
        assertEquals(3, third.stalledTurns)
        assertEquals(RunProgressWatchdog.Level.WARN, third.level)
        assertEquals(RunProgressWatchdog.Level.WARN, w.takeNotice(4))
        assertNull(w.takeNotice(5))
    }

    @Test
    fun `a long stall escalates and repeats at most every repeatEvery turns`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 4, repeatEvery = 3)
        val repeat = listOf(ok("unchanged"))
        w.onTurn(0, repeat)
        for (t in 1..6) w.onTurn(t, repeat)
        assertEquals(6, w.snapshot().stalledTurns)
        assertEquals(RunProgressWatchdog.Level.ESCALATE, w.takeNotice(7))
        assertNull(w.takeNotice(8))
        assertNull(w.takeNotice(9))
        assertEquals(RunProgressWatchdog.Level.ESCALATE, w.takeNotice(10))
    }

    @Test
    fun `normalised noise does not count as new evidence`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 5)
        w.onTurn(0, listOf(ok("done 97% at 2026-12-07T10:11:12Z id=550e8400-e29b-41d4-a716-446655440000")))
        val second = w.onTurn(
            1,
            listOf(ok("done 12% at 2026-12-07T11:12:13Z id=11111111-2222-3333-4444-555555555555")),
        )
        assertEquals(1, second.stalledTurns)
        assertEquals(0, second.newEvidence)
    }

    @Test
    fun `a thinking only turn neither stalls nor resets`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 5)
        w.onTurn(0, listOf(ok("same")))
        w.onTurn(1, listOf(ok("same")))
        val before = w.snapshot()
        val after = w.onTurn(2, emptyList())
        assertEquals(before, after)
        val third = w.onTurn(3, listOf(ok("same")))
        assertEquals(2, third.stalledTurns)
    }

    @Test
    fun `a new failure is evidence and resets the stall clock`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 5)
        w.onTurn(0, listOf(failed("connection refused")))
        w.onTurn(1, listOf(failed("connection refused")))
        val fresh = w.onTurn(2, listOf(failed("permission denied on /data")))
        assertEquals(1, fresh.newEvidence)
        assertEquals(0, fresh.stalledTurns)
        assertEquals(2, fresh.lastProgressTurn)
        assertEquals(RunProgressWatchdog.Level.NONE, fresh.level)
    }

    @Test
    fun `success and failure with identical text are tracked separately`() {
        val w = RunProgressWatchdog()
        val first = w.onTurn(0, listOf(ok("same bytes")))
        val second = w.onTurn(1, listOf(failed("same bytes")))
        assertEquals(1, first.newEvidence)
        assertEquals(1, second.newEvidence)
        assertEquals(0, second.stalledTurns)
    }

    @Test
    fun `a new stall after progress gets its own warn`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 5)
        val stale = listOf(ok("same"))
        w.onTurn(0, stale)
        w.onTurn(1, stale)
        w.onTurn(2, stale)
        assertEquals(RunProgressWatchdog.Level.WARN, w.takeNotice(3))
        w.onTurn(3, listOf(ok("something changed")))
        assertNull(w.takeNotice(4))
        w.onTurn(4, stale)
        val secondStall = w.onTurn(5, stale)
        assertEquals(0, secondStall.newEvidence)
        assertEquals(2, secondStall.stalledTurns)
        assertEquals(RunProgressWatchdog.Level.WARN, w.takeNotice(6))
    }

    @Test
    fun `progress resets the notice ladder without an intervening turn start`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 5)
        val stale = listOf(ok("same"))
        w.onTurn(0, stale)
        w.onTurn(1, stale)
        w.onTurn(2, stale)
        assertEquals(RunProgressWatchdog.Level.WARN, w.takeNotice(3))
        w.onTurn(3, listOf(ok("new artefact")))
        w.onTurn(4, stale)
        w.onTurn(5, stale)
        assertEquals(RunProgressWatchdog.Level.WARN, w.takeNotice(6))
    }

    @Test
    fun `user steer clears the stall ladder`() {
        val w = RunProgressWatchdog(warnAt = 2, escalateAt = 5)
        val stale = listOf(ok("same"))
        w.onTurn(0, stale)
        w.onTurn(1, stale)
        w.takeNotice(2)
        w.onUserSteer()
        assertNull(w.takeNotice(3))
        assertEquals(0, w.snapshot().stalledTurns)
        assertEquals(RunProgressWatchdog.Level.NONE, w.snapshot().level)
        val again = w.onTurn(4, stale)
        assertEquals(1, again.stalledTurns)
    }

    @Test
    fun `a full length run keeps evidence without eviction`() {
        val w = RunProgressWatchdog()
        for (t in 0 until 400) w.onTurn(t, listOf(ok("output $t")))
        assertEquals(0, w.snapshot().stalledTurns)
        w.onTurn(400, listOf(ok("output 399")))
        assertEquals(1, w.snapshot().stalledTurns)
        w.onTurn(401, listOf(ok("output 0")))
        assertEquals(2, w.snapshot().stalledTurns)
    }

    @Test
    fun `notice text names the stall length for both levels`() {
        val verdict = RunProgressWatchdog.Verdict(0, 4, 1, RunProgressWatchdog.Level.WARN)
        assertTrue(RunProgressWatchdog.noticeText(RunProgressWatchdog.Level.WARN, verdict).contains("4"))
        assertTrue(RunProgressWatchdog.noticeText(RunProgressWatchdog.Level.ESCALATE, verdict).contains("Stop exploring"))
        assertFalse(RunProgressWatchdog.noticeText(RunProgressWatchdog.Level.NONE, verdict).isNotEmpty())
        assertEquals("", RunProgressWatchdog.noticeText(RunProgressWatchdog.Level.NONE, verdict))
    }

    @Test
    fun `invalid configuration is rejected`() {
        try {
            RunProgressWatchdog(warnAt = 0)
            fail("warnAt = 0 must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
        try {
            RunProgressWatchdog(warnAt = 5, escalateAt = 5)
            fail("escalateAt must be greater than warnAt")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
    }
}
