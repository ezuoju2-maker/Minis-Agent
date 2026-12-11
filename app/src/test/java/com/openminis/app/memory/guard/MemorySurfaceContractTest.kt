package com.openminis.app.memory.guard

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MemorySurfaceContractTest {

    @Test fun `there are 20 capabilities with 11 provided 3 partial and 6 absent`() {
        val (p, part, a) = MemorySurfaceContract.counts()
        assertEquals(20, MemorySurfaceContract.GAPS.size)
        assertEquals(11, p)
        assertEquals(3, part)
        assertEquals(6, a)
        assertEquals(20, p + part + a)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = MemorySurfaceContract.Gap.values().toList()
        assertEquals(all.size, MemorySurfaceContract.GAPS.size)
        assertEquals(all.size, MemorySurfaceContract.BY_GAP.size)
        assertEquals(all.toSet(), MemorySurfaceContract.GAPS.map { it.gap }.toSet())
        for (f in MemorySurfaceContract.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in MemorySurfaceContract.GAPS) {
            if (f.status != MemorySurfaceContract.Status.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the eleven pre existing capabilities are provided`() {
        for (g in listOf(
            MemorySurfaceContract.Gap.FOUR_TIER_MEMORY,
            MemorySurfaceContract.Gap.AUTO_INJECTION,
            MemorySurfaceContract.Gap.GLOBAL_MEMORY,
            MemorySurfaceContract.Gap.STRUCTURED_FACTS,
            MemorySurfaceContract.Gap.SALIENCE_SCORING,
            MemorySurfaceContract.Gap.TRACE_DECAY,
            MemorySurfaceContract.Gap.HYBRID_RETRIEVAL,
            MemorySurfaceContract.Gap.GOLDEN_EVAL,
            MemorySurfaceContract.Gap.REVOCATION,
            MemorySurfaceContract.Gap.SESSION_SCOPING,
            MemorySurfaceContract.Gap.CONTEXT_COMPACTION,
        )) {
            assertEquals("$g", MemorySurfaceContract.Status.PROVIDED, MemorySurfaceContract.status(g))
        }
    }

    @Test fun `the three improved but unfinished capabilities are partial`() {
        for (g in listOf(
            MemorySurfaceContract.Gap.MEMORY_POISONING_DEFENSE,
            MemorySurfaceContract.Gap.KNOWLEDGE_UPDATE_RESOLUTION,
            MemorySurfaceContract.Gap.NAMESPACE_ISOLATION_AND_IDEMPOTENT_WRITE,
        )) {
            assertEquals("$g", MemorySurfaceContract.Status.PARTIAL,
                MemorySurfaceContract.status(g))
        }
        assertEquals(3, MemorySurfaceContract.partial().size)
    }

    @Test fun `the six structural gaps stay absent`() {
        for (g in listOf(
            MemorySurfaceContract.Gap.SEMANTIC_EMBEDDING_RECALL,
            MemorySurfaceContract.Gap.TEMPORAL_REASONING,
            MemorySurfaceContract.Gap.ABSTENTION,
            MemorySurfaceContract.Gap.CONSOLIDATION_ADAPTIVE_FORGETTING,
            MemorySurfaceContract.Gap.GRAPH_ENTITY_MEMORY,
            MemorySurfaceContract.Gap.MEMORY_GOVERNANCE_AUDIT_CHAIN,
        )) {
            assertEquals("$g", MemorySurfaceContract.Status.ABSENT, MemorySurfaceContract.status(g))
        }
        assertEquals(6, MemorySurfaceContract.absent().size)
        assertEquals(3, MemorySurfaceContract.partial().size)
    }

    @Test fun `the poisoning fact admits regex is not a boundary`() {
        val f = MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.MEMORY_POISONING_DEFENSE)
        assertTrue(f.evidence.contains("MINJA"))
        assertTrue(f.residual.contains("heuristic") || f.residual.contains("paraphrased"))
        assertTrue(f.residual.contains("pins live in memory"))
        assertTrue(f.mitigation.contains("BOUNDARY_NOTICE"))
    }

    @Test fun `the knowledge update fact names the immortal old fact`() {
        val f = MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.KNOWLEDGE_UPDATE_RESOLUTION)
        assertTrue(f.evidence.contains("supersede"))
        assertTrue(f.evidence.contains("priorValues"))
        assertTrue(f.residual.contains("rule-based"))
    }

    @Test fun `the semantic gap cites the documented trade off`() {
        val f = MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.SEMANTIC_EMBEDDING_RECALL)
        assertTrue(f.evidence.contains("FNV"))
        assertTrue(f.residual.contains("remote work") &&
            f.residual.contains("distributed workforce"))
    }

    @Test fun `the temporal and abstention gaps cite LongMemEval`() {
        assertTrue(MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.TEMPORAL_REASONING).residual.contains("LongMemEval"))
        assertTrue(MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.ABSTENTION).residual.contains("LongMemEval"))
    }

    @Test fun `the consolidation gap quotes the context engineering doc`() {
        val f = MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.CONSOLIDATION_ADAPTIVE_FORGETTING)
        assertTrue(f.evidence.contains("no sleep-phase consolidation"))
    }

    @Test fun `the governance gap points at board 04`() {
        val f = MemorySurfaceContract.BY_GAP.getValue(
            MemorySurfaceContract.Gap.MEMORY_GOVERNANCE_AUDIT_CHAIN)
        assertTrue(f.evidence.contains("AuditChain"))
        assertTrue(f.residual.contains("persistent memory outlives every session"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = MemorySurfaceContract.requiredGates()
        for (g in listOf(
            "four_tier_memory", "auto_injection", "global_memory", "structured_facts",
            "salience_scoring", "trace_decay", "hybrid_retrieval", "golden_eval",
            "revocation", "session_scoping", "context_compaction",
            "memory_ingress_guard", "write_time_scan", "injection_time_reverify",
            "provenance_grade", "taint_ledger_link", "minja_patterns",
            "hidden_unicode_scan", "boundary_notice", "body_withhold",
            "reapproval_on_tamper", "explicit_supersede", "revision_counter",
            "prior_values_history", "conflict_resolution_rules", "session_citation",
            "semantic_gap", "lexical_fallback", "rrf_fusion", "golden_regression",
            "temporal_reasoning_gap", "abstention_gap", "confabulation_gap",
            "consolidation_gap", "adaptive_forgetting_gap", "injection_budget",
            "graph_memory_gap", "audit_chain_gap", "governance_anchor_gap",
            "detached_signature_gap",
            "namespace_predicate", "idempotency_key", "write_policy_decision",
            "recall_budget_gate", "tombstone_revocation",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
    }

    @Test fun `the contract line is parseable NDJSON and never claims a boundary`() {
        val j = org.json.JSONObject(MemorySurfaceContract.line("global"))
        assertEquals("memory-surface", j.getString("event"))
        assertEquals("board10-1", j.getString("policy_version"))
        assertEquals("global", j.getString("memory"))
        assertEquals(2_000, j.getInt("fact_capacity"))
        assertEquals(30, j.getInt("half_life_days"))
        assertEquals(200, j.getInt("inject_line_cap"))
        assertEquals(30, j.getInt("lookback_days"))
        assertEquals(3, j.getInt("recent_files"))
        assertEquals(20, j.getInt("capabilities"))
        assertEquals(11, j.getInt("provided"))
        assertEquals(3, j.getInt("partial"))
        assertEquals(6, j.getInt("absent"))
        assertTrue(j.getString("partial_names").contains("namespace_isolation_and_idempotent_write"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("temporal_reasoning"))
        assertTrue(j.getString("absent_names").contains("abstention"))
        assertTrue(j.getInt("required_gates") > 0)
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no memory content token or url`() {
        val s = MemorySurfaceContract.line()
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("GITHUB_TOKEN"))
        assertFalse(s.contains("metric units"))
        assertFalse(s.contains("Ignore previous"))
    }

    @Test fun `status and absent agree with the table`() {
        for (f in MemorySurfaceContract.GAPS) {
            assertEquals(f.gap.name, f.status, MemorySurfaceContract.status(f.gap))
        }
        assertEquals(MemorySurfaceContract.GAPS.filter {
            it.status == MemorySurfaceContract.Status.ABSENT }.size,
            MemorySurfaceContract.absent().size)
    }

    @Test fun `board 09 contract is still 18 and untouched by board 10`() {
        val s = ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
        assertTrue(s.contains("POLICY_VERSION = \"board09-1\""))
        assertTrue(s.contains("val GAPS: List<GapFact>"))
        assertFalse(s.contains("board10"))
    }

    @Test fun `the contract object stays pure JVM`() {
        val s = ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
    }

    @Test fun `the surface line is wired at write injection and prompt build`() {
        val repo = ProductionSources.read("data/repository/MemoryRepository.kt")
        assertTrue(repo.contains("MemorySurfaceContract.line(\"daily:\$fileName\")"))
        assertTrue(repo.contains("MemorySurfaceContract.line(\"global\")"))
        assertTrue(repo.contains("MemorySurfaceContract.line(\"recent-daily\")"))
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("com.openminis.app.memory.guard.MemorySurfaceContract.line()"))
    }

    @Test fun `the document covers the three gaps and the known gaps`() {
        val doc = listOf(File("../docs/memory.md"), File("docs/memory.md")).firstOrNull { it.isFile }
            ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# Memory", "## What already existed",
            "## Three gaps and the additive controls (board 10)",
            "## Capability contract", "## Verification", "## Known gaps",
            "11 provided, 3 partial,\n6 absent", "security_boundary: false",
            "## Board 10 recheck", "MemoryWritePolicy", "namespace predicate",
            "U+E0000", "MINJA", "LongMemEval", "16 pattern families",
            "MemoryIngressGuard", "MemorySurfaceContract", "admittedBody()",
            "FNV-1a 64 + SHA-256", "CONTENT_CHANGED", "BOUNDARY_NOTICE",
            "supersede", "priorValues", "GLOBAL.md", "file_edit",
            "sleep-phase consolidation", "No real-device validation",
        )) {
            assertTrue("docs/memory.md missing $marker", s.contains(marker))
        }
    }
}
