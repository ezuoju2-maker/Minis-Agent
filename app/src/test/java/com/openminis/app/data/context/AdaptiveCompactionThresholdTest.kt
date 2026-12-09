package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdaptiveCompactionThresholdTest {

    @Test
    fun `the trigger is the window minus fixed reserves`() {
        val s = AdaptiveCompactionThreshold.suggest(
            window = 200_000,
            maxOutputTokens = 8_192,
            summaryReserve = 20_000,
            safetyMargin = 13_000,
        )
        assertEquals(41_192, s.reserves)
        assertEquals(158_808, s.trigger)
        assertEquals("reserves", s.clampedBy)
        assertTrue(s.ratio in 0.79..0.80)
    }

    @Test
    fun `a small window compacts early instead of waiting for 85 percent`() {
        val s = AdaptiveCompactionThreshold.suggest(window = 8_000)
        assertEquals(AdaptiveCompactionThreshold.MIN_TRIGGER, s.trigger)
        assertEquals("min-trigger", s.clampedBy)
        assertTrue(s.trigger < (8_000 * 0.85).toInt())
        assertTrue(s.ratio <= 0.5)
    }

    @Test
    fun `a huge window is clamped by the maximum ratio`() {
        val s = AdaptiveCompactionThreshold.suggest(window = 1_000_000)
        assertEquals(950_000, s.trigger)
        assertEquals("max-ratio", s.clampedBy)
        assertTrue(s.ratio in 0.949..0.951)
    }

    @Test
    fun `the effective percentage rises with the window`() {
        val small = AdaptiveCompactionThreshold.suggest(32_000)
        val medium = AdaptiveCompactionThreshold.suggest(200_000)
        val large = AdaptiveCompactionThreshold.suggest(1_000_000)
        assertTrue(small.ratio < medium.ratio)
        assertTrue(medium.ratio < large.ratio)
    }

    @Test
    fun `larger reserves move the trigger earlier`() {
        val a = AdaptiveCompactionThreshold.suggest(200_000, summaryReserve = 10_000)
        val b = AdaptiveCompactionThreshold.suggest(200_000, summaryReserve = 40_000)
        assertTrue(b.trigger < a.trigger)
    }

    @Test
    fun `trigger always leaves room inside the window`() {
        for (w in listOf(4_000, 8_000, 32_000, 128_000, 200_000, 1_000_000)) {
            val s = AdaptiveCompactionThreshold.suggest(w)
            assertTrue("window=$w trigger=${s.trigger}", s.trigger > 0)
            assertTrue("window=$w trigger=${s.trigger}", s.trigger <= w)
            assertTrue("window=$w trigger=${s.trigger}", s.ratio <= AdaptiveCompactionThreshold.MAX_RATIO + 1e-9)
        }
    }

    @Test
    fun `compare diagnoses a policy that fires too late`() {
        val s = AdaptiveCompactionThreshold.suggest(200_000)
        val policy = (200_000 * 0.95).toInt()
        assertTrue(AdaptiveCompactionThreshold.compare(policy, s).startsWith("too-late-by-"))
        assertEquals("aligned", AdaptiveCompactionThreshold.compare(s.trigger, s))
    }

    @Test
    fun `compare diagnoses a policy that fires too early`() {
        val s = AdaptiveCompactionThreshold.suggest(200_000)
        val policy = 20_000
        assertTrue(AdaptiveCompactionThreshold.compare(policy, s).startsWith("too-early-by-"))
    }

    @Test
    fun `line is one parseable NDJSON object`() {
        val s = AdaptiveCompactionThreshold.suggest(200_000)
        val line = AdaptiveCompactionThreshold.line(9, 158_808, s)
        assertTrue(line.startsWith("{") && line.endsWith("}"))
        assertFalse(line.contains("\n"))
        val json = org.json.JSONObject(line)
        assertEquals(200_000, json.getInt("window"))
        assertEquals(158_808, json.getInt("adaptive"))
        assertEquals("aligned", json.getString("diagnosis"))
    }

    @Test
    fun `a non-positive window is rejected`() {
        try {
            AdaptiveCompactionThreshold.suggest(0)
            org.junit.Assert.fail("window = 0 must be rejected")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message?.isNotBlank() == true)
        }
    }
}
