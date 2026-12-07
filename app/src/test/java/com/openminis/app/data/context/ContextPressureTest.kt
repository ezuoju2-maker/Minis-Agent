package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextPressureTest {

    private val base = ContextPressure.Limits(maxLines = 240, maxChars = 40_000)

    @Test
    fun `no pressure keeps the per-tool cap`() {
        assertEquals(base, ContextPressure.scale(0.0, base))
        assertEquals(base, ContextPressure.scale(0.30, base))
        assertEquals("roomy", ContextPressure.band(0.30))
    }

    @Test
    fun `caps shrink in four bands`() {
        assertEquals(1.0, ContextPressure.factor(0.54), 0.0001)
        assertEquals(0.75, ContextPressure.factor(0.55), 0.0001)
        assertEquals(0.55, ContextPressure.factor(0.70), 0.0001)
        assertEquals(0.40, ContextPressure.factor(0.85), 0.0001)
        assertEquals("warm", ContextPressure.band(0.60))
        assertEquals("tight", ContextPressure.band(0.75))
        assertEquals("critical", ContextPressure.band(0.90))
    }

    @Test
    fun `critical pressure cuts a large shell result hard`() {
        val s = ContextPressure.scale(0.92, base)
        assertEquals(96, s.maxLines)
        assertEquals(16_000, s.maxChars)
        assertTrue(s.maxChars < base.maxChars)
    }

    @Test
    fun `error results are never tightened`() {
        assertEquals(base, ContextPressure.scale(0.99, base, isError = true))
    }

    @Test
    fun `small caps keep a usable floor`() {
        val tiny = ContextPressure.Limits(maxLines = 10, maxChars = 500)
        val s = ContextPressure.scale(0.95, tiny)
        assertEquals(ContextPressure.MIN_LINES, s.maxLines)
        assertEquals(ContextPressure.MIN_CHARS, s.maxChars)
    }

    @Test
    fun `bad ratios fall back to the full cap`() {
        assertEquals(base, ContextPressure.scale(Double.NaN, base))
        assertEquals(base, ContextPressure.scale(Double.POSITIVE_INFINITY, base))
        assertEquals(base, ContextPressure.scale(-1.0, base))
    }
}
