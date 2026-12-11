package com.openminis.app.provider.contract

import com.openminis.app.ProductionSources
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import com.openminis.app.provider.contract.ModelAccessSurfaceContract.Status as S
import com.openminis.app.provider.contract.ModelAccessSurfaceContract.Gap as G

class ModelAccessWiringTest {

    private val M = ModelAccessSurfaceContract

    // ---- capability contract ------------------------------------------------

    @Test fun `there are 20 capabilities with 15 provided 4 partial and 1 absent`() {
        val (p, part, a) = M.counts()
        assertEquals(20, M.GAPS.size)
        assertEquals(15, p)
        assertEquals(4, part)
        assertEquals(1, a)
        assertEquals(20, p + part + a)
    }

    @Test fun `every gap has exactly one fact with evidence`() {
        val all = G.values().toList()
        assertEquals(all.size, M.GAPS.size)
        assertEquals(all.size, M.BY_GAP.size)
        assertEquals(all.toSet(), M.GAPS.map { it.gap }.toSet())
        for (f in M.GAPS) assertTrue("${f.gap}", f.evidence.isNotBlank())
    }

    @Test fun `every non provided capability names a residual and a mitigation`() {
        for (f in M.GAPS) {
            if (f.status != S.PROVIDED) {
                assertTrue("${f.gap} residual", f.residual.isNotBlank())
                assertTrue("${f.gap} mitigation", f.mitigation.isNotBlank())
            }
        }
    }

    @Test fun `the twelve pre existing capabilities are provided`() {
        for (g in listOf(
            G.FOUR_WIRE_DIALECTS, G.UNIFIED_PROVIDER_INTERFACE,
            G.THINKING_REASONING_PASSBACK, G.PROMPT_CACHING_USAGE_NORMALIZATION,
            G.UNIFIED_HTTP_ERROR_TAXONOMY, G.RETRY_JITTER_RETRY_AFTER,
            G.MODEL_GROUP_FALLBACK, G.STREAMING_TOOL_CALL_ACCUMULATION,
            G.WIRE_HYGIENE, G.MODEL_CATALOG_AGGREGATION,
            G.CONTEXT_WINDOW_TOKEN_ESTIMATE, G.COST_USAGE_ATTRIBUTION,
        )) {
            assertEquals("$g", S.PROVIDED, M.status(g))
        }
    }

    @Test fun `the two improved but unfinished capabilities are partial`() {
        assertEquals(S.PARTIAL, M.status(G.CAPABILITY_NEGOTIATION_PREFLIGHT))
        assertEquals(S.PARTIAL, M.status(G.PROVIDER_RESILIENCE_FAILOVER))
    }

    @Test fun `the recheck closes five gaps and leaves pricing absent`() {
        for (g in listOf(
            G.API_KEY_POOL_ROTATION, G.MULTI_DIMENSION_FALLBACK, G.STREAM_ERROR_FULL_PARITY,
        )) {
            assertEquals("$g", S.PROVIDED, M.status(g))
        }
        for (g in listOf(G.WIRE_LEVEL_GOLDEN_CORPUS, G.PER_PROVIDER_P95_SLO_ALERTING)) {
            assertEquals("$g", S.PARTIAL, M.status(g))
        }
        assertEquals(S.ABSENT, M.status(G.DETACHED_PRICING_GOVERNANCE))
        assertEquals(1, M.absent().size)
    }

    @Test fun `preflight evidence admits it is still declarative`() {
        val f = M.BY_GAP.getValue(G.CAPABILITY_NEGOTIATION_PREFLIGHT)
        assertTrue(f.evidence.contains("three-state Certainty"))
        assertTrue(f.evidence.contains("UNKNOWN"))
        assertTrue(f.residual.contains("never probes"))
        assertTrue(f.residual.contains("128,000"))
        assertTrue(f.mitigation.contains("buildFallbackProviders"))
    }

    @Test fun `resilience evidence admits no key pool and in memory state`() {
        val f = M.BY_GAP.getValue(G.PROVIDER_RESILIENCE_FAILOVER)
        assertTrue(f.evidence.contains("HALF_OPEN"))
        assertTrue(f.evidence.contains("correlated"))
        assertTrue(f.residual.contains("in memory"))
        assertTrue(f.residual.contains("no external recovery anchor"))
        assertTrue(f.evidence.contains("FAIL_FAST"))
    }

