package com.openminis.app.provider.contract

import java.security.MessageDigest

/**
 * Model-access contract: what a request is allowed to assume before it goes
 * out, and what the response is allowed to keep after it comes back (board 11).
 *
 * The repo already has a very thick provider layer: four wire dialects behind
 * one `LLMProvider`, `HttpErrorClassifier` as the single HTTP taxonomy,
 * `RetryPolicy` with full jitter + Retry-After, `ProviderUsageParser`
 * normalising four usage dialects, model-group fallback, thinking passback,
 * wire hygiene and a `docs/providers.md` that lists its own gaps. Board 11 is
 * a gap-closing pass, not a rewrite.
 *
 * Three of those gaps are structural and show up as repo-wide zero hits:
 *
 * 1. **Capability UNKNOWN was treated as available.** `LLMModel` resolves
 *    `supportsReasoning`, modality flags and `contextWindowTokens` in several
 *    places, with a hard-coded 128,000-token fallback in both `LLMModel` and
 *    `ModelContextWindowHeuristic`. `docs/providers.md` says outright: "No
 *    cross-provider capability negotiation … there is no single matrix". The
 *    production failure mode is documented in the wild: a text-only model
 *    whose vision flag is `null` still gets a 1.6 MB screenshot attached, and
 *    a model with a real 8K window is budgeted at 32K. `preflight()` makes
 *    UNKNOWN a first-class third state instead of silently coercing it to
 *    TRUE, and refuses to send a request that a candidate model has explicitly
 *    declared it cannot serve.
 *
 * 2. **The normalised response loses the provider's own reason.** `LLMResponse`
 *    carries one `stopReason: String?`; `StopReasons` folds `length` /
 *    `max_tokens` / `max_output_tokens` into one boolean and `refusal` /
 *    `content_filter` into another. `HttpErrorClassifier.line()` emits the
 *    internal category but not the original vendor code or its JSON path.
 *    The multi-provider adapter literature is explicit: keep `providerReason`
 *    and `rawRef`, because "偶发空结果 / 工具调用被解析成文本" is otherwise
 *    undiagnosable. `postflight()` maps into a stable enum AND retains the raw
 *    vendor value, its path and a content-free fingerprint.
 *
 * 3. **Stream-event errors do not match HTTP errors.** `docs/providers.md`
 *    lists this as the first Known gap: a Responses `response.failed` with
 *    `server_error` becomes a `TransientError` with no `httpStatus`, so group
 *    fallback does not engage; `rate_limit_exceeded` becomes `TransientError`
 *    rather than `RateLimited`; Anthropic SSE `error` events carry no
 *    Retry-After. `classifyStreamError()` gives those events the same taxonomy
 *    and an HTTP-equivalent status, without touching the stream parsers.
 *
 * Every line carries `security_boundary: false`. Pure JVM: no Android, no
 * org.json, no network, no key material.
 */
object ProviderWireContract {

    const val TAG = "provider-wire-contract"
    const val POLICY_VERSION = "board11-1"

    // ---- capability declaration --------------------------------------------

    enum class Capability { TOOLS, VISION, PDF, AUDIO, VIDEO, REASONING, PROMPT_CACHING, JSON_MODE, PARALLEL_TOOL_CALLS }

    /** The third state is the whole point: UNKNOWN is not TRUE. */
    enum class Certainty { DECLARED_TRUE, DECLARED_FALSE, UNKNOWN }

    enum class DeclaredSource {
        USER_OVERRIDE,      // explicit model_overrides entry — strongest
        ENDPOINT_REPORTED,  // /models or models.dev reported it
        CATALOG,            // built-in LLMModel catalogue
        PROVIDER_DEFAULT,   // guessed from the provider name
        HEURISTIC,          // guessed from the model id substring
        ABSENT,             // nothing at all: the 128,000-token fallback
        ;
        val trust: Int get() = when (this) {
            USER_OVERRIDE -> 5
            ENDPOINT_REPORTED -> 4
            CATALOG -> 3
            PROVIDER_DEFAULT -> 2
            HEURISTIC -> 1
            ABSENT -> 0
        }
    }

