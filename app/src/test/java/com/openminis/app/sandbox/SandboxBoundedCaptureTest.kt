package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The board-13 fresh-stdout path must bound bytes WHILE they arrive. This
 * replays the read loop's contract without an Android process.
 */
class SandboxBoundedCaptureTest {

    @Test
    fun `a noisy writer cannot grow the captured string`() {
        val acc = BoundedOutputAccumulator(capBytes = 1024)
        repeat(200) { i -> acc.append("line-$i " + "x".repeat(200) + "\n") }
        val stats = acc.stats()
        assertTrue(stats.truncated)
        assertEquals(1024, stats.keptBytes)
        assertTrue(stats.totalBytes > 1024L)
        assertEquals(stats.totalBytes - stats.keptBytes, stats.droppedBytes)
        assertTrue(acc.text().toByteArray(Charsets.UTF_8).size <= 1024)
    }

    @Test
    fun `the retained window is the tail`() {
        val acc = BoundedOutputAccumulator(capBytes = 64)
        acc.append("HEAD".repeat(40))
        acc.append("TAIL-MARKER")
        assertTrue(acc.text().contains("TAIL-MARKER"))
    }

    @Test
    fun `a cut multibyte character does not throw or emit noise`() {
        val acc = BoundedOutputAccumulator(capBytes = 8)
        acc.append("你好世界".toByteArray(Charsets.UTF_8))
        val text = acc.text()
        assertTrue(text.isNotEmpty())
        assertTrue(text.all { it != '\ufffd' })
    }

    @Test
    fun `default cap matches the audit line contract`() {
        assertEquals(512 * 1024, BoundedOutputAccumulator.DEFAULT_CAP_BYTES)
        assertEquals(
            BoundedOutputAccumulator.DEFAULT_CAP_BYTES,
            ExecutionBudget.DEFAULT.maxStdoutBytes,
        )
    }

    @Test
    fun `one deadline is shared by queue wait and command`() {
        val budget = ExecutionBudget(totalMs = 1_000L)
        val start = 10_000L
        assertEquals(1_000L, budget.remainingMs(start, start))
        assertEquals(700L, budget.remainingMs(start, start + 300L))
        assertEquals(700L, budget.clampStepMs(1_000L, start, start + 300L))
        assertEquals(0L, budget.clampStepMs(5_000L, start, start + 1_500L))
        assertTrue(budget.expired(start, start + 1_000L))
    }

    @Test
    fun `forCommand lifts the per command timeout without new policy logic`() {
        val b = ExecutionBudget.DEFAULT.forCommand("echo hello")
        assertTrue(b.totalMs > 0L)
        assertEquals(ShellTimeoutPolicy.forCommand("echo hello"), b.totalMs)
    }
}
