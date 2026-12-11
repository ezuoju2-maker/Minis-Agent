package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextTokenAccountTest {

    @Test
    fun `absent usage is reported as missing, never as a zero-cost reported turn`() {
        val a = ContextTokenAccount()
        val e = a.record(
            turn = 1, input = 0, output = 0, cacheRead = 0, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.MISSING,
            estimatedInputTokens = 8_192L,
        )
        assertEquals(ContextTokenAccount.UsageBasis.MISSING, e.usageBasis)
        assertEquals(8_192L, e.estimatedInputTokens)
        assertEquals(1, e.usageMissingStreak)
        assertFalse(e.conservative)
        val line = a.line(e)
        assertTrue(line.contains("\"usage_basis\":\"missing\""))
        assertTrue(line.contains("\"estimated_input\":8192"))
        assertTrue(line.contains("\"usage_missing_streak\":1"))
    }

    @Test
    fun `two consecutive missing turns trip conservative mode`() {
        val a = ContextTokenAccount()
        a.record(turn = 1, input = 0, output = 0, cacheRead = 0, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.MISSING, estimatedInputTokens = 4_000L)
        val second = a.record(turn = 2, input = 0, output = 0, cacheRead = 0, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.MISSING, estimatedInputTokens = 4_000L)
        assertEquals(2, second.usageMissingStreak)
        assertTrue(second.conservative)
        val third = a.record(turn = 3, input = 7_611, output = 120,
            cacheRead = 7_424, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.REPORTED)
        assertEquals(0, third.usageMissingStreak)
        assertTrue(third.conservative)
        a.resetConservative()
        val fourth = a.record(turn = 4, input = 100, output = 10,
            cacheRead = 0, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.REPORTED)
        assertFalse(fourth.conservative)
    }

    @Test
    fun `a reported turn can be reconciled against the local estimate`() {
        val a = ContextTokenAccount()
        val e = a.record(turn = 1, input = 7_611, output = 120,
            cacheRead = 7_424, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.REPORTED,
            estimatedInputTokens = 8_000L)
        assertEquals(389L, e.estimateError)
        assertEquals(0L, e.estimatedInputTokens)
        assertEquals(7_611L + 120L + 7_424L, e.billed)
    }

    @Test
    fun `ndjson round trip keeps the basis, streak and conservative flag`() {
        val a = ContextTokenAccount()
        a.record(turn = 1, input = 0, output = 0, cacheRead = 0, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.MISSING, estimatedInputTokens = 9_000L)
        a.record(turn = 2, input = 0, output = 0, cacheRead = 0, cacheWrite = 0,
            usageBasis = ContextTokenAccount.UsageBasis.MISSING, estimatedInputTokens = 9_000L)
        val b = ContextTokenAccount()
        assertEquals(2, b.loadJsonl(a.toJsonl()))
        assertEquals(ContextTokenAccount.UsageBasis.MISSING, b.snapshot()[0].usageBasis)
        assertEquals(2, b.snapshot()[1].usageMissingStreak)
        assertTrue(b.snapshot()[1].conservative)
        assertTrue(a.diff(b).isEmpty())
    }
}
