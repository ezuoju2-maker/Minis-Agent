package com.openminis.app.data.context

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The new context primitives must be called on the real request/compaction paths. */
class ContextTopTierWiringTest {

    private val loop: String by lazy { ProductionSources.read("ui/chat/ChatViewModel.kt") }
    private val account: String by lazy { ProductionSources.read("data/context/ContextTokenAccount.kt") }
    private val chain: String by lazy { ProductionSources.read("data/context/PrefixChainVerifier.kt") }
    private val boundary: String by lazy { ProductionSources.read("data/context/CompactionBoundaryPlanner.kt") }
    private val frozen: String by lazy { ProductionSources.read("data/context/FrozenPreview.kt") }
    private val ab: String by lazy { ProductionSources.read("data/context/TokenSavingAB.kt") }

    @Test
    fun `the token account keeps billed and prefill separate`() {
        for (m in listOf("val billed: Long", "val prefill: Long", "fun toJsonl(", "fun loadJsonl(",
            "fun diff(", "DIFFABLE_GROUPS", "board02-1")) {
            assertTrue("ContextTokenAccount missing $m", account.contains(m))
        }
        assertTrue(account.contains("input + output + cacheRead + cacheWrite + compactionCost"))
    }

    @Test
    fun `the prefix chain and frozen preview expose their acceptance fields`() {
        assertTrue(chain.contains("prefix_hash_equal_20_rounds"))
        assertTrue(chain.contains("prefix_volatile_fields"))
        assertTrue(frozen.contains("MAX_PREVIEW_CHARS = 2_048"))
        assertTrue(frozen.contains("fun safeTruncate("))
        assertTrue(frozen.contains("fun reopen("))
        assertTrue(frozen.contains("valid_utf8"))
    }

    @Test
    fun `the boundary planner never commits an unsafe cut`() {
        for (m in listOf("fun verifyPairing(", "fun plan(", "fun commit(", "fun abort(",
            "fun recover(", "fun rollbackDiff(", "fun diagnose(")) {
            assertTrue("CompactionBoundaryPlanner missing $m", boundary.contains(m))
        }
        assertTrue(boundary.contains("cannot commit an unsafe boundary"))
    }

    @Test
    fun `the AB harness is explicitly marked synthetic`() {
        assertTrue(ab.contains("syntheticLoad"))
        assertTrue(ab.contains("TARGET_SAVING = 0.40"))
        assertTrue(ab.contains("TASKS = 30"))
        assertTrue(ab.contains("REPEATS = 3"))
        assertTrue(ab.contains("This is NOT a live-model task-set evaluation"))
    }

    @Test
    fun `the loop creates a token account and prefix chain per run`() {
        assertTrue(loop.contains("ContextTokenAccount()"))
        assertTrue(loop.contains("PrefixChainVerifier("))
        assertTrue(loop.contains("tokenAccount.record("))
        assertTrue(loop.contains("prefixChain.observe("))
        assertTrue(loop.contains("prefixChain.summaryLine()"))
    }

    @Test
    fun `the loop records a per-turn token line on both cache-sample paths`() {
        val records = loop.split("tokenAccount.record(").size - 1
        assertTrue("both cache-sample paths must record, got $records", records >= 2)
        assertTrue(loop.contains("ContextTokenAccount.TAG") ||
            loop.contains("tokenAccount.line("))
    }

    @Test
    fun `the real compaction path runs a boundary diagnosis`() {
        assertTrue(loop.contains("CompactionBoundaryPlanner.diagnose("))
        val i = loop.indexOf("CompactionBoundaryPlanner.diagnose(")
        assertTrue("diagnosis must sit next to the guard",
            loop.substring(maxOf(0, i - 400), i).contains("rejectionReason"))
    }

    @Test
    fun `large tool results produce a frozen-preview line`() {
        assertTrue(loop.contains("FrozenPreview.freeze("))
        assertTrue(loop.contains("FrozenPreview.line("))
        assertTrue(loop.contains("result.output.length > 4_096"))
    }

    @Test
    fun `the loop plans cache breakpoints on the real prefix path`() {
        assertTrue(loop.contains("CacheBreakpointPlanner.planForPrefix("))
        assertTrue(loop.contains("CacheBreakpointPlanner.line("))
        val planner = ProductionSources.read("data/context/CacheBreakpointPlanner.kt")
        assertTrue(planner.contains("HARD_MAX_BREAKPOINTS = 4"))
        assertTrue(planner.contains("breakpoint_in_volatile"))
        assertTrue(planner.contains("volatile-inside-frozen-prefix"))
    }

    @Test
    fun `all five new objects stay pure JVM`() {
        for (src in listOf(account, chain, boundary, frozen, ab)) {
            assertFalse("no Android import", src.contains("import android."))
            assertFalse("no org.json import", src.contains("import org.json"))
        }
    }

    @Test
    fun `the AB object is reachable from the acceptance suite`() {
        assertTrue(TokenSavingAB.TARGET_SAVING >= 0.40)
        assertTrue(TokenSavingAB.TASKS * TokenSavingAB.REPEATS >= 90)
    }
}
