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
        tokens: Long = 5_000_000L,
        clock: Clock = Clock(),
    ) = TurnBudget(
        maxTurns = turns,
        maxToolCalls = tools,
        maxWallClockMs = wallMs,
        maxConsecutiveFailures = failures,
        maxTokens = tokens,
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
        assertTrue(TurnBudget.SUBAGENT_MAX_TOKENS < TurnBudget.DEFAULT_MAX_TOKENS)
        assertNotNull(TurnBudget.noticeText(BudgetPressure.EXHAUSTED, budget().snapshot(10)))
    }

    @Test
    fun `token pressure follows the same 70 90 ladder`() {
        val b = budget(tokens = 100_000L)
        b.noteTokens(69_999L)
        assertEquals(BudgetPressure.NORMAL, b.snapshot(0).pressure)
        b.noteTokens(1L)
        assertEquals(BudgetPressure.WRAP_UP, b.snapshot(0).pressure)
        b.noteTokens(20_000L)
        assertEquals(BudgetPressure.CRITICAL, b.snapshot(0).pressure)
        b.noteTokens(10_000L)
        val snap = b.snapshot(0)
        assertEquals(BudgetPressure.EXHAUSTED, snap.pressure)
        assertEquals("token-cap", snap.reason)
        assertEquals(0L, snap.tokensLeft)
    }

    @Test
    fun `the binding resource decides, not the average`() {
        val clock = Clock()
        // Tokens at 99%, time at 1%, turns at 0%: the average is comfortable, the run is not.
        val b = budget(turns = 100, tools = 100, wallMs = 100_000L, tokens = 100_000L, clock = clock)
        b.noteTokens(99_000L)
        clock.now = 1_000L
        val snap = b.snapshot(0)
        assertEquals(BudgetPressure.CRITICAL, snap.pressure)
        assertEquals(1_000L, snap.tokensLeft)
    }

    @Test
    fun `token counts are reported once per turn and ignored when non-positive`() {
        val b = budget(tokens = 1_000L)
        b.noteTokens(-5L)
        b.noteTokens(0L)
        assertEquals(0L, b.snapshot(0).tokensUsed)
        b.noteTokens(400L)
        b.noteTokens(400L)
        assertEquals(800L, b.snapshot(0).tokensUsed)
        assertEquals(200L, b.snapshot(0).tokensLeft)
    }

    @Test
    fun `notice text compacts large token counts`() {
        assertEquals("0", TurnBudget.compactTokens(-1L))
        assertEquals("999", TurnBudget.compactTokens(999L))
        assertEquals("12k", TurnBudget.compactTokens(12_300L))
        assertEquals("1.3M", TurnBudget.compactTokens(1_250_000L))

        val b = budget(tokens = 100_000L)
        b.noteTokens(95_000L)
        val notice = TurnBudget.noticeText(BudgetPressure.CRITICAL, b.snapshot(0))
        assertTrue(notice.contains("5k tokens"))
    }

    @Test
    fun `the default clock is monotonic so a wall-clock jump cannot burn the budget`() {
        val b = TurnBudget(maxTurns = 10, maxWallClockMs = 60_000L)
        val first = b.snapshot(0).elapsedMs
        val second = b.snapshot(1).elapsedMs
        assertTrue("elapsed must not go backwards", second >= first)
        assertTrue("elapsed must stay inside the allowance", second < 60_000L)
    }
}
