package com.openminis.app.skills.manifest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillDisclosureLedgerTest {

    @Test
    fun `startup disclosure report is clean`() {
        val r = SkillDisclosureLedger.report()
        assertEquals(SkillDisclosureLedger.STARTUP_SKILLS, r.skills)
        assertTrue(r.l1Tokens > 0)
        assertTrue(r.l2Tokens > 0)
        assertTrue(r.l3Tokens > 0)
        assertEquals(r.l1Tokens, r.injectedL1Tokens)
        assertTrue(r.injectedL2Tokens < r.l2Tokens)
        assertTrue(r.injectedL3Tokens < r.l3Tokens)
        assertEquals(0, r.injectedInactiveBodies)
        assertEquals(0, r.injectedInactiveReferences)
        assertTrue(r.inactiveBodiesInCorpus > 0)
        assertTrue(r.inactiveReferencesInCorpus > 0)
        assertTrue(r.activatedBodiesInjected > 0)
        assertTrue(r.activatedReferencesInjected > 0)
        assertTrue(r.inactiveZero)
        assertTrue(r.mutationRed)
        assertTrue(r.savingRatio > 0.5)
        assertTrue("report: $r", r.clean)
    }

    @Test
    fun `full 200 skill suite stays clean`() {
        val r = SkillDisclosureLedger.report(skills = SkillDisclosureLedger.FULL_SUITE_SKILLS)
        assertEquals(SkillDisclosureLedger.FULL_SUITE_SKILLS, r.skills)
        assertEquals(0, r.injectedInactiveBodies)
        assertTrue(r.clean)
    }

    @Test
    fun `injecting every L2 and L3 into L1 is detected as a mutation`() {
        val r = SkillDisclosureLedger.report(skills = 24, mutation = true)
        assertEquals(r.mutationL1Tokens, r.injectedL1Tokens)
        assertTrue(r.injectedL1Tokens > r.l1Tokens)
        assertEquals(0, r.injectedL2Tokens)
        assertEquals(0, r.injectedL3Tokens)
        assertTrue(r.injectedInactiveBodies > 0)
        assertTrue(r.injectedInactiveReferences > 0)
        assertFalse(r.inactiveZero)
        assertFalse(r.mutationRed)
        assertFalse(r.clean)
    }

    @Test
    fun `identical sha256 artifacts are reused not decoded twice`() {
        val corpus = SkillDisclosureLedger.corpus(24)
        assertEquals(72, corpus.size)
        val distinct = corpus.distinctBy { it.sha256 }.size
        assertEquals(24 * 2 + 4, distinct)
        assertEquals(corpus.size - distinct, SkillDisclosureLedger.report().cacheHits)
        assertTrue(SkillDisclosureLedger.report().cacheHits > 0)
    }

    @Test
    fun `proxy token metric is deterministic and documented`() {
        val a = SkillDisclosureLedger.Artifact("s", SkillDisclosureLedger.Layer.L1_METADATA, "x", 40)
        assertEquals(10 + SkillDisclosureLedger.ITEM_OVERHEAD_TOKENS, a.proxyTokens)
        assertEquals(4, SkillDisclosureLedger.CHARS_PER_PROXY_TOKEN)
        val line = SkillDisclosureLedger.line()
        assertTrue(line.contains("deterministic-char-proxy-ceil(chars/4)+8-NOT-a-real-tokenizer"))
    }

    @Test
    fun `the startup line reports all three layers and the mutation control`() {
        val line = SkillDisclosureLedger.line()
        assertTrue(line.startsWith("{\"event\":\"skill-disclosure-ledger\""))
        assertTrue(line.contains("\"startup_probe_skills\":24"))
        assertTrue(line.contains("\"full_suite_skills\":200"))
        assertTrue(line.contains("\"injected_inactive_bodies\":0"))
        assertTrue(line.contains("\"injected_inactive_references\":0"))
        assertTrue(line.contains("\"inactive_zero\":true"))
        assertTrue(line.contains("\"mutation_red\":true"))
        assertTrue(line.contains("jvm-disclosure-model-no-real-model-ab"))
        assertTrue(line.length < 1000)
    }
}
