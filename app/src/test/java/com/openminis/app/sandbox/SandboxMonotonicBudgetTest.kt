package com.openminis.app.sandbox

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SandboxMonotonicBudgetTest {

    private class FakeNanos(var now: Long = 1_000_000_000L) {
        fun tick(deltaMs: Long) { now += deltaMs * 1_000_000L }
        fun read(): Long = now
    }

    private fun mono(total: Long = 1_000L): Pair<SandboxBudgetClock, FakeNanos> {
        val fake = FakeNanos()
        val c = SandboxBudgetClock.monotonic(
            epochMs = 5_000L,
            totalMs = total,
            nanos = fake::read,
        )
        return c to fake
    }

    @Test
    fun `the production factory is monotonic`() {
        val c = SandboxBudgetClock.forTimeout(45_000L)
        assertTrue(c.usesMonotonic)
        assertEquals(45_000L, c.budget.totalMs)
        val json = org.json.JSONObject(c.snapshot().line())
        assertTrue(json.getBoolean("monotonic"))
    }

    @Test
    fun `an injected monotonic source advances the deadline exactly`() {
        val (c, fake) = mono(1_000L)
        assertEquals(1_000L, c.remainingMs())
        fake.tick(300)
        assertEquals(700L, c.remainingMs())
        assertEquals(300L, c.elapsedMs())
        assertEquals(700L, c.clampTimeout(4_000L))
    }

    @Test
    fun `a queue wait still consumes the same monotonic deadline`() {
        val (c, fake) = mono(600L)
        fake.tick(250)
        assertEquals(350L, c.remainingMs())
        fake.tick(350)
        assertTrue(c.expired())
        assertEquals(0L, c.clampTimeout(600L))
    }

    @Test
    fun `a retry never receives a fresh full timeout on the monotonic clock`() {
        val (c, fake) = mono(1_000L)
        assertEquals(1_000L, c.clampTimeout(1_000L))
        fake.tick(900)
        val retry = c.clampTimeout(1_000L)
        assertEquals(100L, retry)
        assertTrue(retry < 1_000L)
    }

    @Test
    fun `a forwards wall clock jump cannot truncate the run`() {
        var wall = 5_000L
        val fake = FakeNanos()
        val c = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = 1_000L),
            clock = { wall },
            startMs = 5_000L,
            monotonicNanos = fake::read,
        )
        wall += 3_600_000L // NTP jumps one hour forwards
        assertEquals(5_000L, c.nowMs())
        assertEquals(1_000L, c.remainingMs())
        assertFalse(c.expired())
    }

    @Test
    fun `a backwards wall clock jump cannot inflate the budget`() {
        var wall = 10_000L
        val fake = FakeNanos()
        val c = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = 1_000L),
            clock = { wall },
            startMs = 10_000L,
            monotonicNanos = fake::read,
        )
        wall = 1_000L // NTP jumps backwards by nine seconds
        assertEquals(10_000L, c.nowMs())
        assertEquals(1_000L, c.remainingMs())
        assertFalse(c.expired())
        fake.tick(400)
        assertEquals(600L, c.remainingMs())
    }

    @Test
    fun `the monotonic clock is immune even when the wall source is never read`() {
        val fake = FakeNanos()
        var reads = 0
        val c = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = 1_000L),
            clock = { reads++; 999_999_000L },
            startMs = 5_000L,
            monotonicNanos = fake::read,
        )
        fake.tick(200)
        assertEquals(800L, c.remainingMs())
        assertEquals("the wall clock must not be consulted in monotonic mode", 0, reads)
    }

    @Test
    fun `a backwards monotonic delta is clamped to zero`() {
        val fake = FakeNanos()
        val c = SandboxBudgetClock.monotonic(5_000L, 1_000L, fake::read)
        fake.now -= 5_000_000_000L
        assertEquals(5_000L, c.nowMs())
        assertEquals(0L, c.elapsedMs())
        assertEquals(1_000L, c.remainingMs())
    }

    @Test
    fun `remaining never goes negative and negative steps clamp to zero`() {
        val (c, fake) = mono(100L)
        fake.tick(99)
        assertFalse(c.expired())
        fake.tick(1)
        assertTrue(c.expired())
        fake.tick(10_000)
        assertEquals(0L, c.remainingMs())
        assertEquals(0L, c.clampStepMs(-5L))
    }

    @Test
    fun `the snapshot keeps epoch ms semantics while being monotonic`() {
        val (c, fake) = mono(2_000L)
        fake.tick(400)
        val s = c.snapshot()
        assertEquals(5_000L, s.startedAtMs)
        assertEquals(5_400L, s.nowMs)
        assertEquals(7_000L, s.deadlineMs)
        assertEquals(1_600L, s.remainingMs)
        assertEquals(400L, s.elapsedMs)
        assertTrue(s.monotonic)
        val json = org.json.JSONObject(s.line())
        assertEquals("sandbox_budget", json.getString("event"))
        assertEquals(1_600L, json.getLong("remaining_ms"))
        assertTrue(json.getBoolean("monotonic"))
    }

    @Test
    fun `the original injectable wall clock mode still works`() {
        var now = 5_000L
        val c = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = 1_000L),
            clock = { now },
            startMs = 5_000L,
        )
        assertFalse(c.usesMonotonic)
        now += 300
        assertEquals(700L, c.remainingMs())
        assertFalse(org.json.JSONObject(c.snapshot().line()).getBoolean("monotonic"))
    }

    @Test
    fun `forTimeout still rejects non positive values`() {
        assertEquals(1L, SandboxBudgetClock.forTimeout(0L).budget.totalMs)
        assertEquals(1L, SandboxBudgetClock.forTimeout(-5L).budget.totalMs)
        assertEquals(45_000L, SandboxBudgetClock.forTimeout(45_000L).budget.totalMs)
    }

    @Test
    fun `board 13 wiring and pure JVM contracts survive`() {
        val ec = ProductionSources.read("sandbox/ExecutionCoordinator.kt")
        assertTrue(ec.contains("SandboxBudgetClock.forTimeout("))
        assertTrue(ec.contains("budgetClock.clampStepMs(timeout)"))
        val clock = ProductionSources.read("sandbox/SandboxBudgetClock.kt")
        assertFalse("the clock must stay pure JVM", clock.contains("import android"))
        assertTrue(clock.contains("System.nanoTime()"))
        assertTrue(clock.contains("fun monotonic("))
        assertTrue(clock.contains("usesMonotonic"))
    }
}
