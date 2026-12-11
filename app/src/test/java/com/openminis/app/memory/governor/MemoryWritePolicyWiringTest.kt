package com.openminis.app.memory.governor

import com.openminis.app.ProductionSources
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The board 10 recheck gates must sit on the shipped write/recall paths. */
class MemoryWritePolicyWiringTest {

    @Test
    fun `writeMemory calls the host write policy before touching disk`() {
        val s = ProductionSources.read("data/repository/MemoryRepository.kt")
        for (marker in listOf(
            "import com.openminis.app.memory.governor.MemoryWritePolicy",
            "MemoryWritePolicy.decide(",
            "MemoryWritePolicy.fromOriginName(origin.name)",
            "lastMemoryPolicyLine = MemoryWritePolicy.line(policy)",
            "if (policy.blocked)",
        )) assertTrue("MemoryRepository missing $marker", s.contains(marker))
        assertTrue("the existing ingress gate must survive",
            s.contains("origin == MemoryIngressGuard.Origin.UNTRUSTED"))
        assertTrue("the existing scan must survive",
            s.contains("MemoryIngressGuard.scan(\"memory-write\", origin, content)"))
    }

    @Test
    fun `getMemory applies the namespace predicate before ranking`() {
        val s = ProductionSources.read("data/repository/MemoryRepository.kt")
        for (marker in listOf(
            "MemoryWritePolicy.recall(",
            "MemoryWritePolicy.admit(",
            "MemoryWritePolicy.Item(",
            "val visible = filesToSearch.filter",
            "if (visible.isEmpty())",
            "for ((label, file) in visible)",
        )) assertTrue("getMemory missing $marker", s.contains(marker))
        assertTrue("the ranked scorer must survive", s.contains("MemoryRetrieval.rank("))
    }

    @Test
    fun `the contract gains one partial row and keeps the cross board anchor`() {
        val s = ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
        assertTrue("the cross-board contract anchor must not move",
            s.contains("POLICY_VERSION = \"board10-1\""))
        assertTrue(s.contains("NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE, Status.PARTIAL"))
        assertTrue(s.contains("fun partial(): List<Gap>"))
        assertTrue(s.contains("partial_names"))
        assertTrue(s.contains("namespace_predicate"))
        assertTrue(s.contains("idempotency_key"))
    }

    @Test
    fun `the new layer has its own policy version and stays pure JVM`() {
        val s = ProductionSources.read("memory/governor/MemoryWritePolicy.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board10-2\""))
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("security_boundary"))
        assertTrue(s.contains("budget-exceeded"))
        assertTrue(s.contains("untrusted-source-quarantined"))
    }

    @Test
    fun `the ingress guard and the recall scorer are not rewritten`() {
        val guard = ProductionSources.read("memory/guard/MemoryIngressGuard.kt")
        assertTrue(guard.contains("POLICY_VERSION = \"board10-1\""))
        assertTrue(guard.contains("fun admittedBody("))
        val retrieval = ProductionSources.read("memory/retrieval/MemoryRetrieval.kt")
        assertTrue(retrieval.contains("fun evaluate("))
        val facts = ProductionSources.read("data/repository/MemoryFactRepository.kt")
        assertTrue(facts.contains("fun resolveConflict("))
    }

    @Test
    fun `the document describes the new layer without erasing old markers`() {
        val doc = listOf(File("../docs/memory.md"), File("docs/memory.md"))
            .firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "## Board 10 recheck", "MemoryWritePolicy", "namespace predicate",
            "budget-exceeded", "idempotency", "11 provided, 3 partial,",
            "## What already existed", "## Known gaps",
        )) assertTrue("docs/memory.md missing $marker", s.contains(marker))
    }
}