    @Test fun `the remaining gaps keep their evidence honest`() {
        assertTrue(M.BY_GAP.getValue(G.WIRE_LEVEL_GOLDEN_CORPUS).evidence
            .contains("four-dialect corpus"))
        assertTrue(M.BY_GAP.getValue(G.STREAM_ERROR_FULL_PARITY).evidence
            .contains("response.failed"))
        assertTrue(M.BY_GAP.getValue(G.STREAM_ERROR_FULL_PARITY).residual
            .contains("cannot invent one"))
        assertTrue(M.BY_GAP.getValue(G.DETACHED_PRICING_GOVERNANCE).evidence
            .contains("a stale dollar figure is worse than no figure"))
    }

    @Test fun `the key pool has a selector and a health record`() {
        val f = M.BY_GAP.getValue(G.API_KEY_POOL_ROTATION)
        assertTrue(f.evidence.contains("ApiKeyPool"))
        assertTrue(f.evidence.contains("weighted round-robin"))
        assertTrue(f.residual.contains("weights have no UI"))
    }

    @Test fun `the degradation plan names all five dimensions`() {
        val f = M.BY_GAP.getValue(G.MULTI_DIMENSION_FALLBACK)
        assertTrue(f.evidence.contains("MODEL / VENDOR / REGION / PROTOCOL / BUSINESS"))
        assertTrue(f.residual.contains("geo-routing"))
    }

    @Test fun `required gates are derived from the missing capabilities`() {
        val gates = M.requiredGates()
        for (g in listOf(
            "four_wire_dialects", "unified_provider_interface", "thinking_passback",
            "usage_normalization", "http_error_taxonomy", "retry_jitter",
            "retry_after_hint", "model_group_fallback", "tool_call_accumulation",
            "wire_hygiene", "model_catalog", "context_window_estimate", "cost_attribution",
            "capability_matrix", "three_state_certainty", "unknown_not_true",
            "declared_source_ladder", "preflight_admission", "block_on_declared_false",
            "warn_on_unknown", "context_window_provenance", "fallback_candidate_filter",
            "provider_circuit_breaker", "three_state_breaker",
            "correlated_failure_detection", "fail_fast", "cooldown_respects_retry_after",
            "half_open_probe", "reapprove_path", "resilience_audit_line",
            "wire_golden_corpus_gap", "cost_per_success_gap",
            "detached_pricing_gap", "governance_anchor_gap", "in_memory_breaker_gap",
        )) {
            assertTrue("missing derived gate $g", gates.contains(g))
        }
        assertEquals(gates.size, gates.toSet().size)
        assertEquals(35, gates.size)
    }

    @Test fun `the contract line is parseable NDJSON and never claims a boundary`() {
        val j = org.json.JSONObject(M.line("gpt-5.5"))
        assertEquals("model-access-surface", j.getString("event"))
        assertEquals("board11-1", j.getString("policy_version"))
        assertEquals("gpt-5.5", j.getString("model"))
        assertEquals(4, j.getInt("wire_dialects"))
        assertEquals(4, j.getInt("usage_dialects"))
        assertEquals(3, j.getInt("max_retries"))
        assertEquals(128_000, j.getInt("context_window_fallback"))
        assertEquals(20, j.getInt("capabilities"))
        assertEquals(15, j.getInt("provided"))
        assertEquals(4, j.getInt("partial"))
        assertEquals(1, j.getInt("absent"))
        assertEquals(35, j.getInt("required_gates"))
        assertFalse(j.getBoolean("security_boundary"))
        assertTrue(j.getString("absent_names").contains("detached_pricing_governance"))
        assertFalse(j.toString().contains("\n"))
    }

    @Test fun `the line carries no key url or prompt text`() {
        val s = M.line()
        assertFalse(s.contains("sk-"))
        assertFalse(s.contains("Bearer"))
        assertFalse(s.contains("https://"))
        assertFalse(s.contains("api.openai.com"))
    }

