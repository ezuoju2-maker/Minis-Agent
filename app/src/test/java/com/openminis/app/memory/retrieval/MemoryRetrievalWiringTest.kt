package com.openminis.app.memory.retrieval

import com.openminis.app.ProductionSources
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MemoryRetrievalWiringTest {

    @Test
    fun `memory_get routes through the shared scorer`() {
        val repo = ProductionSources.read("data/repository/MemoryRepository.kt")
        assertTrue(repo.contains("MemoryRetrieval.splitEntries("))
        assertTrue(repo.contains("MemoryRetrieval.rank("))
        assertTrue(repo.contains("requireRelevance = hasQuery"))
        assertTrue("the strict AND window must be gone",
            !repo.contains("keywordList.all { windowText.contains(it) }"))
    }

    @Test
    fun `the hybrid index uses RRF in production, not only in its own test`() {
        val idx = ProductionSources.read("memory/retrieval/HybridMemoryIndex.kt")
        assertTrue(idx.contains("val candidates = rrfFuse("))
        assertTrue(idx.contains("listOf(lexRanked, vecRanked)"))
        assertTrue(idx.contains("fun fusionTrace(): FusionTrace?"))
    }

    @Test
    fun `the fact store keeps its own recall path`() {
        val facts = ProductionSources.read("data/repository/MemoryFactRepository.kt")
        assertTrue(facts.contains("hybrid.search(query"))
        assertTrue(facts.contains("decayFactor("))
    }

    @Test
    fun `docs describe the recall layer and its limits`() {
        val candidates = listOf(
            File("../docs/context-engineering.md"),
            File("docs/context-engineering.md"),
        )
        val text = candidates.firstOrNull { it.isFile }?.readText().orEmpty()
        if (text.isEmpty()) return
        assertTrue(text.contains("## Memory retrieval"))
        assertTrue(text.contains("recency"))
        assertTrue(text.contains("RRF"))
        assertTrue(text.contains("not a semantic embedding"))
        assertTrue(text.contains("golden"))
    }

    @Test
    fun `architecture lists the memory package`() {
        val candidates = listOf(File("../docs/architecture.md"), File("docs/architecture.md"))
        val text = candidates.firstOrNull { it.isFile }?.readText().orEmpty()
        if (text.isEmpty()) return
        assertTrue(text.contains("memory/"))
        assertTrue(text.contains("MemoryRetrieval"))
    }
}