    data class Declaration(
        val certainty: Certainty,
        val source: DeclaredSource,
        val note: String = "",
    )

    data class CapabilityMatrix(
        val modelId: String,
        val provider: String,
        val capabilities: Map<Capability, Declaration> = emptyMap(),
        val contextWindowTokens: Int = 0,
        val contextSource: DeclaredSource = DeclaredSource.ABSENT,
    ) {
        fun of(c: Capability): Declaration =
            capabilities[c] ?: Declaration(Certainty.UNKNOWN, DeclaredSource.ABSENT)
    }

    /** Build from the shapes this repo actually has. No invented fields. */
    fun matrix(
        modelId: String,
        provider: String,
        reportedInputModalities: List<String>?,
        supportsReasoning: Boolean?,
        contextWindow: Int?,
        contextSource: DeclaredSource,
        providerDefaultModalities: List<String>? = null,
        cachingReported: Boolean? = null,
    ): CapabilityMatrix {
        // A provider-wide default (LLMModel.effectiveInputModalities) is a
        // GUESS, not a declaration. Only an endpoint-reported modality list
        // can produce DECLARED_TRUE / DECLARED_FALSE; a guess stays UNKNOWN.
        // That is the whole "UNKNOWN is not TRUE" rule: otherwise a text-only
        // custom model inherits Anthropic's VISION_INPUT and gets a screenshot.
        fun modality(name: String): Declaration = when {
            reportedInputModalities != null -> if (name in reportedInputModalities) {
                Declaration(Certainty.DECLARED_TRUE, DeclaredSource.ENDPOINT_REPORTED)
            } else {
                Declaration(Certainty.DECLARED_FALSE, DeclaredSource.ENDPOINT_REPORTED)
            }
            providerDefaultModalities != null -> Declaration(
                Certainty.UNKNOWN, DeclaredSource.PROVIDER_DEFAULT,
                "provider-wide default guess, not an endpoint declaration",
            )
            else -> Declaration(Certainty.UNKNOWN, DeclaredSource.ABSENT)
        }
        fun nullable(v: Boolean?, src: DeclaredSource): Declaration = when (v) {
            null -> Declaration(Certainty.UNKNOWN, DeclaredSource.ABSENT)
            true -> Declaration(Certainty.DECLARED_TRUE, src)
            false -> Declaration(Certainty.DECLARED_FALSE, src)
        }
        val caps = HashMap<Capability, Declaration>()
        caps[Capability.VISION] = modality("image")
        caps[Capability.PDF] = modality("pdf")
        caps[Capability.AUDIO] = modality("audio")
        caps[Capability.VIDEO] = modality("video")
        caps[Capability.REASONING] = nullable(supportsReasoning, DeclaredSource.CATALOG)
        // A tool-capable wire is assumed only when a catalogue says so; the
        // repo has no single "supports tools" field, so UNKNOWN is honest.
        caps[Capability.TOOLS] = Declaration(Certainty.UNKNOWN, DeclaredSource.ABSENT,
            "no single cross-provider tool-capability field in LLMModel")
        caps[Capability.PROMPT_CACHING] = nullable(cachingReported, DeclaredSource.ENDPOINT_REPORTED)
        caps[Capability.JSON_MODE] = Declaration(Certainty.UNKNOWN, DeclaredSource.ABSENT)
        caps[Capability.PARALLEL_TOOL_CALLS] = Declaration(Certainty.UNKNOWN, DeclaredSource.ABSENT)

        val window = contextWindow?.takeIf { it > 0 } ?: 128_000
        val effectiveSource = if (contextWindow != null && contextWindow > 0) {
            contextSource
        } else DeclaredSource.ABSENT
        return CapabilityMatrix(
            modelId = modelId, provider = provider, capabilities = caps,
            contextWindowTokens = window, contextSource = effectiveSource,
        )
    }

