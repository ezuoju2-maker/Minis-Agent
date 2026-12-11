package com.openminis.app.observability

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ShadowRuleGateTest {

    @Before
    fun setUp() = ShadowRuleGate.reset()

    /** 1,000 facts over 7 days, 200 human reviews, all interceptions necessary. */
    private fun passingRule(ruleId: String = "rule-a"): List<Long> {
        val seqs = (0 until ShadowRuleGate.MIN_SAMPLES).map { i ->
            ShadowRuleGate.observe(
                ruleId = ruleId,
                day = (i % ShadowRuleGate.MIN_SHADOW_DAYS).toLong(),
                activeDecision = ShadowRuleGate.Decision.DENY,
                shadowDecision = ShadowRuleGate.Decision.DENY,
                tool = "shell_execute",
            ).seq
        }
        seqs.take(ShadowRuleGate.MIN_REVIEWS).forEach {
            assertTrue(ShadowRuleGate.review(it, true))
        }
        return seqs
    }

    @Test
    fun `an empty gate refuses promotion instead of self-certifying`() {
        val v = ShadowRuleGate.promote("empty-rule")
        assertFalse(v.promotable)
        assertTrue(v.reasons.any { it.startsWith("insufficient-samples") })
        assertTrue(v.reasons.any { it.startsWith("shadow-too-short") })
        assertTrue(v.reasons.any { it.startsWith("insufficient-reviews") })
        assertTrue(v.reasons.contains("no-reviewed-intercepts"))
        assertEquals(ShadowRuleGate.State.SHADOW, ShadowRuleGate.stateOf("empty-rule"))
        assertEquals(1, ShadowRuleGate.refusalCount())
    }

    @Test
    fun `a shadow decision is recorded as a fact but never enforced`() {
        val o = ShadowRuleGate.observe("rule-b", 0,
            ShadowRuleGate.Decision.ALLOW, ShadowRuleGate.Decision.DENY, "shell_execute")
        assertTrue(o.divergence)
        assertEquals(ShadowRuleGate.Decision.ALLOW, o.activeDecision)
        assertEquals(ShadowRuleGate.State.SHADOW, ShadowRuleGate.stateOf("rule-b"))
        assertTrue(ShadowRuleGate.line().contains("\"decision_shadow_enforced\":false"))
        assertEquals(1, ShadowRuleGate.observationCount())
    }

    @Test
    fun `an unreviewed rule with enough samples still fails on missing truth labels`() {
        repeat(ShadowRuleGate.MIN_SAMPLES) { i ->
            ShadowRuleGate.observe("rule-c", (i % 7).toLong(),
                ShadowRuleGate.Decision.DENY, ShadowRuleGate.Decision.DENY)
        }
        val v = ShadowRuleGate.promote("rule-c")
        assertFalse(v.promotable)
        assertTrue(v.reasons.any { it.startsWith("insufficient-reviews") })
        assertTrue(v.reasons.contains("no-reviewed-intercepts"))
        assertEquals(0.0, v.falsePositiveRate, 0.0)
    }

    @Test
    fun `a fully reviewed and clean rule can be promoted`() {
        passingRule()
        val v = ShadowRuleGate.evaluate("rule-a")
        assertTrue("reasons=${v.reasons}", v.promotable)
        assertEquals(ShadowRuleGate.MIN_SAMPLES, v.samples)
        assertEquals(7L, v.shadowDays)
        assertEquals(ShadowRuleGate.MIN_REVIEWS, v.reviews)
        assertEquals(0.0, v.falsePositiveRate, 0.0)
        assertEquals(0.0, v.missRate, 0.0)
        assertEquals(ShadowRuleGate.State.SHADOW, ShadowRuleGate.stateOf("rule-a"))
        assertTrue(ShadowRuleGate.promote("rule-a").promotable)
        assertEquals(ShadowRuleGate.State.ACTIVE, ShadowRuleGate.stateOf("rule-a"))
    }

    @Test
    fun `a rule with too many unnecessary interceptions is refused`() {
        // 10 of 200 reviewed interceptions judged unnecessary -> 5% > 2%.
        val fresh = (0 until ShadowRuleGate.MIN_SAMPLES).map { i ->
            ShadowRuleGate.observe("rule-d", (i % 7).toLong(),
                ShadowRuleGate.Decision.DENY, ShadowRuleGate.Decision.DENY).seq
        }
        fresh.take(10).forEach { assertTrue(ShadowRuleGate.review(it, false)) }
        fresh.drop(10).take(ShadowRuleGate.MIN_REVIEWS - 10)
            .forEach { assertTrue(ShadowRuleGate.review(it, true)) }
        val v = ShadowRuleGate.promote("rule-d")
        assertFalse(v.promotable)
        assertTrue(v.reasons.contains("false-positive-rate-too-high"))
        assertEquals(0.05, v.falsePositiveRate, 1e-9)
    }

    @Test
    fun `a rule that misses real interceptions is refused`() {
        ShadowRuleGate.reset()
        val seqs = (0 until ShadowRuleGate.MIN_SAMPLES).map { i ->
            ShadowRuleGate.observe("rule-e", (i % 7).toLong(),
                activeDecision = if (i == 0) ShadowRuleGate.Decision.ALLOW else ShadowRuleGate.Decision.DENY,
                shadowDecision = ShadowRuleGate.Decision.DENY).seq
        }
        seqs.take(ShadowRuleGate.MIN_REVIEWS).forEach { ShadowRuleGate.review(it, true) }
        val v = ShadowRuleGate.promote("rule-e")
        assertFalse(v.promotable)
        assertTrue(v.reasons.contains("miss-rate-too-high"))
        assertTrue(v.missRate > ShadowRuleGate.MAX_MISS_RATE)
    }

    @Test
    fun `a short shadow window is refused even with clean reviews`() {
        val seqs = (0 until ShadowRuleGate.MIN_SAMPLES).map { i ->
            ShadowRuleGate.observe("rule-f", (i % 2).toLong(),
                ShadowRuleGate.Decision.DENY, ShadowRuleGate.Decision.DENY).seq
        }
        seqs.take(ShadowRuleGate.MIN_REVIEWS).forEach { ShadowRuleGate.review(it, true) }
        val v = ShadowRuleGate.promote("rule-f")
        assertFalse(v.promotable)
        assertTrue(v.reasons.any { it.startsWith("shadow-too-short") })
    }

    @Test
    fun `a review cannot be double-applied or attached to an unknown fact`() {
        val o = ShadowRuleGate.observe("rule-g", 0,
            ShadowRuleGate.Decision.DENY, ShadowRuleGate.Decision.DENY)
        assertTrue(ShadowRuleGate.review(o.seq, true))
        assertFalse(ShadowRuleGate.review(o.seq, false))
        assertFalse(ShadowRuleGate.review(999_999L, true))
        assertEquals(1, ShadowRuleGate.facts("rule-g").count { it.reviewed })
    }

    @Test
    fun `the aggregate line is bounded and contains no rule prose or commands`() {
        passingRule()
        val line = ShadowRuleGate.line()
        assertTrue(line.startsWith("{\"event\":\"shadow-rule-gate\""))
        assertTrue(line.contains("\"observations\":1000"))
        assertTrue(line.contains("\"reviews\":200"))
        assertTrue(line.contains("thresholds\":\"engineering-initial-needs-recalibration"))
        assertFalse(line.contains("rm -rf"))
        assertTrue(line.length < 600)
    }

    @Test
    fun `facts for one rule are not mixed into another rule gate`() {
        passingRule("rule-a")
        ShadowRuleGate.observe("rule-b", 0,
            ShadowRuleGate.Decision.ALLOW, ShadowRuleGate.Decision.DENY)
        assertTrue(ShadowRuleGate.evaluate("rule-a").promotable)
        assertFalse(ShadowRuleGate.evaluate("rule-b").promotable)
        assertEquals(1, ShadowRuleGate.facts("rule-b").size)
    }
}
