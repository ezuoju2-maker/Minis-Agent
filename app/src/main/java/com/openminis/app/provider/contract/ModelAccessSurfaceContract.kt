package com.openminis.app.provider.contract

/**
 * Machine-readable capability contract for the model-access surface (board 11).
 *
 * Boards 08 / 09 / 10 declared 17 (9/2/6), 18 (10/2/6) and 19 (11/2/6).
 * Board 11 declares **20 (12/2/6)** — one more PROVIDED row, because this
 * surface carries a whole normalisation layer the others do not have: four
 * wire dialects, four usage dialects and one HTTP error taxonomy behind a
 * single `LLMProvider` interface. Declaring those ABSENT would erase existing
 * work. `docs/providers.md` already documents most of them.
 *
 * The 2 PARTIAL rows are exactly the two directions board 11 improves without
 * finishing:
 *  - **Capability negotiation / preflight** gains `ProviderWireContract`
 *    with a three-state UNKNOWN and a BLOCK path, but it is still declarative:
 *    it reads catalogue / endpoint metadata, never probes the model, and UNKNOWN
 *    only warns. `docs/providers.md` still says "No cross-provider capability
 *    negotiation"; the matrix is now single, the probing is still absent.
 *  - **Provider resilience / failover** gains `ProviderResilience` (CLOSED /
 *    OPEN / HALF_OPEN, correlated-failure detection, Retry-After cooldown),
 *    but there is still no key pool, no cross-region routing, no external
 *    recovery anchor and no detached health record. State is in memory only.
 *
 * The 6 ABSENT rows are structural. Three are the repo's own Known gaps in
 * `docs/providers.md`: stream-event/HTTP error parity (board 11 adds a
 * classifier but does not rewire the SSE parsers), no wire-level golden corpus
 * for non-OpenAI adapters, and Qoder's divergent text heuristic. The others
 * follow the 2026 gateway literature: key rotation with weighted round-robin,
 * five-dimension degradation (model / vendor / region / protocol / business),
 * per-provider p95 TTFT and cost-per-successful-request SLOs, and a detached
 * pricing / governance ledger. `CostAttribution` deliberately ships no price
 * table — "a stale dollar figure is worse than no figure" — so the absence is
 * a documented trade-off, not an oversight.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * org.json, no network.
 */
object ModelAccessSurfaceContract {

    const val TAG = "model-access-surface"
    const val POLICY_VERSION = "board11-1"
    const val WIRE_DIALECTS = 4
    const val USAGE_DIALECTS = 4
    const val MAX_RETRIES = 3
    const val CONTEXT_WINDOW_FALLBACK = 128_000

    enum class Status { PROVIDED, PARTIAL, ABSENT }

    enum class Gap {
        FOUR_WIRE_DIALECTS,
        UNIFIED_PROVIDER_INTERFACE,
        THINKING_REASONING_PASSBACK,
        PROMPT_CACHING_USAGE_NORMALIZATION,
        UNIFIED_HTTP_ERROR_TAXONOMY,
        RETRY_JITTER_RETRY_AFTER,
        MODEL_GROUP_FALLBACK,
        STREAMING_TOOL_CALL_ACCUMULATION,
        WIRE_HYGIENE,
        MODEL_CATALOG_AGGREGATION,
        CONTEXT_WINDOW_TOKEN_ESTIMATE,
        COST_USAGE_ATTRIBUTION,
        CAPABILITY_NEGOTIATION_PREFLIGHT,
        PROVIDER_RESILIENCE_FAILOVER,
        API_KEY_POOL_ROTATION,
        MULTI_DIMENSION_FALLBACK,
        WIRE_LEVEL_GOLDEN_CORPUS,
        PER_PROVIDER_P95_SLO_ALERTING,
        DETACHED_PRICING_GOVERNANCE,
        STREAM_ERROR_FULL_PARITY,
    }

    data class GapFact(
        val gap: Gap,
        val status: Status,
        val evidence: String,
        val residual: String = "",
        val mitigation: String = "",
    )

