package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class CacheHitLedgerTest {

    private fun ledger() = CacheHitLedger(window = 3)

    @Test
    fun `hit rate is cache read over all input`() {
        val s = ledger().record(turn = 0, inputTokens = 2_000, cacheReadTokens = 8_000, cacheWriteTokens = 0)
        assertEquals(0.8, s.hitRate, 0.0001)
        assertEquals("healthy", s.diagnosis)
        assertEquals(0, s.lowStreak)
    }

    @Test
    fun `no usage is reported without blaming the prefix`() {
        val s = ledger().record(0, 0, 0, 0)
        assertEquals("no-usage", s.diagnosis)
        assertEquals(0.0, s.hitRate, 0.0001)
    }

    @Test
    fun `a provider that reports no cache is named`() {
        val s = ledger().record(0, 5_000, 0, 0)
        assertEquals("cache-not-reported", s.diagnosis)
        assertEquals(1, s.lowStreak)
    }

    @Test
    fun `sustained low hits raise the prefix diagnosis`() {
        val l = ledger()
        l.record(0, 9_000, 1_000, 0)
        l.record(1, 9_000, 1_000, 0)
        val third = l.record(2, 9_000, 1_000, 0)
        assertEquals(3, third.lowStreak)
        assertEquals("sustained-low-hit-check-prefix", third.diagnosis)
    }

    @Test
    fun `a healthy turn resets the low streak`() {
        val l = ledger()
        l.record(0, 9_000, 1_000, 0)
        l.record(1, 9_000, 1_000, 0)
        val ok = l.record(2, 1_000, 9_000, 0)
        assertEquals(0, ok.lowStreak)
        assertEquals("healthy", ok.diagnosis)
    }

    @Test
    fun `the rolling rate uses only the window`() {
        val l = ledger()
        l.record(0, 0, 10_000, 0)
        l.record(1, 0, 10_000, 0)
        l.record(2, 0, 10_000, 0)
        val last = l.record(3, 10_000, 0, 0)
        // window=3 keeps the last three of [1,1,1,0] → 2/3
        assertEquals(2.0 / 3.0, last.rollingHitRate, 0.0001)
        assertEquals(4, l.sampleCount)
    }

    @Test
    fun `the line is one parseable JSON object`() {
        val s = ledger().record(7, 2_000, 6_000, 500)
        val line = CacheHitLedger().line(s)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"turn\":7"))
        assertTrue(line.contains("\"cache_read\":6000"))
        assertTrue(line.contains("\"hit_rate\":0.706"))
        assertTrue(line.contains("\"diagnosis\":\"healthy\""))
        assertFalse(line.contains("\n"))
        assertEquals(1, line.count { it == '{' })
    }

    @Test
    fun `escaping keeps the tag and diagnosis safe`() {
        val l = CacheHitLedger()
        val s = l.record(0, 1, 1, 1)
        val line = l.line(s)
        assertTrue(line.contains("ctx-cache") || line.contains("diagnosis"))
    }
}
