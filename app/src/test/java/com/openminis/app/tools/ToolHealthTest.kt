package com.openminis.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch

class ToolHealthTest {

    @Test
    fun `a fresh ledger is empty`() {
        val h = ToolHealth()
        assertTrue(h.snapshot().isEmpty())
        assertEquals(0, h.totalCalls())
    }

    @Test
    fun `calls failures and durations aggregate per tool`() {
        val h = ToolHealth()
        h.record("file_read", true, 10)
        h.record("file_read", false, 30)
        h.record("file_read", true, 20)
        h.record("shell_execute", true, 100)
        val s = h.snapshot().associateBy { it.name }
        assertEquals(3, s.getValue("file_read").calls)
        assertEquals(1, s.getValue("file_read").failures)
        assertEquals(20L, s.getValue("file_read").avgMs)
        assertEquals(0.666, s.getValue("file_read").successRate, 0.01)
        assertEquals(1, s.getValue("shell_execute").calls)
        assertEquals(4, h.totalCalls())
    }

    @Test
    fun `cache hits do not inflate duration`() {
        val h = ToolHealth()
        h.record("file_read", true, 0, cached = true)
        h.record("file_read", true, 50, cached = false)
        val s = h.snapshot().single()
        assertEquals(2, s.calls)
        assertEquals(1, s.cacheHits)
        assertEquals(50L, s.totalMs)
        assertEquals(25L, s.avgMs)
    }

    @Test
    fun `worst puts the high-use failing tool first`() {
        val h = ToolHealth()
        repeat(5) { h.record("flaky", false, 10) }
        repeat(5) { h.record("steady", true, 10) }
        repeat(2) { h.record("rare", false, 10) }
        assertEquals("flaky", h.worst(minCalls = 3).first().name)
        assertEquals(2, h.worst(minCalls = 3).size)
    }

    @Test
    fun `p95 is bounded by the recorded samples`() {
        val h = ToolHealth()
        for (i in 1..20) h.record("x", true, i.toLong())
        val s = h.snapshot().single()
        assertTrue(s.p95Ms >= 19L)
        assertTrue(s.p95Ms <= 20L)
        assertEquals(20L, s.maxMs)
    }

    @Test
    fun `sample window is bounded`() {
        val h = ToolHealth(samplesPerTool = 5)
        for (i in 1..50) h.record("x", true, i.toLong())
        assertEquals(50, h.snapshot().single().calls)
        assertTrue(h.snapshot().single().p95Ms <= 50L)
    }

    @Test
    fun `ndjson has one line per tool`() {
        val h = ToolHealth()
        h.record("a", true, 1)
        h.record("b", false, 2)
        val lines = h.ndjson().trimEnd().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("\"tool\":\"a\""))
        assertTrue(lines[1].contains("\"success_rate\":0.000"))
    }

    @Test
    fun `concurrent records do not lose calls`() {
        val h = ToolHealth()
        val latch = CountDownLatch(16)
        repeat(16) {
            Thread {
                repeat(25) { h.record("x", true, 1) }
                latch.countDown()
            }.start()
        }
        latch.await()
        assertEquals(400, h.totalCalls())
        assertEquals(400, h.snapshot().single().calls)
    }

    @Test
    fun `clear resets the ledger`() {
        val h = ToolHealth()
        h.record("x", true, 1)
        h.clear()
        assertEquals(0, h.totalCalls())
    }
}
