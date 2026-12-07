package com.openminis.app.memory.retrieval

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryHybridRrfTest {

    @Test
    fun `search exposes the two independent rankings it fused`() {
        val idx = HybridMemoryIndex(vectorDims = 8)
        idx.upsert("a", "dark theme preference in the editor")
        idx.upsert("b", "docker deployment with nginx")
        val hits = idx.search("dark theme", limit = 8)
        val trace = idx.fusionTrace()
        assertTrue(trace != null)
        assertTrue(trace!!.lexicalIds.contains("a"))
        assertTrue(trace.fusedIds.isNotEmpty())
        assertTrue("every hit came from the fused candidates",
            hits.all { h -> trace.fusedIds.contains(h.id) })
        assertTrue(trace.lexicalIds.size <= idx.size)
        assertTrue(trace.vectorIds.size <= idx.size)
    }

    @Test
    fun `the vector leg can contribute a candidate the lexical leg ranked low`() {
        // A small signature space makes shared n-gram shape visible: these docs
        // share bigram tokens with the query but are not the strongest lexical
        // match. RRF must still let them into the candidate set.
        val idx = HybridMemoryIndex(vectorDims = 4, lexicalWeight = 0.85)
        idx.upsert("strong", "dark theme dark theme dark theme")
        idx.upsert("shape", "darkened thematic themed darkness")
        idx.search("dark theme", limit = 10)
        val after = idx.fusionTrace()!!
        assertTrue(after.fusedIds.contains("strong"))
        assertTrue(after.fusedIds.contains("shape"))
        assertTrue(after.vectorIds.isNotEmpty())
        assertEquals(after.fusedIds, after.fusedIds.distinct())
    }

    @Test
    fun `a query with no lexical match can still come from the vector leg`() {
        // qzxqzx shares no token or bigram with any document. If anything is
        // returned now, it must be the vector leg alone (the old hard gate
        // would have discarded it before the vector was ever computed).
        val idx = HybridMemoryIndex(vectorDims = 2)
        idx.upsert("a", "dark theme preference")
        idx.upsert("b", "docker deployment nginx")
        idx.upsert("c", "weekly review meeting")
        idx.search("qzxqzx", limit = 10)
        val t = idx.fusionTrace()!!
        assertTrue(t.lexicalIds.isEmpty())
        assertTrue(t.fusedIds.all { t.vectorIds.contains(it) })
        assertEquals(t.fusedIds, t.fusedIds.distinct())
    }

    @Test
    fun `fusion output is deterministic across identical queries`() {
        val idx = HybridMemoryIndex()
        idx.upsert("a", "深色主题，界面字号调大")
        idx.upsert("b", "项目部署在阿里云服务器上")
        idx.search("深色主题", limit = 5)
        val first = idx.fusionTrace()
        idx.search("深色主题", limit = 5)
        assertEquals(first, idx.fusionTrace())
    }

    @Test
    fun `the old lexical hard gate is gone`() {
        val src = com.openminis.app.ProductionSources.read("memory/retrieval/HybridMemoryIndex.kt")
        assertTrue(src.contains("val candidates = rrfFuse("))
        assertTrue(src.contains("lastFusion = FusionTrace("))
        assertTrue("lexically-zero documents must no longer be dropped",
            !src.contains("if (lex <= 0.0) continue"))
        assertTrue("the vector is a hashing signature, not an embedding",
            src.contains("hashing trick") || src.contains("hashing signature"))
    }
}