    // ---- request shape & admission -----------------------------------------

    data class RequestShape(
        val needsTools: Boolean = false,
        val needsVision: Boolean = false,
        val needsPdf: Boolean = false,
        val needsAudio: Boolean = false,
        val needsVideo: Boolean = false,
        val needsReasoning: Boolean = false,
        val needsCaching: Boolean = false,
        val needsJsonMode: Boolean = false,
        val needsParallelToolCalls: Boolean = false,
        val estimatedInputTokens: Int = 0,
        val maxOutputTokens: Int = 0,
    ) {
        fun required(): List<Capability> = buildList {
            if (needsTools) add(Capability.TOOLS)
            if (needsVision) add(Capability.VISION)
            if (needsPdf) add(Capability.PDF)
            if (needsAudio) add(Capability.AUDIO)
            if (needsVideo) add(Capability.VIDEO)
            if (needsReasoning) add(Capability.REASONING)
            if (needsCaching) add(Capability.PROMPT_CACHING)
            if (needsJsonMode) add(Capability.JSON_MODE)
            if (needsParallelToolCalls) add(Capability.PARALLEL_TOOL_CALLS)
        }
    }

    enum class AdmissionStatus { ALLOW, ALLOW_WITH_WARNING, BLOCK }

    data class Reason(
        val code: String,
        val severity: String,
        val capability: Capability?,
        val suggestion: String,
    )

    data class Admission(
        val modelId: String,
        val status: AdmissionStatus,
        val reasons: List<Reason>,
        val contextWindow: Int,
        val contextSource: DeclaredSource,
        val estimatedTotal: Int,
    ) {
        val admitted: Boolean get() = status != AdmissionStatus.BLOCK
        val unknownCount: Int get() = reasons.count { it.code == "capability-unknown" }
        val blockedCount: Int get() = reasons.count { it.severity == "high" }
    }

    /**
     * Preflight. The two rules that matter:
     *  - DECLARED_FALSE + required → BLOCK (never attach a screenshot to a
     *    text-only model, never fall back to a model that cannot serve the
     *    request).
     *  - UNKNOWN + required → WARN, never silently assume. The caller gets a
     *    concrete mitigation instead of a confusing upstream 400.
     *  - a context window that came from a guess is called out: the repo's
     *    128,000 fallback is not a promise the provider made.
     */
    fun preflight(matrix: CapabilityMatrix, request: RequestShape): Admission {
        val reasons = ArrayList<Reason>(10)
        for (cap in request.required()) {
            val d = matrix.of(cap)
            when (d.certainty) {
                Certainty.DECLARED_FALSE -> reasons.add(Reason(
                    "capability-declared-false", "high", cap,
                    "This model explicitly does not declare ${cap.name.lowercase()}; " +
                        "drop that content or choose a model that reports it.",
                ))
                Certainty.UNKNOWN -> reasons.add(Reason(
                    "capability-unknown", "medium", cap,
                    "Capability ${cap.name.lowercase()} is UNKNOWN (source ${d.source.name.lowercase()}), " +
                        "not confirmed. Do not treat it as available; verify with a probe or " +
                        "add an explicit model_overrides entry before relying on it.",
                ))
                Certainty.DECLARED_TRUE -> Unit
            }
        }
        val estimated = request.estimatedInputTokens + request.maxOutputTokens
        val window = matrix.contextWindowTokens.coerceAtLeast(1)
        if (estimated > window) {
            reasons.add(Reason(
                "context-window-exceeded", "high", null,
                "Estimated $estimated tokens exceeds the declared $window-token window; " +
                    "compact or offload before sending.",
            ))
        } else if (matrix.contextSource.trust <= DeclaredSource.HEURISTIC.trust &&
            estimated * 10 >= window * 9
        ) {
            reasons.add(Reason(
                "context-window-guessed", "medium", null,
                "The $window-token window came from ${matrix.contextSource.name.lowercase()}, " +
                    "not an endpoint report; $estimated estimated tokens is within 10% of it. " +
                    "Leave extra headroom or declare the real limit.",
            ))
        }
        val status = when {
            reasons.any { it.severity == "high" } -> AdmissionStatus.BLOCK
            reasons.isNotEmpty() -> AdmissionStatus.ALLOW_WITH_WARNING
            else -> AdmissionStatus.ALLOW
        }
        return Admission(matrix.modelId, status, reasons, window, matrix.contextSource, estimated)
    }