    val GAPS: List<GapFact> = listOf(
        GapFact(Gap.FOUR_WIRE_DIALECTS, Status.PROVIDED,
            "docs/providers.md maps four non-interchangeable dialects: Chat Completions, Responses, Anthropic Messages, Gemini generateContent — auth, input field, system, tool declaration / call id / result, end condition and max-output field all differ"),
        GapFact(Gap.UNIFIED_PROVIDER_INTERFACE, Status.PROVIDED,
            "LLMProvider.sendMessage / streamMessage route once through sendMessageClamped / streamMessageClamped; clampThinkingLevel, effectiveMaxOutputTokens and streamTextIsMonolithic apply once; ProviderFactory chooses the adapter"),
        GapFact(Gap.THINKING_REASONING_PASSBACK, Status.PROVIDED,
            "Anthropic thinking block + opaque signature, Gemini thought:true + thoughtSignature, OpenAI reasoning_content / Responses reasoning items; ThinkingRuleResolver / ThinkingWireFormat / ThinkingLevelCatalog own per-family rules, pinned by ThinkingWireGoldenSnapshotTest and GeminiParallelThoughtSignatureTest"),
        GapFact(Gap.PROMPT_CACHING_USAGE_NORMALIZATION, Status.PROVIDED,
            "usage/ProviderUsageParser.kt normalises anthropic / openAIChat / openAIResponses / gemini into one UsageChunk -> LLMUsage, including cache_creation / cache_read / cached_tokens / cachedContentTokenCount and the subtraction that prevents double-billing cached input"),
        GapFact(Gap.UNIFIED_HTTP_ERROR_TAXONOMY, Status.PROVIDED,
            "provider/HttpErrorClassifier.kt replaced four copy-pasted transient tables; 401/403 -> InvalidApiKey, 429 -> RateLimited, OpenAI 503 no_available_providers -> ProviderError, 5xx except 501 -> TransientError using the same RetryPolicy.isRetryableStatus the loop uses"),
        GapFact(Gap.RETRY_JITTER_RETRY_AFTER, Status.PROVIDED,
            "RetryPolicy.MAX_RETRIES=3 with full-jitter exponential ceiling (500ms base, 8s cap), retry-after-ms / retry-after seconds / RFC-1123 date / Gemini gRPC retryDelay parsing, and terminal-quota markers that refuse to retry a dead account"),
        GapFact(Gap.MODEL_GROUP_FALLBACK, Status.PROVIDED,
            "ChatViewModel.buildFallbackProviders() builds a model-group chain with triedEntryIds, isEnabled / hasAnyCredential gates, adoptLoopFallbackBinding() that respects a mid-turn user model switch, and hideUnavailableEntry() for dead service routes"),
        GapFact(Gap.STREAMING_TOOL_CALL_ACCUMULATION, Status.PROVIDED,
            "ChatCompletionsToolPairing / ResponsesToolPairing / ToolPairing accumulate (choice_index, tool_call_index) deltas with an index-0 fallback and require finish_reason=tool_calls + [DONE]; ToolCallDeltaAccumulationTest and ResponsesApiFinishedTest pin it"),
        GapFact(Gap.WIRE_HYGIENE, Status.PROVIDED,
            "WireSanitize, ToolJsonRepair, ImageBudget, DsmlLeak (DSML markup leak guard with its own retry step) and failOnSilentEmptyCompletion / withIdleTimeout in LLMProvider.kt; StreamDropNoFinishTest pins the empty-stream transient path"),
        GapFact(Gap.MODEL_CATALOG_AGGREGATION, Status.PROVIDED,
            "OpenAIModelsApi / AnthropicModelsApi / GeminiModelsApi / CodexModelsApi / OpenRouterModelsApi / XAIModelsApi + ModelsDevApi aggregate fallback, ProviderModelsCache, ModelReleaseIndex ranking and model_overrides export/import round-trip"),
        GapFact(Gap.CONTEXT_WINDOW_TOKEN_ESTIMATE, Status.PROVIDED,
            "BPETokenizer, ModelContextWindowHeuristic.inferContextWindowTokens, LLMModel.contextWindowTokens, ContextPolicy / ContextPressure / ContextOverflowGuard and the board-02 compaction stack; ContextWindowDefaultsTest and ReportedModelLimitsTest pin the values"),
        GapFact(Gap.COST_USAGE_ATTRIBUTION, Status.PROVIDED,
            "observability/CostAttribution.kt turns LLMUsage into redaction-safe MODEL-span attributes (input / output / cache read / cache write / reasoning / context / total) with an optional caller-supplied TokenPricing in micros; CacheHitLedger and PrefixStability track hit rate and prefix drift"),

        GapFact(Gap.CAPABILITY_NEGOTIATION_PREFLIGHT, Status.PARTIAL,
            "board 11 adds ProviderWireContract.preflight(): a nine-capability matrix with a three-state Certainty (DECLARED_TRUE / DECLARED_FALSE / UNKNOWN), a DeclaredSource trust ladder, an Admission (ALLOW / ALLOW_WITH_WARNING / BLOCK) and a context-window provenance check",
            residual = "still declarative: it reads catalogue / endpoint metadata and never probes the model; UNKNOWN only warns, it does not refuse the request; LLMModel and ModelContextWindowHeuristic still carry the hard-coded 128,000-token fallback in parallel; adding a provider still touches several files",
            mitigation = "buildFallbackProviders() skips candidates whose declared capabilities BLOCK the request shape; provider-preflight lines record unknown / blocked counts and the context-window source"),
        GapFact(Gap.PROVIDER_RESILIENCE_FAILOVER, Status.PARTIAL,
            "board 11 adds ProviderResilience: per-provider CLOSED / OPEN / HALF_OPEN breaker, correlated 429/5xx streak detection at 3, Retry-After-driven cooldown (1s–3min cap, 30s base, 5min max), a single half-open recovery probe and FAIL_FAST that hands over to the existing fallback chain",
            residual = "no key pool, no weighted round-robin, no cross-region / protocol / business-level degradation, no external recovery anchor; breaker state is in memory and resets on restart; a reapprove() is an in-process call, not a governance record",
            mitigation = "observe() / decide() gate the ChatViewModel shouldFallback decision so a correlated capacity event stops receiving same-endpoint retries; every verdict emits a redacted NDJSON line"),

        GapFact(Gap.API_KEY_POOL_ROTATION, Status.ABSENT,
            "0 hits for KeyRotator / key_rotation / keyPool / apiKeyPool on the provider path; one credential per ProviderInstance, and hasAnyCredential() is a boolean gate",
            residual = "a 429 on the only key cannot be survived in-process; the llm-keyrot pattern (cool the failed key, scan the pool, wait for the soonest recovery, then cross-provider fallback) does not exist",
            mitigation = "RetryPolicy honours the server's Retry-After and refuses terminal quota errors; ProviderResilience FAIL_FAST moves traffic to a healthy model-group member instead of hammering the saturated key"),
        GapFact(Gap.MULTI_DIMENSION_FALLBACK, Status.ABSENT,
            "only model-level fallback exists (model-group member chain + hideUnavailableEntry); no vendor-, region-, protocol- or business-level degradation dimension",
            residual = "the 2026 gateway literature requires five-dimension degradation with a fault injection test per dimension and automatic recovery; a single-dimension chain has uncovered outage shapes",
            mitigation = "ProviderResilience.OPEN / HALF_OPEN gives the model-level chain a health signal and a recovery probe; the other four dimensions remain unimplemented"),
        GapFact(Gap.WIRE_LEVEL_GOLDEN_CORPUS, Status.ABSENT,
            "docs/providers.md: 'No wire-level golden corpus for non-OpenAI adapters' — Responses / Chat Completions / Anthropic / Gemini snapshot tests cover individual shapes but no single corpus is replayed against all four",
            residual = "a wire regression in one adapter can pass every other adapter's snapshot test; Qoder's HTTP 5... text heuristic still classifies 501 as transient unlike the shared table",
            mitigation = "ProviderWireContract.normalizeFinish() gives all four wires one finish-reason vocabulary while retaining providerReason / providerPath / rawRef; classifyStreamError() gives SSE events an HTTP-equivalent taxonomy"),
        GapFact(Gap.PER_PROVIDER_P95_SLO_ALERTING, Status.ABSENT,
            "StreamPerfMonitor / StreamJitterProbe / RunTrace.traceId exist, but there is no per-provider p50/p95 TTFT histogram, no cost-per-successful-request metric, no cache-hit-rate collapse alert and no error-diversity alert",
            residual = "2026 observability guidance says mean latency hides tail behaviour, retries must not be counted as independent requests, and streaming / non-streaming TTFT must not share one metric; none of those dashboards or alert rules exist",
            mitigation = "CostAttribution exposes redaction-safe token attributes and CacheHitLedger tracks prefix drift, so the raw signals exist for a future SLO layer"),
        GapFact(Gap.DETACHED_PRICING_GOVERNANCE, Status.ABSENT,
            "CostAttribution deliberately ships no price table — 'model prices change faster than an APK ships, so a stale dollar figure is worse than no figure'; pricing is caller-supplied TokenPricing in micros",
            residual = "no detached, versioned, auditable price ledger; no per-request dollar figure anchored outside the process; no budget enforcement at the gateway layer",
            mitigation = "the micros-based estimator avoids a hard-coded currency and keeps every span attribute redaction-safe; ProviderUsageParser's cache subtraction prevents the documented up-to-2x double-billing bug"),
        GapFact(Gap.STREAM_ERROR_FULL_PARITY, Status.ABSENT,
            "docs/providers.md lists this first: a Responses response.failed / server_error becomes TransientError with no httpStatus so group fallback does not engage; rate_limit_exceeded becomes TransientError not RateLimited; Anthropic SSE error events carry no Retry-After",
            residual = "board 11 adds a nine-rule classifier but does NOT rewire the SSE parsers, so the divergence at runtime remains; Qoder stays outside HttpErrorClassifier by design",
            mitigation = "ProviderWireContract.classifyStreamError() maps rate_limit_error / overloaded_error / RESOURCE_EXHAUSTED / server_error / insufficient_quota / context_length_exceeded to a unified family with an HTTP-equivalent status, retryable and fallbackable flags"),
    )

