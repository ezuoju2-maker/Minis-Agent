package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionBudgetTest {

    @Test
    fun `remaining time shrinks with now and never goes negative`() {
        val b = ExecutionBudget(totalMs = 1_000L)
        assertEquals(1_000L, b.remainingMs(0L, 0L))
        assertEquals(700L, b.remainingMs(0L, 300L))
        assertEquals(0L, b.remainingMs(0L, 5_000L))
        assertFalse(b.expired(0L, 999L))
        assertTrue(b.expired(0L, 1_000L))
        assertTrue(b.expired(0L, 1_001L))
    }

    @Test
    fun `a step never gets a fresh budget after the shared deadline`() {
        val b = ExecutionBudget(totalMs = 1_000L)
        // A retry wakes at t=900 asking for its own 400ms: only 100ms remain.
        assertEquals(100L, b.clampStepMs(400L, 0L, 900L))
        assertEquals(0L, b.clampStepMs(400L, 0L, 1_200L))
        assertEquals(400L, b.clampStepMs(400L, 0L, 100L))
        assertEquals(0L, b.clampStepMs(-5L, 0L, 100L))
    }

    @Test
    fun `queue wait and drain consume the same deadline`() {
        val b = ExecutionBudget(totalMs = 600L, queueWaitMs = 250L)
        val queued = b.clampStepMs(b.queueWaitMs, 0L, 0L)
        assertEquals(250L, queued)
        val afterQueue = 250L
        assertEquals(350L, b.remainingMs(0L, afterQueue))
        val drain = b.clampStepMs(500L, 0L, afterQueue)
        assertEquals(350L, drain)
        assertEquals(0L, b.remainingMs(0L, afterQueue + drain))
    }

    @Test
    fun `forCommand lifts the policy value and keeps every other bound`() {
        val b = ExecutionBudget(
            idleMs = 800L,
            maxStdoutBytes = 1_024,
            maxStderrBytes = 2_048,
            maxProcesses = 7,
            queueWaitMs = 9_000L,
        )
        val quick = b.forCommand("ls -la /tmp")
        assertEquals(ShellTimeoutPolicy.QUICK_TIMEOUT_MS, quick.totalMs)
        assertEquals(800L, quick.idleMs!!)
        assertEquals(1_024, quick.maxStdoutBytes)
        assertEquals(2_048, quick.maxStderrBytes)
        assertEquals(7, quick.maxProcesses)
        assertEquals(9_000L, quick.queueWaitMs)
        assertEquals(ShellTimeoutPolicy.BUILD_TIMEOUT_MS, b.forCommand("cd /opt && make -j4").totalMs)
    }

    @Test
    fun `invalid budgets are rejected at construction`() {
        val bad = listOf(
            { ExecutionBudget(totalMs = 0L) },
            { ExecutionBudget(maxStdoutBytes = 0) },
            { ExecutionBudget(maxStderrBytes = -1) },
            { ExecutionBudget(maxProcesses = 0) },
            { ExecutionBudget(queueWaitMs = -1L) },
            { ExecutionBudget(idleMs = 0L) },
        )
        for (f in bad) {
            var threw = false
            try { f() } catch (_: IllegalArgumentException) { threw = true }
            assertTrue("invalid budget must be rejected", threw)
        }
    }

    @Test
    fun `the default budget mirrors the existing runtime constants`() {
        val d = ExecutionBudget.DEFAULT
        assertEquals(ShellTimeoutPolicy.DEFAULT_TIMEOUT_MS, d.totalMs)
        assertEquals(BoundedOutputAccumulator.DEFAULT_CAP_BYTES, d.maxStdoutBytes)
        assertEquals(BoundedOutputAccumulator.DEFAULT_CAP_BYTES, d.maxStderrBytes)
        assertEquals(4, d.maxProcesses)
        assertEquals(600_000L, d.queueWaitMs)
        assertTrue(d.idleMs == null)
    }
}
