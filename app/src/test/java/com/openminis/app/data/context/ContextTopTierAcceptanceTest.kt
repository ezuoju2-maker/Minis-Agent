package com.openminis.app.data.context

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class ContextTopTierAcceptanceTest {

    // ---------------------------------------------------------- token account

    @Test
    fun `billed and prefill are separate columns`() {
        val a = ContextTokenAccount()
        val e = a.record(turn = 0, input = 10_000, output = 512,
            cacheRead = 8_000, cacheWrite = 1_000, compactionCost = 1_200,
            toolResultTokens = 2_000, offloadSavedTokens = 6_000, contextTokens = 20_000)
        assertEquals(20_712L, e.billed)
        assertEquals(13_712L, e.prefill)
        assertEquals(6_000L, e.saved)
        assertEquals(20_712L, a.totals().billed)
        assertEquals(8_000L, a.totals().cacheRead)
        assertEquals(0.5, a.savingRate(41_424L), 1e-9)
    }

    @Test
    fun `the token account round-trips through NDJSON`() {
        val a = ContextTokenAccount()
        a.record(0, 100, 20, 30, 40, 5, 6, 7, 200)
        a.record(1, 110, 21, 31, 41, 0, 8, 9, 210)
        val b = ContextTokenAccount()
        assertEquals(2, b.loadJsonl(a.toJsonl()))
        assertTrue(a.diff(b).isEmpty())
        assertEquals(a.totals(), b.totals())
    }

    @Test
    fun `bad replay lines are skipped not repaired`() {
        val a = ContextTokenAccount()
        val good = a.line(a.record(0, 100, 20, 30, 40, 5, 6, 7, 200))
        val b = ContextTokenAccount()
        assertEquals(1, b.loadJsonl("not-json\n" + good + "\n{\"event\":\"x\"}\n"))
        assertEquals(100L, b.snapshot().single().input)
    }

    @Test
    fun `30 recorded samples replay with an empty diff`() {
        val rnd = Random(20261210L)
        val a = ContextTokenAccount()
        for (i in 0 until 30) {
            a.record(i, rnd.nextInt(20_000).toLong(), rnd.nextInt(1_000).toLong(),
                rnd.nextInt(15_000).toLong(), rnd.nextInt(2_000).toLong(),
                if (i % 7 == 0) 1_200L else 0L, rnd.nextInt(4_000).toLong(),
                rnd.nextInt(6_000).toLong(), rnd.nextInt(40_000).toLong())
        }
        val b = ContextTokenAccount()
        assertEquals(30, b.loadJsonl(a.toJsonl()))
        assertTrue("replay diff must be empty", a.diff(b).isEmpty())
        assertEquals(listOf("context_messages", "compaction", "token_accounting"),
            ContextTokenAccount.DIFFABLE_GROUPS)
    }

    @Test
    fun `the token line is parseable NDJSON`() {
        val a = ContextTokenAccount()
        val o = org.json.JSONObject(a.line(a.record(3, 1_000, 100, 800, 50, 1_200, 400, 900, 12_000)))
        assertEquals("ctx-token-account", o.getString("event"))
        assertEquals("board02-1", o.getString("policy_version"))
        assertEquals(3, o.getInt("turn"))
        assertEquals(800L, o.getLong("cache_read"))
        assertEquals(3_150L, o.getLong("billed"))
        assertEquals(2_700L, o.getLong("prefill"))
    }

    // ---------------------------------------------------------- prefix chain

    @Test
    fun `20 rounds of byte-identical prefix pass`() {
        val v = PrefixChainVerifier(20)
        val fp = PrefixStability.fnv("system|tools|stable")
        for (t in 0 until 20) {
            val s = v.observe(t, fp, volatileInPrefix = 0, dynamicTailOnly = true)
            assertTrue(s.equalToFirst)
        }
        val verdict = v.verdict()
        assertTrue(verdict.passed)
        assertEquals(20, verdict.rounds)
        assertEquals(0, verdict.volatileInPrefix)
        assertEquals(-1, verdict.firstDiffAt)
        val o = org.json.JSONObject(v.summaryLine())
        assertTrue(o.getBoolean("prefix_hash_equal_20_rounds"))
        assertEquals(0, o.getInt("prefix_volatile_fields"))
        assertTrue(o.getBoolean("passed"))
    }

    @Test
    fun `a volatile timestamp inside the prefix fails the chain`() {
        val v = PrefixChainVerifier(20)
        val fp = PrefixStability.fnv("2026-12-10T11:00:00 system|tools")
        for (t in 0 until 20) v.observe(t, fp, volatileInPrefix = 1, dynamicTailOnly = true)
        assertFalse(v.verdict().passed)
        assertEquals(20, v.verdict().volatileInPrefix)
    }

    @Test
    fun `a mid-run change is located at the first differing byte`() {
        val v = PrefixChainVerifier(20)
        val a = "abcdefghij"
        val b = "abcdeXghij"
        for (t in 0 until 20) v.observe(t, if (t < 9) a else b)
        val verdict = v.verdict()
        assertFalse(verdict.allEqual)
        assertEquals(5, verdict.firstDiffAt)
        assertFalse(verdict.passed)
        assertEquals(5, v.verdict().firstDiffAt)
    }

    // ------------------------------------------------- compaction boundary

    private fun pairedSegments(pairs: Int): List<CompactionBoundaryPlanner.Segment> = buildList {
        add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.SYSTEM, 800))
        add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.USER, 400))
        for (i in 0 until pairs) {
            add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.TOOL_USE, 200, "p$i"))
            add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.TOOL_RESULT, 1_600, "p$i"))
        }
        add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.ASSISTANT, 300))
        add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.USER, 300))
        add(CompactionBoundaryPlanner.Segment(CompactionBoundaryPlanner.Kind.ASSISTANT, 300))
    }

    @Test
    fun `a boundary never splits a tool pair`() {
        val s = pairedSegments(6)
        assertFalse("cut inside a pair", CompactionBoundaryPlanner.verifyPairing(s, 3))
        assertTrue("cut between pairs", CompactionBoundaryPlanner.verifyPairing(s, 4))
        val plan = CompactionBoundaryPlanner.plan(s, targetTokens = 3_000)
        assertTrue(plan.safe)
        assertTrue(plan.cutIndex % 2 == 0)
        assertTrue(CompactionBoundaryPlanner.verifyPairing(s, plan.cutIndex))
        assertTrue(plan.compressedTokens >= 3_000)
    }

    @Test
    fun `10000 random boundary injections never tear a pair`() {
        val rnd = Random(4242L)
        var torn = 0
        var planned = 0
        for (i in 0 until 10_000) {
            val s = pairedSegments(1 + rnd.nextInt(10))
            val cut = 1 + rnd.nextInt(s.size - 1)
            val safe = CompactionBoundaryPlanner.verifyPairing(s, cut)
            if (safe) assertFalse("safe cut must be verified again",
                !CompactionBoundaryPlanner.verifyPairing(s, cut))
            val plan = CompactionBoundaryPlanner.plan(s, 500 + rnd.nextInt(12_000))
            if (plan.safe) {
                planned++
                if (!CompactionBoundaryPlanner.verifyPairing(s, plan.cutIndex)) torn++
            }
        }
        assertEquals("planner must never propose a torn boundary", 0, torn)
        assertTrue("planner must find boundaries", planned > 5_000)
    }

    @Test
    fun `commit is copy-on-write and abort rolls back with zero diff`() {
        val before = pairedSegments(5)
        val beforeSha = CompactionBoundaryPlanner.digest(before)
        val plan = CompactionBoundaryPlanner.plan(before, 2_000)
        assertTrue(plan.safe)
        val receipt = CompactionBoundaryPlanner.commit(before, plan, 900)
        assertEquals("committed", receipt.status)
        assertEquals(beforeSha, receipt.beforeSha)
        assertTrue(receipt.afterSha != receipt.beforeSha)
        assertEquals(beforeSha, CompactionBoundaryPlanner.digest(before))
        val aborted = CompactionBoundaryPlanner.abort(before, receipt)
        assertEquals(0, CompactionBoundaryPlanner.rollbackDiff(before, aborted))
        val recovered = CompactionBoundaryPlanner.recover(receipt, before)
        assertEquals(0, CompactionBoundaryPlanner.rollbackDiff(before, recovered))
    }

    @Test
    fun `1000 random point kills leave a zero-diff rollback`() {
        val rnd = Random(9090L)
        var diffs = 0
        for (i in 0 until 1_000) {
            val before = pairedSegments(1 + rnd.nextInt(8))
            val plan = CompactionBoundaryPlanner.plan(before, 1_000 + rnd.nextInt(8_000))
            if (!plan.safe) continue
            val receipt = CompactionBoundaryPlanner.commit(before, plan, 200 + rnd.nextInt(2_000))
            val restored = if (rnd.nextBoolean())
                CompactionBoundaryPlanner.abort(before, receipt)
            else
                CompactionBoundaryPlanner.recover(receipt, before)
            if (CompactionBoundaryPlanner.rollbackDiff(before, restored) != 0) diffs++
        }
        assertEquals("every point kill must roll back exactly", 0, diffs)
    }

    // -------------------------------------------------------- frozen preview

    @Test
    fun `a large result freezes to a bounded preview with a reopenable anchor`() {
        val content = "line-".repeat(10_000) + "中文😀tail"
        val f = FrozenPreview.freeze(content, "/var/minis/offloads/tools/x.txt")
        assertTrue(f.wasFrozen)
        assertEquals(2_048, f.previewChars)
        assertTrue(f.preview.length <= FrozenPreview.MAX_PREVIEW_CHARS)
        assertTrue(f.utf8Valid)
        assertTrue(f.stub.startsWith(FrozenPreview.STUB_PREFIX))
        assertTrue(f.stub.contains("sha256="))
        assertTrue(FrozenPreview.reopen(f.anchor, content))
        assertFalse(FrozenPreview.reopen(f.anchor, content + "tampered"))
    }

    @Test
    fun `truncation never splits a surrogate pair`() {
        val emoji = "😀😀😀😀😀"
        for (n in 1 until emoji.length) {
            val cut = FrozenPreview.safeTruncate(emoji, n)
            assertTrue("n=$n", FrozenPreview.utf8Safe(cut))
            assertFalse("n=$n", cut.lastOrNull()?.let { Character.isHighSurrogate(it) } ?: false)
        }
        assertEquals(2, FrozenPreview.safeTruncate(emoji, 3).length)
    }

    @Test
    fun `100000 random utf8 chunks all stay valid`() {
        val rnd = Random(31337L)
        val alphabet = arrayOf("a", "中", "😀", "é", "\n", "\t", " ", "𝄞", "Ж", "٠")
        var invalid = 0
        for (i in 0 until 100_000) {
            val sb = StringBuilder()
            val n = 1 + rnd.nextInt(24)
            repeat(n) { sb.append(alphabet[rnd.nextInt(alphabet.size)]) }
            val s = sb.toString()
            val frozen = FrozenPreview.freeze(s, "/p", maxPreviewChars = 1 + rnd.nextInt(40))
            if (!frozen.utf8Valid || !FrozenPreview.utf8Safe(frozen.preview)) invalid++
        }
        assertEquals("every chunk must produce valid UTF-8", 0, invalid)
    }

    @Test
    fun `the frozen line is parseable NDJSON`() {
        val f = FrozenPreview.freeze("x".repeat(9_000), "/p")
        val o = org.json.JSONObject(FrozenPreview.line(f))
        assertEquals("ctx-frozen-preview", o.getString("event"))
        assertEquals(2_048, o.getInt("preview_chars"))
        assertEquals(2_048, o.getInt("max_preview_chars"))
        assertTrue(o.getBoolean("valid_utf8"))
        assertTrue(o.getBoolean("frozen"))
    }

    // ---------------------------------------------------------- saving A/B

    @Test
    fun `30 tasks x 3 repeats save at least 40 percent`() {
        val r = TokenSavingAB.run()
        assertEquals(30 * 3 * 2, r.samples.size)
        assertTrue(r.syntheticLoad)
        assertTrue("saving=${r.savingRate}", r.savingRate >= TokenSavingAB.TARGET_SAVING)
        assertEquals(1.0, r.treatmentSuccessRate, 1e-9)
        assertTrue("control must overflow on some large tasks", r.controlSuccessRate < 1.0)
        assertTrue(r.compactionCount > 0)
        assertTrue(r.passed)
        val o = org.json.JSONObject(TokenSavingAB.line(r))
        assertTrue(o.getBoolean("synthetic_load"))
        assertEquals(30, o.getInt("tasks"))
        assertEquals(3, o.getInt("repeats"))
        assertTrue(o.getDouble("token_saving_ab") >= 0.40)
        assertTrue(o.getBoolean("passed"))
    }

    @Test
    fun `the A/B harness is deterministic`() {
        val a = TokenSavingAB.run()
        val b = TokenSavingAB.run()
        assertEquals(a.controlEffective, b.controlEffective)
        assertEquals(a.treatmentEffective, b.treatmentEffective)
        assertEquals(a.savingRate, b.savingRate, 1e-12)
        assertEquals(a.samples.map { it.effectiveBilled }, b.samples.map { it.effectiveBilled })
    }
}
