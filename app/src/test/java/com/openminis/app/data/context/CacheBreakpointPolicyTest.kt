package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Model tiers and wire breakpoint legality must be evidence, not prose. */
class CacheBreakpointPolicyTest {

    private fun bp(id: String, tokens: Int, frozen: Boolean = true, volatile: Boolean = false) =
        CacheBreakpointPolicy.Breakpoint(id, tokens, frozen, volatile)

    @Test
    fun `model tiers follow the documented minimum cacheable length`() {
        val cases = listOf(
            "claude-opus-4-5-20260101" to 4_096,
            "claude-opus-4-6" to 4_096,
            "claude-opus-4.5" to 4_096,
            "claude-haiku-4-5" to 4_096,
            "claude-opus-4-7" to 4_096,
            "claude-fable-5" to 512,
            "claude-sonnet-4-6" to 1_024,
            "claude-opus-4-1" to 1_024,
            "some-relay-model" to 1_024,
            "" to 1_024,
        )
        for ((id, expected) in cases) {
            assertEquals("model $id", expected, CacheBreakpointPolicy.minCacheableTokens(id))
        }
        assertEquals(1_024, CacheBreakpointPolicy.minCacheableTokens(null))
    }

    @Test
    fun `a legal frozen prefix passes verification`() {
        val v = CacheBreakpointPolicy.verify(
            listOf(bp("system", 1_024), bp("tools", 2_048)),
            minTokens = 1_024,
        )
        assertTrue(v.reasons.toString(), v.valid)
        assertEquals(2_048, v.frozenPrefixTokens)
        assertTrue(v.stablePrefix)
    }

    @Test
    fun `a 4096-token model rejects a 1024-token frozen prefix`() {
        val v = CacheBreakpointPolicy.verify(listOf(bp("system", 1_024)), minTokens = 4_096)
        assertFalse(v.valid)
        assertTrue(v.reasons.any { it.startsWith("frozen-prefix-below-min") })
    }

    @Test
    fun `the breakpoint cap and volatile placement are enforced`() {
        val tooMany = (1..5).map { bp("s$it", it * 1_024) }
        val v = CacheBreakpointPolicy.verify(tooMany, minTokens = 512)
        assertFalse(v.valid)
        assertTrue(v.reasons.any { it.startsWith("too-many-breakpoints") })

        val volatile = CacheBreakpointPolicy.verify(
            listOf(bp("system", 1_024), bp("timestamp", 2_048, volatile = true)),
            minTokens = 512,
        )
        assertFalse(volatile.valid)
        assertTrue(volatile.reasons.contains("breakpoint-in-volatile"))
    }

    @Test
    fun `a frozen breakpoint that disappears is reported as a moved prefix`() {
        val v = CacheBreakpointPolicy.verify(
            listOf(bp("seg-2", 2_048)),
            minTokens = 1_024,
            previousFrozenIds = setOf("seg-0"),
        )
        assertFalse(v.valid)
        assertFalse(v.stablePrefix)
        assertTrue(v.reasons.contains("frozen-breakpoints-moved"))
    }

    @Test
    fun `frozen breakpoints that only grow stay stable`() {
        val v = CacheBreakpointPolicy.verify(
            listOf(bp("seg-0", 1_024), bp("seg-2", 2_048)),
            minTokens = 1_024,
            previousFrozenIds = setOf("seg-0"),
        )
        assertTrue(v.reasons.toString(), v.valid)
        assertTrue(v.stablePrefix)
    }

    @Test
    fun `non-monotonic token positions are rejected`() {
        val v = CacheBreakpointPolicy.verify(
            listOf(bp("a", 2_048), bp("b", 1_024)),
            minTokens = 512,
        )
        assertFalse(v.valid)
        assertTrue(v.reasons.any { it.startsWith("non-monotonic") })
    }

    @Test
    fun `a planner result obeys the model tier end to end`() {
        val min = CacheBreakpointPolicy.minCacheableTokens("claude-opus-4-6")
        val plan = CacheBreakpointPlanner.planForPrefix(
            frozenChars = 20_000,
            volatileInPrefix = 0,
            stable = true,
            minFrozenTokens = min,
        )
        val v = CacheBreakpointPolicy.verify(
            CacheBreakpointPolicy.fromPlan(plan),
            minTokens = min,
        )
        assertEquals(4_096, min)
        assertTrue("plan=${plan.diagnosis}", plan.eligible)
        assertTrue("verdict=${v.reasons}", v.valid)
    }

    @Test
    fun `a too-short prefix produces no breakpoints and a named diagnosis`() {
        val plan = CacheBreakpointPlanner.planForPrefix(
            frozenChars = 800,
            volatileInPrefix = 0,
            stable = true,
            minFrozenTokens = 4_096,
        )
        assertFalse(plan.eligible)
        assertEquals("frozen-prefix-too-short", plan.diagnosis)
        val v = CacheBreakpointPolicy.verify(
            CacheBreakpointPolicy.fromPlan(plan),
            minTokens = 4_096,
        )
        assertFalse(v.valid)
        assertTrue(v.reasons.contains("no-frozen-breakpoint"))
    }

    @Test
    fun `the verdict line is one parseable JSON object`() {
        val v = CacheBreakpointPolicy.verify(listOf(bp("system", 1_024)), minTokens = 1_024)
        val line = CacheBreakpointPolicy.line(v)
        assertTrue(line.startsWith("{"))
        assertTrue(line.endsWith("}"))
        assertTrue(line.contains("\"valid\":true"))
        assertTrue(line.contains("\"min_cacheable_tokens\":1024"))
        assertFalse(line.contains("\n"))
        assertEquals(1, line.count { it == '{' })
    }

    @Test
    fun `the planner line carries the model tier`() {
        val p = CacheBreakpointPlanner.planForPrefix(32_000, 0, true, minFrozenTokens = 4_096)
        val line = CacheBreakpointPlanner.line(p, 4_096)
        assertTrue(line.contains("\"min_cacheable_tokens\":4096"))
        assertTrue(line.contains("\"breakpoint_in_volatile\":false"))
        // The legacy one-arg overload keeps its old shape.
        assertTrue(CacheBreakpointPlanner.line(p).contains("\"policy_version\""))
    }
}
