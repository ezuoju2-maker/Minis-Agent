package com.openminis.app.sandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedOutputAccumulatorTest {

    @Test
    fun `small output is returned verbatim and not marked truncated`() {
        val a = BoundedOutputAccumulator(64)
        a.append("line one\n")
        a.append("line two\n")
        assertEquals("line one\nline two\n", a.text())
        val s = a.stats()
        assertEquals(18L, s.totalBytes)
        assertEquals(18, s.keptBytes)
        assertFalse(s.truncated)
        assertEquals(0L, s.droppedBytes)
    }

    @Test
    fun `overflow keeps the tail and reports every byte`() {
        val a = BoundedOutputAccumulator(8)
        a.append("abcdefghij")
        assertEquals("cdefghij", a.text())
        val s = a.stats()
        assertEquals(10L, s.totalBytes)
        assertEquals(8, s.keptBytes)
        assertEquals(2L, s.droppedBytes)
        assertTrue(s.truncated)
        assertEquals(8, s.capBytes)
    }

    @Test
    fun `a single append larger than the cap keeps only the last bytes`() {
        val a = BoundedOutputAccumulator(4)
        a.append("0123456789")
        assertEquals("6789", a.text())
        assertEquals(10L, a.stats().totalBytes)
        assertEquals(4, a.stats().keptBytes)
    }

    @Test
    fun `the ring wraps repeatedly without losing the most recent bytes`() {
        val a = BoundedOutputAccumulator(5)
        repeat(20) { i -> a.append(i.toString()) }
        // The last chunks are "1819" preceded by the tail of "17".
        val last = a.text()
        assertTrue("tail must end with the last chunk, got $last", last.endsWith("1819") || last.endsWith("19"))
        assertEquals(5, a.stats().keptBytes)
        assertTrue(a.stats().truncated)
    }

    @Test
    fun `draining continues after the cap instead of stopping the writer`() {
        val a = BoundedOutputAccumulator(16)
        repeat(100) { a.append("xxxx") }
        assertEquals(400L, a.stats().totalBytes)
        assertEquals(16, a.stats().keptBytes)
        assertEquals("xxxxxxxxxxxxxxxx", a.text())
    }

    @Test
    fun `a cut UTF-8 sequence at the window start is skipped not replaced`() {
        val a = BoundedOutputAccumulator(2)
        a.append("\u4e2d") // E4 B8 AD -> the window keeps B8 AD, both continuation bytes
        assertEquals("", a.text())
        val a2 = BoundedOutputAccumulator(4)
        a2.append("B\u4e2d")
        assertEquals("B\u4e2d", a2.text())
    }

    @Test
    fun `empty appends and out of range offsets never throw inside a drain`() {
        val a = BoundedOutputAccumulator(8)
        a.append(ByteArray(0))
        a.append("abc".toByteArray(), offset = 99, length = 5)
        a.append("ok".toByteArray(), offset = 1, length = 1)
        assertEquals("k", a.text())
        assertEquals(1L, a.stats().totalBytes)
    }

    @Test
    fun `clear resets totals and the window`() {
        val a = BoundedOutputAccumulator(4)
        a.append("abcdef")
        a.clear()
        assertEquals("", a.text())
        assertEquals(0L, a.stats().totalBytes)
        assertFalse(a.stats().truncated)
        a.append("z")
        assertEquals("z", a.text())
    }

    @Test
    fun `concurrent appends keep the total exact`() {
        val a = BoundedOutputAccumulator(1024)
        val threads = (0 until 6).map { t ->
            Thread { repeat(200) { a.append("x") } }
        }
        threads.forEach { it.start() }
        threads.forEach { it.join() }
        assertEquals(1200L, a.stats().totalBytes)
        assertEquals(1024, a.stats().keptBytes)
        assertTrue(a.stats().truncated)
    }

    @Test
    fun `a non positive cap is rejected`() {
        var threw = false
        try { BoundedOutputAccumulator(0) } catch (_: IllegalArgumentException) { threw = true }
        assertTrue(threw)
    }
}
