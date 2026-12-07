package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SamplingPolicyTest {

    @Test
    fun `always on keeps every trace`() {
        for (id in listOf("", "a", "0".repeat(32))) {
            assertTrue(SamplingPolicy.ALWAYS_ON.shouldSample(id))
        }
        assertTrue(SamplingPolicy.ALWAYS_ON.sampledFlag)
    }

    @Test
    fun `always off keeps nothing`() {
        for (id in listOf("", "a", "0".repeat(32))) {
            assertFalse(SamplingPolicy.ALWAYS_OFF.shouldSample(id))
        }
        assertFalse(SamplingPolicy.ALWAYS_OFF.sampledFlag)
    }

    @Test
    fun `the decision is stable for one trace id`() {
        val policy = SamplingPolicy.ratio(0.5)
        val first = policy.shouldSample("session-42")
        repeat(100) { assertEquals(first, policy.shouldSample("session-42")) }
    }

    @Test
    fun `ratio is a real ratio not a per event coin flip`() {
        val ids = (0 until 500).map { "trace-$it" }
        for (ratio in listOf(0.1, 0.25, 0.5, 0.75, 0.9)) {
            val kept = ids.count { SamplingPolicy.ratio(ratio).shouldSample(it) }
            val expected = (500 * ratio).toInt()
            assertTrue("ratio=$ratio kept=$kept expected≈$expected",
                kept in (expected - 60)..(expected + 60))
        }
    }

    @Test
    fun `out of range ratios are clamped`() {
        assertTrue(SamplingPolicy.ratio(2.0).shouldSample("x"))
        assertFalse(SamplingPolicy.ratio(-1.0).shouldSample("x"))
        assertEquals(1.0, SamplingPolicy.ratio(2.0).ratio, 0.0)
        assertEquals(0.0, SamplingPolicy.ratio(-1.0).ratio, 0.0)
    }

    @Test
    fun `salt changes which sessions are sampled`() {
        val a = SamplingPolicy.ratio(0.5, "minis")
        val b = SamplingPolicy.ratio(0.5, "other")
        val changed = (0 until 50).count { i ->
            a.shouldSample("trace-$i") != b.shouldSample("trace-$i")
        }
        assertTrue("salt had no effect", changed > 5)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `NaN is rejected`() {
        // coerceIn(NaN) yields NaN, so the constructor must reject it too.
        SamplingPolicy.ratio(Double.NaN)
    }
}
