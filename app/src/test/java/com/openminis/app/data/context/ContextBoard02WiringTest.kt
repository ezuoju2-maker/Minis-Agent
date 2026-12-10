package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Board 02 additions must be reachable from the loop body, not just tests. */
class ContextBoard02WiringTest {

    private val loop: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val policy: String by lazy { ProductionSources.read("data/context/CacheBreakpointPolicy.kt") }
    private val curve: String by lazy { ProductionSources.read("data/context/CacheWriteCurve.kt") }
    private val planner: String by lazy { ProductionSources.read("data/context/CacheBreakpointPlanner.kt") }
    private val ledger: String by lazy { ProductionSources.read("data/context/CacheHitLedger.kt") }

    @Test
    fun `the loop plans breakpoints with the model's own minimum`() {
        assertTrue(loop.contains(".minCacheableTokens(currentProvider.model.id)"))
        assertTrue(loop.contains("CacheBreakpointPolicy"))
        assertTrue(loop.contains("minFrozenTokens = cacheMinTokens"))
        assertTrue(loop.contains("CacheBreakpointPlanner.line(breakpointPlan, cacheMinTokens)"))
    }

    @Test
    fun `the loop verifies wire breakpoints and cross-turn stability`() {
        assertTrue(loop.contains("CacheBreakpointPolicy.verify("))
        assertTrue(loop.contains("previousFrozenIds = lastFrozenBreakpointIds"))
        assertTrue(loop.contains("CacheBreakpointPolicy.line(cachePolicy)"))
        assertTrue(loop.contains("lastFrozenBreakpointIds = wireBreakpoints.map"))
    }

    @Test
    fun `cache usage is accumulated on both loop branches`() {
        val adds = loop.split("cacheCurve.add(").size - 1
        assertTrue("both cache-sample branches must feed the curve, got $adds", adds >= 2)
        assertTrue(loop.contains("CacheWriteCurve.Point("))
    }

    @Test
    fun `the curve is checked on normal and aborted exits`() {
        assertTrue(loop.contains("CacheWriteCurve.verify(cacheCurve)"))
        assertTrue(loop.contains("CacheWriteCurve.line(cacheCurveVerdict)"))
        assertTrue(loop.contains("CacheWriteCurve.line(curve)"))
        val normal = loop.substringAfter("val cacheCurveVerdict =")
            .substringBefore("AppLogger.info(TAG, prefixChain.summaryLine())")
        assertTrue(normal.contains("if (!cacheCurveVerdict.valid)"))
    }

    @Test
    fun `the planner and ledger carry the new parameters in production`() {
        assertTrue(planner.contains("minFrozenTokens: Int = MIN_FROZEN_TOKENS"))
        assertTrue(planner.contains("fun line(plan: Plan, minFrozenTokens: Int)"))
        assertTrue(ledger.contains("val usageMissing = total <= 0"))
        assertTrue(ledger.contains("if (!usageMissing)"))
        assertTrue(ledger.contains("usage_missing"))
    }

    @Test
    fun `the new context objects stay pure JVM`() {
        for (src in listOf(policy, curve)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
        assertTrue(policy.contains("object CacheBreakpointPolicy"))
        assertTrue(curve.contains("object CacheWriteCurve"))
    }
}