    // ---- response contract --------------------------------------------------

    enum class Wire { CHAT_COMPLETIONS, RESPONSES, ANTHROPIC, GEMINI }

    enum class FinishReason { STOP, LENGTH, TOOL_CALLS, CONTENT_FILTER, REFUSAL, ERROR, UNKNOWN }

    /** Which dialect counts cached tokens inside `input`. Getting this wrong double-bills. */
    enum class UsageDialect(val inputIncludesCache: Boolean) {
        ANTHROPIC(false),      // input_tokens excludes cache read/write
        OPENAI_CHAT(true),     // prompt_tokens includes cached_tokens
        OPENAI_RESPONSES(true),// input_tokens includes cached_tokens
        GEMINI(true),          // promptTokenCount includes cachedContentTokenCount
        ;
        val label: String get() = name.lowercase()
    }

    data class ResponseEnvelope(
        val wire: Wire,
        val reason: FinishReason,
        /** The vendor's own value, verbatim. Never folded away. */
        val providerReason: String,
        /** Where it came from, e.g. `choices[0].finish_reason`. */
        val providerPath: String,
        /** Content-free fingerprint of the raw value: a reference, not the body. */
        val rawRef: String,
        val dialect: UsageDialect,
        val doubleCountRisk: Boolean,
    )

    private val FINISH_MAP: Map<String, FinishReason> = mapOf(
        "stop" to FinishReason.STOP, "end_turn" to FinishReason.STOP,
        "STOP" to FinishReason.STOP, "finished" to FinishReason.STOP,
        "complete" to FinishReason.STOP, "completed" to FinishReason.STOP,
        "length" to FinishReason.LENGTH, "max_tokens" to FinishReason.LENGTH,
        "max_output_tokens" to FinishReason.LENGTH, "MAX_TOKENS" to FinishReason.LENGTH,
        "model_length" to FinishReason.LENGTH,
        "tool_calls" to FinishReason.TOOL_CALLS, "tool_use" to FinishReason.TOOL_CALLS,
        "function_call" to FinishReason.TOOL_CALLS,
        "content_filter" to FinishReason.CONTENT_FILTER,
        "SAFETY" to FinishReason.CONTENT_FILTER, "PROHIBITED_CONTENT" to FinishReason.CONTENT_FILTER,
        "SPII" to FinishReason.CONTENT_FILTER, "BLOCKLIST" to FinishReason.CONTENT_FILTER,
        "refusal" to FinishReason.REFUSAL, "RECITATION" to FinishReason.REFUSAL,
        "error" to FinishReason.ERROR, "failed" to FinishReason.ERROR,
        "incomplete" to FinishReason.ERROR, "cancelled" to FinishReason.ERROR,
    )

    fun normalizeFinish(raw: String?): FinishReason =
        FINISH_MAP[raw?.trim().orEmpty()] ?: FinishReason.UNKNOWN

