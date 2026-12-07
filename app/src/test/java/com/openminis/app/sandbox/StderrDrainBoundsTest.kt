package com.openminis.app.sandbox

import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The old StderrDrain kept every line in a StringBuilder. These tests pin the
 * two things that fix must not break: a noisy writer still reaches EOF (the
 * drain never stops reading), and the retained bytes are bounded.
 */
class StderrDrainBoundsTest {

    private fun noisy(bytes: Int): Process =
        ProcessBuilder("sh", "-c", "head -c $bytes /dev/zero | tr '\\0' 'x' | fold -w 99 >&2; echo done")
            .redirectErrorStream(false)
            .start()

    @Test
    fun `an oversized stderr stream still reaches EOF while the tail is bounded`() {
        val total = 900_000
        val p = noisy(total)
        val drain = StderrDrain(p.errorStream, {}, capBytes = 4_096).start()
        val stdout = p.inputStream.bufferedReader().readText()
        assertTrue("the writer must not wedge on a full pipe", p.waitFor(10, TimeUnit.SECONDS))
        val kept = drain.finish(3_000)
        assertEquals("done\n", stdout)
        val stats = drain.stats()
        assertTrue("total bytes must be reported, got ${stats.totalBytes}", stats.totalBytes >= total)
        assertEquals(4_096, stats.keptBytes)
        assertTrue(stats.truncated)
        assertTrue(stats.droppedBytes > 0)
        assertTrue("the retained window is the tail", kept.isNotEmpty() && kept.all { it == 'x' || it == '\n' })
        assertTrue("far less than the stream is kept", kept.length < total / 2)
    }

    @Test
    fun `a small cap keeps exactly the last bytes plus a newline`() {
        val input = "0123456789\n".byteInputStream()
        val d = StderrDrain(input, {}, capBytes = 4).start()
        val kept = d.finish(2_000)
        assertEquals("789\n", kept)
        assertEquals(11L, d.stats().totalBytes)
        assertEquals(4, d.stats().keptBytes)
        assertTrue(d.stats().truncated)
    }

    @Test
    fun `proot debug lines are logged and excluded from the captured bytes`() {
        val logged = mutableListOf<String>()
        val input = "[native_offload] handler\nreal error\n".byteInputStream()
        val d = StderrDrain(input, logged::add, capBytes = 64).start()
        val kept = d.finish(2_000)
        assertEquals(listOf("[native_offload] handler"), logged)
        assertEquals("real error\n", kept)
        assertEquals(11L, d.stats().totalBytes)
        assertFalse(d.stats().truncated)
    }

    @Test
    fun `finish stays bounded on a writer that never closes`() {
        val p = ProcessBuilder("sh", "-c", "echo early >&2; sleep 30").redirectErrorStream(false).start()
        try {
            val d = StderrDrain(p.errorStream, {}, capBytes = 128).start()
            val t0 = System.nanoTime()
            val kept = d.finish(400)
            val ms = (System.nanoTime() - t0) / 1_000_000
            assertTrue("bounded wait, took ${ms}ms", ms < 3_000)
            assertEquals("early\n", kept)
        } finally {
            p.destroyForcibly()
        }
    }

    @Test
    fun `the default cap is the 512 KiB shared constant`() {
        val src = com.openminis.app.ProductionSources.read("sandbox/StderrDrain.kt")
        assertTrue(src.contains("BoundedOutputAccumulator.DEFAULT_CAP_BYTES"))
        assertTrue(src.contains("fun stats(): StreamStats"))
        assertFalse("no unbounded StringBuilder remains", src.contains("StringBuilder"))
    }
}
