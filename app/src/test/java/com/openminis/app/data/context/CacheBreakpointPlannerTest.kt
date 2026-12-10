package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class CacheBreakpointPlannerTest {

    private fun frozen(id: String, tokens: Int) =
        CacheBreakpointPlanner.Segment(id, tokens, frozen = true, volatile = false)
    private fun tail() =
        CacheBreakpointPlanner.Segment("dynamic-tail", 0, frozen = false, volatile = true)

    @Test
    fun `a long stable prefix earns two aligned breakpoints`() {
        val p = CacheBreakpointPlanner.plan(
            listOf(frozen("system", 2_048), frozen("tools", 2_048), tail()),
            maxBreakpoints = 2,
        )
        assertTrue(p.eligible)
        assertEquals(2, p.count)
        assertEquals("ok", p.diagnosis)
        assertTrue(p.dynamicTailOnly)
        assertEquals(2_048, p.breakpoints[0].tokensBefore)
        assertEquals(4_096, p.breakpoints[1].tokensBefore)
        assertTrue(p.breakpoints.all { it.tokensBefore % CacheBreakpointPlanner.BLOCK_ALIGNMENT_TOKENS == 0 })
    }

    @Test
    fun `breakpoints are capped at four even when asked for more`() {
        val segs = (1..9).map { frozen("s$it", 1_024) } + tail()
        val p = CacheBreakpointPlanner.plan(segs, maxBreakpoints = 99)
        assertEquals(CacheBreakpointPlanner.HARD_MAX_BREAKPOINTS, p.count)
        assertTrue(p.eligible)
        assertTrue(p.breakpoints.map { it.tokensBefore }.zipWithNext().all { it.first < it.second })
    }

    @Test
    fun `a volatile fragment inside the frozen prefix yields zero breakpoints`() {
        val p = CacheBreakpointPlanner.plan(
            listOf(
                frozen("system", 2_048),
                CacheBreakpointPlanner.Segment("timestamp", 64, frozen = true, volatile = true),
                frozen("tools", 2_048),
                tail(),
            ),
        )
        assertFalse(p.eligible)
        assertEquals(0, p.count)
        assertEquals("volatile-inside-frozen-prefix", p.diagnosis)
        assertFalse(p.dynamicTailOnly)
    }

    @Test
    fun `a frozen prefix below the minimum block is not eligible`() {
        val p = CacheBreakpointPlanner.planForPrefix(frozenChars = 2_000, volatileInPrefix = 0, stable = true)
        assertFalse(p.eligible)
        assertEquals(0, p.count)
        assertEquals("frozen-prefix-too-short", p.diagnosis)
        assertEquals(500, p.frozenPrefixTokens)
    }

    @Test
    fun `an unstable prefix is never eligible`() {
        val p = CacheBreakpointPlanner.planForPrefix(frozenChars = 32_000, volatileInPrefix = 0, stable = false)
        assertFalse(p.eligible)
        assertEquals(0, p.count)
    }

    @Test
    fun `the loop entry point accepts a normal stable prefix`() {
        val p = CacheBreakpointPlanner.planForPrefix(frozenChars = 32_000, volatileInPrefix = 0, stable = true)
        assertTrue(p.eligible)
        assertTrue(p.dynamicTailOnly)
        assertEquals(1, p.count)
        assertEquals(8_000, p.frozenPrefixTokens)
    }

    @Test
    fun `a volatile-in-prefix signal blocks the loop plan`() {
        val p = CacheBreakpointPlanner.planForPrefix(frozenChars = 32_000, volatileInPrefix = 2, stable = true)
        assertFalse(p.eligible)
        assertEquals(0, p.count)
        assertEquals("volatile-inside-frozen-prefix", p.diagnosis)
    }

    @Test
    fun `1000 random segment lists never place a breakpoint in a volatile prefix`() {
        val rnd = Random(20261210L)
        var violations = 0
        var eligible = 0
        for (run in 0 until 1_000) {
            val segs = ArrayList<CacheBreakpointPlanner.Segment>(7)
            val count = 1 + rnd.nextInt(6)
            for (i in 0 until count) {
                val vol = rnd.nextInt(7) == 0
                segs.add(
                    CacheBreakpointPlanner.Segment(
                        "s$i", 256 + rnd.nextInt(4_096), frozen = true, volatile = vol,
                    ),
                )
            }
            segs.add(tail())
            val p = CacheBreakpointPlanner.plan(segs, rnd.nextInt(9))
            if (p.eligible) eligible++
            if (p.count > CacheBreakpointPlanner.HARD_MAX_BREAKPOINTS) violations++
            if (p.eligible && !p.dynamicTailOnly) violations++
            if (p.eligible && p.diagnosis != "ok") violations++
            if (p.breakpoints.any { it.reason != "frozen-prefix-tail" }) violations++
            if (p.breakpoints.zipWithNext().any { it.first.tokensBefore >= it.second.tokensBefore }) violations++
        }
        assertEquals("no illegal breakpoint placement", 0, violations)
        assertTrue("some random cases must be eligible", eligible > 100)
    }

    @Test
    fun `the plan line is parseable NDJSON`() {
        val p = CacheBreakpointPlanner.plan(
            listOf(frozen("system", 2_048), frozen("tools", 2_048), tail()),
        )
        val o = org.json.JSONObject(CacheBreakpointPlanner.line(p))
        assertEquals("ctx-cache-breakpoint", o.getString("event"))
        assertEquals("board02-2", o.getString("policy_version"))
        assertEquals(2, o.getInt("cache_control_breakpoints"))
        assertTrue(o.getBoolean("eligible"))
        assertTrue(o.getBoolean("dynamic_tail_only"))
        assertFalse(o.getBoolean("breakpoint_in_volatile"))
        assertEquals("ok", o.getString("diagnosis"))
    }
}