    /** Best-effort dialect inference from the provider/model id; never a guess about capability. */
    fun wireOf(provider: String, modelId: String = ""): Wire = when {
        provider.contains("anthropic", ignoreCase = true) ||
            modelId.contains("claude", ignoreCase = true) -> Wire.ANTHROPIC
        provider.contains("gemini", ignoreCase = true) ||
            provider.contains("google", ignoreCase = true) -> Wire.GEMINI
        provider.contains("responses", ignoreCase = true) -> Wire.RESPONSES
        else -> Wire.CHAT_COMPLETIONS
    }

    fun fnv(text: String): String {
        var h = 0xcbf29ce484222325UL
        for (ch in text) {
            h = h xor ch.code.toULong()
            h *= 0x100000001b3UL
        }
        return java.lang.Long.toUnsignedString(h.toLong(), 16).padStart(16, '0')
    }

    /**
     * `rawRef` is a fingerprint, never the response body: a trace should be
     * able to point back at the original vendor value without storing it.
     */
    fun postflight(
        wire: Wire,
        providerReason: String?,
        providerPath: String,
        inputIncludesCacheAlreadySubtracted: Boolean = true,
    ): ResponseEnvelope {
        val raw = providerReason?.trim().orEmpty()
        val dialect = when (wire) {
            Wire.ANTHROPIC -> UsageDialect.ANTHROPIC
            Wire.CHAT_COMPLETIONS -> UsageDialect.OPENAI_CHAT
            Wire.RESPONSES -> UsageDialect.OPENAI_RESPONSES
            Wire.GEMINI -> UsageDialect.GEMINI
        }
        // ProviderUsageParser subtracts cached tokens on OpenAI/Gemini wires.
        // If a caller did NOT subtract, those tokens are billed twice.
        val risk = dialect.inputIncludesCache && !inputIncludesCacheAlreadySubtracted
        return ResponseEnvelope(
            wire = wire, reason = normalizeFinish(raw), providerReason = raw,
            providerPath = providerPath, rawRef = fnv("$wire|$providerPath|$raw"),
            dialect = dialect, doubleCountRisk = risk,
        )
    }

    // ---- stream-event error parity -----------------------------------------

    enum class ErrorFamily { RATE_LIMIT, CAPACITY, QUOTA, AUTH, OVERFLOW, TRANSIENT, PERMANENT }

    data class StreamError(
        val family: ErrorFamily,
        val httpEquivalent: Int,
        val retryable: Boolean,
        val fallbackable: Boolean,
        val rule: String,
    )

    private val STREAM_ERROR_PATTERNS: List<Triple<String, StreamError, Regex>> = listOf(
        Triple("rate-limit-sse", StreamError(ErrorFamily.RATE_LIMIT, 429, true, true, "rate-limit-sse"),
            Regex("""(?i)\b(rate_limit_error|rate_limit_exceeded|RESOURCE_EXHAUSTED|too_many_requests|429)\b""")),
        Triple("capacity-overload", StreamError(ErrorFamily.CAPACITY, 503, true, true, "capacity-overload"),
            Regex("""(?i)\b(overloaded_error|no_available_providers|UNAVAILABLE|model_overloaded|capacity_exceeded)\b""")),
        Triple("quota-terminal", StreamError(ErrorFamily.QUOTA, 429, false, true, "quota-terminal"),
            Regex("""(?i)\b(insufficient_quota|quota_exceeded|billing_hard_limit|余额不足|额度不足)\b""")),
        Triple("auth", StreamError(ErrorFamily.AUTH, 401, false, true, "auth"),
            Regex("""(?i)\b(invalid_api_key|authentication_error|permission_denied|PERMISSION_DENIED|unauthenticated|expired_token)\b""")),
        Triple("context-overflow", StreamError(ErrorFamily.OVERFLOW, 400, false, false, "context-overflow"),
            Regex("""(?i)\b(context_length_exceeded|maximum_context_length|prompt_too_long|context_window_exceeded|请求上下文过长)\b""")),
        Triple("model-not-found", StreamError(ErrorFamily.PERMANENT, 404, false, true, "model-not-found"),
            Regex("""(?i)\b(model_not_found|NOT_FOUND|service_info_not_found|unknown_model)\b""")),
        Triple("content-filter", StreamError(ErrorFamily.PERMANENT, 400, false, false, "content-filter"),
            Regex("""(?i)\b(content_filter|SAFETY|PROHIBITED_CONTENT|blocked_by_safety|response\.refusal)\b""")),
        Triple("server-transient", StreamError(ErrorFamily.TRANSIENT, 500, true, true, "server-transient"),
            Regex("""(?i)\b(server_error|api_error|internal_error|deadline_exceeded|INTERNAL|stream_error)\b""")),
        Triple("invalid-request", StreamError(ErrorFamily.PERMANENT, 400, false, false, "invalid-request"),
            Regex("""(?i)\b(invalid_request_error|bad_request|INVALID_ARGUMENT|malformed_request)\b""")),
    )