    val BY_GAP: Map<Gap, GapFact> = GAPS.associateBy { it.gap }

    fun status(g: Gap): Status = BY_GAP.getValue(g).status

    fun absent(): List<Gap> = GAPS.filter { it.status == Status.ABSENT }.map { it.gap }

    fun counts(): Triple<Int, Int, Int> = Triple(
        GAPS.count { it.status == Status.PROVIDED },
        GAPS.count { it.status == Status.PARTIAL },
        GAPS.count { it.status == Status.ABSENT },
    )

    /** Compensating controls derived from what is NOT fully provided. */
    fun requiredGates(): List<String> {
        val gates = LinkedHashSet<String>()
        gates += listOf(
            "four_wire_dialects", "unified_provider_interface", "thinking_passback",
            "usage_normalization", "http_error_taxonomy", "retry_jitter",
            "retry_after_hint", "model_group_fallback", "tool_call_accumulation",
            "wire_hygiene", "model_catalog", "context_window_estimate", "cost_attribution",
        )
        if (status(Gap.CAPABILITY_NEGOTIATION_PREFLIGHT) != Status.PROVIDED) {
            gates += listOf("capability_matrix", "three_state_certainty", "unknown_not_true",
                "declared_source_ladder", "preflight_admission", "block_on_declared_false",
                "warn_on_unknown", "context_window_provenance", "fallback_candidate_filter")
        }
        if (status(Gap.PROVIDER_RESILIENCE_FAILOVER) != Status.PROVIDED) {
            gates += listOf("provider_circuit_breaker", "three_state_breaker",
                "correlated_failure_detection", "fail_fast", "cooldown_respects_retry_after",
                "half_open_probe", "reapprove_path", "resilience_audit_line")
        }
        gates += listOf(
            "key_pool_gap", "five_dimension_fallback_gap", "wire_golden_corpus_gap",
            "p95_slo_gap", "cost_per_success_gap", "cache_hit_alert_gap",
            "error_diversity_alert_gap", "detached_pricing_gap", "governance_anchor_gap",
            "stream_error_parity_gap", "classify_stream_error", "in_memory_breaker_gap",
        )
        return gates.toList()
    }

