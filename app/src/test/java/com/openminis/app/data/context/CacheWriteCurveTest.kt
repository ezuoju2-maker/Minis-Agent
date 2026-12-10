package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

/** A long run must show its cache-write curve, not just a healthy average. */
class CacheWriteCurveTest {

    private fun healthy(seed: Long, steps: Int = 177): List<CacheWriteCurve.Point> {
        val rnd = Random(seed)
        return (0 until steps).map { step ->
            CacheWriteCurve.Point(
                step = step,
                cacheWrite = if (step == 0) 30_000L else 100L + rnd.nextInt(400),
                cacheRead = 30_000L + step * 120L,
            )
        }
    }

    @Test
    fun `a 177-step cached run has a flat write curve`() {
        val v = CacheWriteCurve.verify(healthy(20261210L))
        assertEquals(177, v.steps)
        assertEquals(30_000L, v.firstWrite)
        assertEquals(0, v.stairSteps)
        assertEquals(0, v.readDropoutSteps)
        assertTrue(v.reasons.toString(), v.valid)
    }

    @Test
    fun `thirty seeded healthy replays are all accepted`() {
        repeat(30) { i ->
            val v = CacheWriteCurve.verify(healthy(7000L + i, steps = 40 + i * 4))
            assertTrue("seed $i: ${v.reasons}", v.valid)
        }
    }

    @Test
    fun `a sliding stub boundary produces a write staircase`() {
        val points = healthy(1L).map { p ->
            if (p.step >= 7) p.copy(cacheWrite = 30_000L + (p.step - 6) * 1_500L) else p
        }
        val v = CacheWriteCurve.verify(points)
        assertFalse(v.valid)
        assertTrue(v.stairSteps > 0)
        assertTrue(v.reasons.any { it.startsWith("cache-write-staircase") })
        assertTrue(v.maxWrite > v.firstWrite * 2)
    }

    @Test
    fun `a cache read dropout is detected`() {
        val points = healthy(2L).map { p ->
            if (p.step >= 20) p.copy(cacheRead = 0L) else p
        }
        val v = CacheWriteCurve.verify(points)
        assertFalse(v.valid)
        assertTrue(v.readDropoutSteps >= 3)
        assertTrue(v.reasons.any { it.startsWith("cache-read-dropout") })
    }

    @Test
    fun `prefix invalidation is named explicitly`() {
        val points = healthy(3L).map { p ->
            if (p.step == 40) p.copy(invalidatedTokens = 48_000L) else p
        }
        val v = CacheWriteCurve.verify(points)
        assertFalse(v.valid)
        assertEquals(48_000L, v.invalidatedTokens)
        assertTrue(v.reasons.contains("prefix-invalidated:48000"))
    }

    @Test
    fun `duplicate steps and negative usage are rejected`() {
        val dup = healthy(4L, 20).toMutableList()
        dup.add(5, dup[5])
        val v = CacheWriteCurve.verify(dup)
        assertFalse(v.valid)
        assertTrue(v.reasons.any { it.startsWith("duplicate-or-descending-step") })

        val negative = healthy(5L, 20).mapIndexed { i, p ->
            if (i == 3) p.copy(cacheWrite = -1L) else p
        }
        assertFalse(CacheWriteCurve.verify(negative).valid)
    }

    @Test
    fun `an empty recording has an explicit reason`() {
        val v = CacheWriteCurve.verify(emptyList())
        assertFalse(v.valid)
        assertEquals(0, v.steps)
        assertTrue(v.reasons.contains("no-points"))
    }

    @Test
    fun `the verdict line is bounded NDJSON`() {
        val line = CacheWriteCurve.line(CacheWriteCurve.verify(healthy(9L)))
        assertTrue(line.startsWith("{\"event\":\"ctx-cache-curve\""))
        assertTrue(line.contains("\"steps\":177"))
        assertTrue(line.contains("\"valid\":true"))
        assertTrue(line.contains("\"reasons\":\"\""))
        assertFalse(line.contains("\n"))
        assertEquals(1, line.count { it == '{' })
    }

    @Test
    fun `all four fault families are caught in one replay matrix`() {
        val base = healthy(11L)
        val faults = listOf(
            base.map { if (it.step >= 7) it.copy(cacheWrite = 90_000L) else it },
            base.map { if (it.step >= 7) it.copy(cacheRead = 0L) else it },
            base.map { if (it.step == 30) it.copy(invalidatedTokens = 1L) else it },
            (base + base[10]).sortedBy { it.step },
        )
        faults.forEachIndexed { i, points ->
            assertFalse("fault family $i was missed", CacheWriteCurve.verify(points).valid)
        }
    }
}
