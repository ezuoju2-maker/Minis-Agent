package com.openminis.app.agent.loop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnBudgetTest {

    private class Clock(var now: Long = 0L) {
        fun read(): Long = now
    }

    private fun budget(
        turns: Int = 10,
        tools: Int = 10,
        wallMs: Long = 1_000L,
        failures: Int = 4,
        clock: Clock = Clock(),
    ) = TurnBudget(
        maxTurns = turns,
        maxToolCalls = tools,
        maxWallClockMs = wallMs,
        maxConsecutiveFailures = failures,
        clock = clock::read,
        startAt = clock.now,
    )

    @Test
    fun `a fresh run is normal with every allowance intact`() {
        val snap = budget().snapshot(0)
        assertEquals(BudgetPressure.NORMAL, snap.pressure)
        assertEquals("", snap.reason)
        assertEquals(10, snap.turnsLeft)
        assertEquals(10, snap.toolCallsLeft)
        assertFalse(snap.exhausted)
    }

    @Test
    fun `eighty percent of the turn allowance asks the model to wrap up`() {
        val snap = budget(turns = 20).snapshot(16)
        assertEquals(BudgetPressure.WRAP_UP, snap.pressure)
        assertEquals(4, snap.turnsLeft)
    }

    @Test
    fun `two turns left is critical, not wrap-up`() {
        assertEquals(BudgetPressure.WRAP_UP, budget(turns = 20).snapshot(16).pressure)
        assertEquals(BudgetPressure.CRITICAL, budget(turns = 20).snapshot(18).pressure)
    }

    @Test
    fun `tool call volume escalates before the cap`() {
        val b = budget()
        b.noteToolCalls(7)
        assertEquals(BudgetPressure.WRAP_UP, b.snapshot(0).pressure)
        b.noteToolCalls(2)
        assertEquals(BudgetPressure.CRITICAL, b.snapshot(0).pressure)
        b.noteToolCalls(1)
        val exhausted = b.snapshot(0)
        assertEquals(BudgetPressure.EXHAUSTED, exhausted.pressure)
        assertEquals("tool-call-cap", exhausted.reason)
    }

    @Test
    fun `wall clock exhausts even when turns and tools are untouched`() {
        val clock = Clock()
        val b = budget(clock = clock)
        clock.now = 1_000L
        val snap = b.snapshot(1)
        assertEquals(BudgetPressure.EXHAUSTED, snap.pressure)
        assertEquals("wall-clock-cap", snap.reason)
        assertEquals(0L, snap.millisLeft)
    }

    @Test
    fun `time pressure rises at seventy percent`() {
        val clock = Clock()
        val b = budget(clock = clock)
        clock.now = 700L
        assertEquals(BudgetPressure.WRAP_UP, b.snapshot(1).pressure)
        clock.now = 900L
        assertEquals(BudgetPressure.CRITICAL, b.snapshot(1).pressure)
    }

    @Test
    fun `three consecutive failures is critical, four exhausts`() {
        val b = budget()
        repeat(3) { b.noteToolOutcome(false) }
        assertEquals(BudgetPressure.CRITICAL, b.snapshot(0).pressure)
        b.noteToolOutcome(false)
        val snap = b.snapshot(0)
        assertEquals(BudgetPressure.EXHAUSTED, snap.pressure)
        assertEquals("failure-cap", snap.reason)
    }

    @Test
    fun `one success clears the failure streak`() {
        val b = budget()
        repeat(3) { b.noteToolOutcome(false) }
        b.noteToolOutcome(true)
        val snap = b.snapshot(0)
        assertEquals(0, snap.consecutiveFailures)
        assertEquals(BudgetPressure.NORMAL, snap.pressure)
    }

    @Test
    fun `a batch only counts its trailing failures`() {
        val b = budget()
        b.noteToolOutcomes(listOf(false, false, true))
        assertEquals(0, b.snapshot(0).consecutiveFailures)
        b.noteToolOutcomes(listOf(true, false, false))
        assertEquals(2, b.snapshot(0).consecutiveFailures)
    }

    @Test
    fun `notices escalate once per level and never repeat`() {
        val b = budget(turns = 20)
        val wrap = b.snapshot(16)
        assertEquals(BudgetPressure.WRAP_UP, b.takeNotice(wrap))
        assertNull(b.takeNotice(wrap))

        val critical = b.snapshot(18)
        assertEquals(BudgetPressure.CRITICAL, b.takeNotice(critical))
        assertNull(b.takeNotice(critical))

        assertNull(b.takeNotice(b.snapshot(20)))
    }

    @Test
    fun `normal and exhausted never produce a notice`() {
        val b = budget()
        assertNull(b.takeNotice(b.snapshot(0)))
        b.noteToolCalls(10)
        assertNull(b.takeNotice(b.snapshot(0)))
    }

    @Test
    fun `notice text states what is left, in numbers`() {
        val b = budget()
        b.noteToolCalls(7)
        val snap = b.snapshot(1)
        val wrap = TurnBudget.noticeText(BudgetPressure.WRAP_UP, snap)
        assertTrue(wrap.contains("9 turns"))
        assertTrue(wrap.contains("3 tool calls"))
        assertTrue(wrap.contains("wrap", ignoreCase = true) || wrap.contains("Finish", ignoreCase = true))

        val critical = TurnBudget.noticeText(BudgetPressure.CRITICAL, snap)
        assertTrue(critical.contains("Do not start new work"))
    }

    @Test
    fun `zero turn allowance is reported as the turn cap`() {
        val snap = budget(turns = 3).snapshot(3)
        assertEquals(BudgetPressure.EXHAUSTED, snap.pressure)
        assertEquals("turn-cap", snap.reason)
        assertEquals(0, snap.turnsLeft)
    }

    @Test
    fun `sub-agent defaults are tighter than the main agent`() {
        assertTrue(TurnBudget.SUBAGENT_MAX_TOOL_CALLS < TurnBudget.DEFAULT_MAX_TOOL_CALLS)
        assertTrue(TurnBudget.SUBAGENT_MAX_WALL_CLOCK_MS < TurnBudget.DEFAULT_MAX_WALL_CLOCK_MS)
        assertNotNull(TurnBudget.noticeText(BudgetPressure.EXHAUSTED, budget().snapshot(10)))
    }
}
