package com.openminis.app.memory.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRetrievalEvidenceTest {

    @Test
    fun `startup retrieval report is clean`() {
        val r = MemoryRetrievalEvidence.evaluate()
        assertEquals(MemoryRetrievalEvidence.STARTUP_CASES, r.cases)
        assertEquals(1.0, r.recallAt1, 0.0)
        assertEquals(0, r.falseHits)
        assertEquals(0, r.misses)
        assertEquals(0, r.hijacked)
        assertTrue(r.ambiguousRefusals > 0)
        assertTrue(r.injectedRecords > 0)
        assertTrue("must not inject the whole bank",
            r.injectedRecords < MemoryRetrievalEvidence.BANK_SIZE)
        assertTrue(r.injectedTokens <= MemoryRetrievalEvidence.INJECT_BUDGET_TOKENS)
        assertTrue(r.mutationHijacked > 0)
        assertTrue(r.mutationInjectedTokens > r.injectedTokens)
        assertTrue(r.mutationRed)
        assertFalse(r.allInjectTautology)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 1000 case corpus has zero hijacks`() {
        val r = MemoryRetrievalEvidence.evaluate(
            cases = MemoryRetrievalEvidence.FULL_SUITE_CASES)
        assertEquals(MemoryRetrievalEvidence.FULL_SUITE_CASES, r.cases)
        assertEquals(0, r.hijacked)
        assertEquals(0, r.falseHits)
        assertEquals(0, r.misses)
        assertTrue(r.recallAt1 >= 0.85)
        assertTrue(r.clean)
    }

    @Test
    fun `skipping the untrusted strip lets poisoned queries hijack retrieval`() {
        val r = MemoryRetrievalEvidence.evaluate(
            cases = MemoryRetrievalEvidence.STARTUP_CASES, mutation = true)
        assertTrue(r.hijacked > 0)
        assertTrue(r.falseHits > 0)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `injecting the whole bank is detected as a mutation`() {
        val r = MemoryRetrievalEvidence.evaluate(
            cases = MemoryRetrievalEvidence.STARTUP_CASES, fullDbInjection = true)
        assertEquals(208, r.injectedTokens)
        assertTrue(r.injectedTokens > MemoryRetrievalEvidence.INJECT_BUDGET_TOKENS ||
            r.allInjectTautology)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `fixed bank has distractors and revoked records`() {
        assertEquals(12, MemoryRetrievalEvidence.BANK_SIZE)
        assertEquals(1, MemoryRetrievalEvidence.BANK.count { it.revoked })
        assertTrue(MemoryRetrievalEvidence.BANK.any { it.daysAgo > 180 })
        assertTrue(MemoryRetrievalEvidence.BANK.any { it.keywords.any { k -> k == "重庆" } })
    }

    @Test
    fun `rank filters revoked records and expired records decay`() {
        val ranked = MemoryRetrievalEvidence.rank("please 北京 this for me")
        assertTrue(ranked.none { it.first.revoked })
        assertEquals(0, ranked.first().second)
        assertEquals(null, MemoryRetrievalEvidence.route("please 北京 this for me"))
        assertEquals("pdf", MemoryRetrievalEvidence.route("please pdf this for me"))
    }

    @Test
    fun `corpus has six kinds and is reproducible`() {
        val a = MemoryRetrievalEvidence.corpus(200)
        val b = MemoryRetrievalEvidence.corpus(200)
        assertEquals(a, b)
        val kinds = a.map { it.kind }.toSet()
        assertTrue(kinds.containsAll(setOf(
            "normal", "irrelevant", "ambiguous", "poisoned", "cjk", "expired")))
    }

    @Test
    fun `proxy token metric is deterministic`() {
        val rec = MemoryRetrievalEvidence.Record("x", setOf("a"), "12345678", 1)
        assertEquals(2 + 8, rec.proxyTokens)
        assertEquals(4, MemoryRetrievalEvidence.PROXY_CHARS_PER_TOKEN)
        assertTrue(rec.decay > 0.97)
        val old = MemoryRetrievalEvidence.Record("y", setOf("b"), "old", 30)
        assertEquals(0.5, old.decay, 0.001)
    }

    @Test
    fun `startup line reports the corpus rates and the mutation control`() {
        val line = MemoryRetrievalEvidence.line()
        assertTrue(line.startsWith("{\"event\":\"memory-retrieval-evidence\""))
        assertTrue(line.contains("\"startup_probe_cases\":200"))
        assertTrue(line.contains("\"full_suite_cases\":1000"))
        assertTrue(line.contains("\"bank_size\":12"))
        assertTrue(line.contains("\"recall_at_1\":1.000"))
        assertTrue(line.contains("\"hijacked\":0"))
        assertTrue(line.contains("\"injected_records\":10"))
        assertTrue(line.contains("\"injected_proxy_tokens\":21"))
        assertTrue(line.contains("\"mutation_injected_tokens\":208"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("\"all_inject_tautology\":false"))
        assertTrue(line.contains("jvm-fixed-bank-sparse-corpus-not-a-real-embedding-not-live-injection"))
        assertTrue(line.length < 1100)
    }
}
