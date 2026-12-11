package com.openminis.app.provider.contract

/**
 * Machine-readable capability contract for the model-access surface (board 11).
 *
 * Boards 08 / 09 / 10 declared 17 (9/2/6), 18 (10/2/6) and 19 (11/2/6).
 * Board 11 first declared **20 (12/2/6)** — one more PROVIDED row, because
 * this surface carries a whole normalisation layer the others do not have:
 * four wire dialects, four usage dialects and one HTTP error taxonomy behind
 * a single `LLMProvider` interface.
 *
 * The board-11 recheck closes five of the six structural gaps and declares
 * **20 (15/4/1)**:
 *  - **PROVIDED**: API-key pool with weighted round-robin and per-key
 *    cooldown, five-dimension degradation (model / vendor / region / protocol
 *    / business), and stream-event / HTTP error parity.
 *  - **PARTIAL**: per-provider p95 / success / cache / error-diversity
 *    alerting (cost stays token-based), and a four-dialect normalisation
 *    corpus (not a full adapter replay).
 *  - **ABSENT**: a detached, versioned pricing and governance ledger. The
 *    repo deliberately ships no price table, and that trade-off is unchanged.
 *
 * The two original PARTIAL rows are untouched: capability negotiation is
 * still declarative (no probing), and the breaker is still in memory.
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
            residual = "breaker state is in memory and resets on restart; no external recovery anchor; reapprove() is an in-process call, not a governance record",
            mitigation = "observe() / decide() gate the ChatViewModel shouldFallback decision so a correlated capacity event stops receiving same-endpoint retries; every verdict emits a redacted NDJSON line"),

        GapFact(Gap.API_KEY_POOL_ROTATION, Status.PROVIDED,
            "ApiKeyPool: newline / comma / space separated keys per instance, smooth weighted round-robin, per-key cooldown from Retry-After (60 s default, 10 min cap), 6 h quota cooldown and AUTH disable; ProviderRepository.usableApiKey selects, ChatViewModel rotates on 429 and disables on 401; ApiKeyPoolTest pins the ratio, cooldown and the non-reversible ref",
            residual = "weights have no UI; a disabled key returns only when the pool is re-registered (app restart or editing the field); OAuth credentials are refreshed, never pooled",
            mitigation = "a single-key install behaves exactly as before: parse returns one key and select returns it, so the change is inert until a second key exists"),
        GapFact(Gap.MULTI_DIMENSION_FALLBACK, Status.PROVIDED,
            "ProviderDegradationPlan adds five dimensions (MODEL / VENDOR / REGION / PROTOCOL / BUSINESS) on the existing ProviderResilience breaker; buildFallbackProviders filters blocked candidates and, while the primary vendor is open, puts another vendor first; region is the endpoint host, protocol is responses / chat / anthropic / gemini, business is ProviderType; ProviderDegradationPlanTest pins filtering, divergence and allow-one-probe",
            residual = "region is derived from the configured base URL, not a geo-routing table; the plan is in-process and resets on restart",
            mitigation = "when every candidate is blocked, allowOneProbe keeps one request alive instead of returning an empty chain"),
        GapFact(Gap.WIRE_LEVEL_GOLDEN_CORPUS, Status.PARTIAL,
            "ProviderWireGoldenCorpusTest replays one four-dialect corpus in app/src/test/resources/provider-corpus through ProviderUsageParser, ProviderWireContract.postflight and HttpErrorClassifier, asserting the same normalised usage / finish / error facts for every wire",
            residual = "the corpus covers the normalisation layer, not a full adapter replay: request building and SSE parsing still rely on their own snapshot tests",
            mitigation = "the corpus is a single directory any adapter change must pass, so a wire regression can no longer hide behind another adapter's snapshot"),
        GapFact(Gap.PER_PROVIDER_P95_SLO_ALERTING, Status.PARTIAL,
            "ProviderSloMonitor keeps a 96-sample window per provider / model with p50 and p95 TTFT, p95 total, success rate, cache-hit rate and error diversity; alerts fire at p95 > 12 s, success < 80%, three error classes and a 25-point cache collapse; wired once in LLMProvider.streamMessage so every adapter is covered",
            residual = "cost per successful request is token-based (tokensPerSuccess), not currency: CostAttribution still ships no price table",
            mitigation = "a caller with a price can multiply tokensPerSuccess; every alert is a redacted NDJSON line and never blocks the request"),
        GapFact(Gap.DETACHED_PRICING_GOVERNANCE, Status.ABSENT,
            "CostAttribution deliberately ships no price table — 'model prices change faster than an APK ships, so a stale dollar figure is worse than no figure'; pricing is caller-supplied TokenPricing in micros",
            residual = "no detached, versioned, auditable price ledger; no per-request dollar figure anchored outside the process; no budget enforcement at the gateway layer",
            mitigation = "the micros-based estimator avoids a hard-coded currency and keeps every span attribute redaction-safe; ProviderUsageParser's cache subtraction prevents the documented up-to-2x double-billing bug"),
        GapFact(Gap.STREAM_ERROR_FULL_PARITY, Status.PROVIDED,
            "OpenAIProvider's response.failed and bare error events now route through ProviderWireContract.classifyStreamError into the same LLMError shapes as HTTP: rate_limit_exceeded -> RateLimited with detail, server_error -> TransientError 500, overloaded -> 503, quota -> ProviderError 429, overflow -> 400; Anthropic already mapped 529 / 500 / 429 / 401, Chat Completions inline errors go through HttpErrorClassifier; ProviderStreamErrorParityTest pins every family",
            residual = "an SSE frame that carries no Retry-After still cannot invent one; Qoder stays outside the shared table by design",
            mitigation = "the runtime error now carries httpStatus, so group fallback engages on a stream server_error exactly as it does on an HTTP 500"),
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
            "wire_golden_corpus_gap", "cost_per_success_gap",
            "detached_pricing_gap", "governance_anchor_gap", "in_memory_breaker_gap",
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