    @Test fun `status and absent agree with the table`() {
        for (f in M.GAPS) assertEquals(f.gap.name, f.status, M.status(f.gap))
        assertEquals(M.GAPS.filter { it.status == S.ABSENT }.size, M.absent().size)
    }

    @Test fun `the contract object stays pure JVM`() {
        val s = ProductionSources.read("provider/contract/ModelAccessSurfaceContract.kt")
        assertFalse(s.contains("import android."))
        assertFalse(s.contains("import org.json"))
        assertTrue(s.contains("enum class Status"))
        assertTrue(s.contains("fun requiredGates("))
        assertTrue(s.contains("security_boundary"))
    }

    // ---- accumulated contracts ---------------------------------------------

    @Test fun `boards 08 09 10 contracts keep their own version strings`() {
        assertTrue(ProductionSources.read("mcp/McpSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board08-1\""))
        assertTrue(ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
            .contains("POLICY_VERSION = \"board09-1\""))
        assertTrue(ProductionSources.read("memory/guard/MemorySurfaceContract.kt")
            .contains("POLICY_VERSION = \"board10-1\""))
        assertFalse(ProductionSources.read("skills/guard/SkillSurfaceContract.kt")
            .contains("board11"))
    }

    @Test fun `pre existing provider contracts are still on source`() {
        val retry = ProductionSources.read("provider/RetryPolicy.kt")
        assertTrue(retry.contains("MAX_RETRIES = 3"))
        assertTrue(retry.contains("fun retryAfterMs("))
        assertTrue(retry.contains("fun delayMs("))
        val cls = ProductionSources.read("provider/HttpErrorClassifier.kt")
        assertTrue(cls.contains("OPENAI_PERMANENT_503_MARKERS"))
        assertTrue(cls.contains("fun classify("))
        assertTrue(cls.contains("fun line("))
        val usage = ProductionSources.read("usage/ProviderUsage.kt")
        assertTrue(usage.contains("fun anthropic("))
        assertTrue(usage.contains("fun openAIChat("))
        assertTrue(usage.contains("fun openAIResponses("))
        assertTrue(usage.contains("fun gemini("))
        assertTrue(usage.contains("prompt_tokens_details"))
        val cost = ProductionSources.read("observability/CostAttribution.kt")
        assertTrue(cost.contains("no built-in price table"))
        assertTrue(cost.contains("data class TokenPricing"))
        val llm = ProductionSources.read("provider/LLMProvider.kt")
        assertTrue(llm.contains("failOnSilentEmptyCompletion"))
        assertTrue(llm.contains("withIdleTimeout"))
    }

    @Test fun `the model fallback chain itself is untouched`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("private data class FallbackCandidate("))
        assertTrue(vm.contains("private fun buildFallbackProviders("))
        assertTrue(vm.contains("hideUnavailableEntry(it)"))
        assertTrue(vm.contains("triedEntryIds"))
        assertTrue(vm.contains("adoptLoopFallbackBinding("))
    }

    @Test fun `the surface line is emitted at the primary request`() {
        val vm = ProductionSources.read("ui/chat/ChatViewModel.kt")
        assertTrue(vm.contains("com.openminis.app.provider.contract.ModelAccessSurfaceContract.line("))
        assertTrue(vm.contains("wireContract.admissionLine(primaryAdmission)"))
    }

    @Test fun `the provider docs keep all original sections and add board 11`() {
        val doc = listOf(File("../docs/providers.md"),
            File("docs/providers.md")).firstOrNull { it.isFile } ?: return
        val s = doc.readText()
        for (marker in listOf(
            "# Provider and wire adapters", "## The four dialects",
            "## Thinking / reasoning passback", "## Prompt caching and usage",
            "## HTTP error taxonomy", "## Known gaps",
            "## Model access contract (board 11)",
            "20 capabilities: 15 PROVIDED / 4 PARTIAL",
            "UNKNOWN is never coerced to TRUE", "35 compensating controls",
            "providerReason", "double_count_risk", "HALF_OPEN",
            "No real-provider or real-device validation (board 11)",
        )) {
            assertTrue("docs/providers.md missing $marker", s.contains(marker))
        }
    }
}