    /** One bounded NDJSON line per request. No key, no URL, no prompt text. */
    fun line(modelId: String = ""): String = buildString(720) {
        val (provided, partial, absent) = counts()
        val gates = requiredGates()
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        if (modelId.isNotEmpty()) {
            append(",\"model\":\"").append(esc(modelId.take(MAX_NAME_CHARS))).append('"')
        }
        append(",\"wire_dialects\":").append(WIRE_DIALECTS)
        append(",\"usage_dialects\":").append(USAGE_DIALECTS)
        append(",\"max_retries\":").append(MAX_RETRIES)
        append(",\"context_window_fallback\":").append(CONTEXT_WINDOW_FALLBACK)
        append(",\"capabilities\":").append(GAPS.size)
        append(",\"provided\":").append(provided)
        append(",\"partial\":").append(partial)
        append(",\"absent\":").append(absent)
        append(",\"absent_names\":\"")
            .append(esc(absent().joinToString(",") { it.name.lowercase() })).append('"')
        append(",\"required_gates\":").append(gates.size)
        append(",\"gates\":\"").append(esc(gates.joinToString(","))).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    private const val MAX_NAME_CHARS = 96

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            '\r' -> sb.append("\\r")
            '\t' -> sb.append("\\t")
            else -> if (ch < ' ') sb.append(' ') else sb.append(ch)
        }
        return sb.toString()
    }
}
