package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** A dropped stream's missing usage is not evidence of a broken prefix. */
class CacheHitLedgerNoUsageTest {

    @Test
    fun `a missing usage line does not enter the rolling mean`() {
        val l = CacheHitLedger(window = 3)
        val first = l.record(0, 1_000, 9_000, 0)
        assertEquals(0.9, first.rollingHitRate, 0.0001)

        val missing = l.record(1, 0, 0, 0)
        assertEquals("no-usage", missing.diagnosis)
        assertTrue(missing.usageMissing)
        assertEquals(0.9, missing.rollingHitRate, 0.0001)

        val after = l.record(2, 1_000, 9_000, 0)
        assertEquals(0.9, after.rollingHitRate, 0.0001)
        assertEquals(3, l.sampleCount)
    }

    @Test
    fun `a missing usage line does not advance the low-hit streak`() {
        val l = CacheHitLedger(window = 4)
        assertEquals(1, l.record(0, 9_000, 1_000, 0).lowStreak)
        val missing = l.record(1, 0, 0, 0)
        assertEquals(1, missing.lowStreak)
        assertEquals(2, l.record(2, 9_000, 1_000, 0).lowStreak)
        assertEquals(0, l.record(3, 1_000, 9_000, 0).lowStreak)
    }

    @Test
    fun `an interrupted run cannot fabricate a sustained-low-hit diagnosis`() {
        val l = CacheHitLedger(window = 4)
        l.record(0, 9_000, 1_000, 0)
        l.record(1, 9_000, 1_000, 0)
        repeat(5) { l.record(2 + it, 0, 0, 0) }
        val recovered = l.record(7, 1_000, 9_000, 0)
        assertEquals("healthy", recovered.diagnosis)
        assertEquals(0, recovered.lowStreak)
    }

    @Test
    fun `a provider that reports tokens but no cache is still named`() {
        val s = CacheHitLedger().record(0, 5_000, 0, 0)
        assertFalse(s.usageMissing)
        assertEquals("cache-not-reported", s.diagnosis)
        assertEquals(1, s.lowStreak)
    }

    @Test
    fun `the line marks the missing usage without breaking the JSON shape`() {
        val l = CacheHitLedger()
        val line = l.line(l.record(4, 0, 0, 0))
        assertTrue(line.contains("\"usage_missing\":true"))
        assertTrue(line.contains("\"diagnosis\":\"no-usage\""))
        assertEquals(1, line.count { it == '{' })
        assertFalse(line.contains("\n"))
    }

    @Test
    fun `reported turns still carry usage_missing false`() {
        val line = CacheHitLedger().line(CacheHitLedger().record(0, 1_000, 9_000, 0))
        assertTrue(line.contains("\"usage_missing\":false"))
    }
}