    fun classifyStreamError(eventType: String?, detail: String?): StreamError? {
        val text = "${eventType.orEmpty()} ${detail.orEmpty()}"
        if (text.isBlank()) return null
        for ((_, err, re) in STREAM_ERROR_PATTERNS) {
            if (re.containsMatchIn(text)) return err
        }
        return null
    }

    fun streamErrorCount(): Int = STREAM_ERROR_PATTERNS.size

    // ---- audit --------------------------------------------------------------

    fun admissionLine(a: Admission): String = buildString(360) {
        append("{\"event\":\"provider-preflight\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"model\":\"").append(esc(a.modelId.take(96))).append('"')
        append(",\"status\":\"").append(a.status.name.lowercase()).append('"')
        append(",\"context_window\":").append(a.contextWindow)
        append(",\"context_source\":\"").append(a.contextSource.name.lowercase()).append('"')
        append(",\"estimated_total\":").append(a.estimatedTotal)
        append(",\"unknown\":").append(a.unknownCount)
        append(",\"blocked\":").append(a.blockedCount)
        append(",\"codes\":\"").append(esc(a.reasons.joinToString(",") { it.code })).append('"')
        append(",\"security_boundary\":false")
        append('}')
    }

    fun responseLine(e: ResponseEnvelope): String = buildString(320) {
        append("{\"event\":\"provider-postflight\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"wire\":\"").append(e.wire.name.lowercase()).append('"')
        append(",\"reason\":\"").append(e.reason.name.lowercase()).append('"')
        append(",\"provider_reason\":\"").append(esc(e.providerReason.take(64))).append('"')
        append(",\"provider_path\":\"").append(esc(e.providerPath.take(64))).append('"')
        append(",\"raw_ref\":\"").append(e.rawRef).append('"')
        append(",\"usage_dialect\":\"").append(e.dialect.label).append('"')
        append(",\"double_count_risk\":").append(e.doubleCountRisk)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun streamErrorLine(err: StreamError): String = buildString(220) {
        append("{\"event\":\"provider-stream-error\"")
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"family\":\"").append(err.family.name.lowercase()).append('"')
        append(",\"rule\":\"").append(err.rule).append('"')
        append(",\"http_equivalent\":").append(err.httpEquivalent)
        append(",\"retryable\":").append(err.retryable)
        append(",\"fallbackable\":").append(err.fallbackable)
        append(",\"security_boundary\":false")
        append('}')
    }

    fun audit(): String = buildString(180) {
        append("{\"finish_values\":").append(FINISH_MAP.size)
        append(",\"stream_error_rules\":").append(STREAM_ERROR_PATTERNS.size)
        append(",\"capabilities\":").append(Capability.values().size)
        append(",\"certainties\":").append(Certainty.values().size)
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append('}')
    }

    fun sha256Hex(text: String): String {
        val b = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(64)
        for (x in b) sb.append(String.format("%02x", x.toInt() and 0xff))
        return sb.toString()
    }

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
