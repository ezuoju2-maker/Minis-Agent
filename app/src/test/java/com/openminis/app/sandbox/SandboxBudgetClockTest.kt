package com.openminis.app.sandbox

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxBudgetClockTest {

    private class FakeClock(var now: Long = 0L) {
        fun tick(delta: Long) { now += delta }
        fun read(): Long = now
    }

    private fun clock(total: Long = 1_000L): Pair<SandboxBudgetClock, FakeClock> {
        val fake = FakeClock(5_000L)
        val c = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = total),
            clock = fake::read,
            startMs = 5_000L,
        )
        return c to fake
    }

    @Test
    fun `the deadline is one fixed epoch not a per step restart`() {
        val (c, _) = clock(1_000L)
        assertEquals(6_000L, c.deadlineMs)
        assertEquals(5_000L, c.startedAtMs)
        assertEquals(1_000L, c.snapshot().totalMs)
    }

    @Test
    fun `remaining time shrinks with the injected clock`() {
        val (c, fake) = clock(1_000L)
        assertEquals(1_000L, c.remainingMs())
        assertEquals(1_000L, c.clampTimeout(4_000L))
        fake.tick(300)
        assertEquals(700L, c.remainingMs())
        assertEquals(700L, c.clampTimeout(4_000L))
    }

    @Test
    fun `a queue wait consumes the same deadline as the command`() {
        val (c, fake) = clock(600L)
        fake.tick(250) // queued for 250ms
        assertEquals(350L, c.remainingMs())
        assertEquals(350L, c.clampTimeout(600L))
        fake.tick(350)
        assertTrue(c.expired())
        assertEquals(0L, c.clampTimeout(600L))
    }

    @Test
    fun `a retry never receives a fresh full timeout`() {
        val (c, fake) = clock(1_000L)
        assertEquals(1_000L, c.clampTimeout(1_000L)) // first attempt
        fake.tick(900) // first attempt ran 900ms
        val retry = c.clampTimeout(1_000L)
        assertEquals(100L, retry)
        assertTrue("retry must be shorter than the original", retry < 1_000L)
    }

    @Test
    fun `expired is exact and remaining never goes negative`() {
        val (c, fake) = clock(100L)
        assertFalse(c.expired())
        fake.tick(99)
        assertFalse(c.expired())
        fake.tick(1)
        assertTrue(c.expired())
        fake.tick(10_000)
        assertEquals(0L, c.remainingMs())
        assertEquals(0L, c.clampTimeout(50L))
        assertEquals(0L, c.clampStepMs(-5L))
    }

    @Test
    fun `snapshot is a bounded parseable NDJSON line`() {
        val (c, fake) = clock(2_000L)
        fake.tick(400)
        val s = c.snapshot()
        assertEquals(1_600L, s.remainingMs)
        assertEquals(400L, s.elapsedMs)
        assertEquals(7_000L, s.deadlineMs)
        assertFalse(s.expired)
        val o = JSONObject(s.line())
        assertEquals("sandbox_budget", o.getString("event"))
        assertEquals(1_600L, o.getLong("remaining_ms"))
        assertEquals(400L, o.getLong("elapsed_ms"))
        assertFalse(o.getBoolean("expired"))
        assertFalse(s.line().contains("\n"))
    }

    @Test
    fun `forTimeout keeps the callers timeout and rejects non positive values`() {
        val c = SandboxBudgetClock.forTimeout(0L)
        assertTrue(c.budget.totalMs > 0L)
        assertEquals(1L, c.budget.totalMs)
        val ok = SandboxBudgetClock.forTimeout(45_000L)
        assertEquals(45_000L, ok.budget.totalMs)
    }

    @Test
    fun `elapsed cannot go negative on a clock jump`() {
        val fake = FakeClock(10_000L)
        val c = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = 1_000L),
            clock = fake::read,
            startMs = 10_000L,
        )
        fake.now = 1_000L // wall clock jumped backwards
        assertEquals(0L, c.elapsedMs())
        // A backwards jump can inflate `remaining` beyond the original budget;
        // that is exactly why docs/sandbox-execution.md lists a monotonic clock
        // as a known gap. The contract is still bounded below at zero.
        assertTrue(
            "a backwards wall-clock jump must not produce a negative budget",
            c.remainingMs() >= c.budget.totalMs,
        )
    }
}
