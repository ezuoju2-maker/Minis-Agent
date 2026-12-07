package com.openminis.app.provider

import com.openminis.app.data.model.LLMError
import okhttp3.Headers

/**
 * One HTTP error taxonomy for every wire protocol.
 *
 * Before this, `mapHttpError` was copy-pasted into OpenAIProvider,
 * AnthropicProvider and GeminiProvider. Each copy carried its own
 * `transientCodes = setOf(500, 502, 503, 504, 529)`, so the same status code
 * meant "retry this model" or "switch model now" depending on which adapter
 * answered. RetryPolicy had a *fourth* table (`408/409/425/429/5xx except
 * 501`) used by the loop. A 408 or a 522 therefore became a `ProviderError`
 * in the adapter while the loop still considered its status retryable — two
 * vocabularies for one failure.
 *
 * This object owns the classification. The adapters keep only their wire's
 * error *message* shape (which ContextOverflowGuard and the UI depend on) and
 * delegate the decision here. The single source of truth for "is this status
 * transient" is `RetryPolicy.isRetryableStatus`, the same function the loop
 * uses to decide on a back-off.
 *
 * Qoder is deliberately NOT routed through here: its failures are business
 * codes (`105`, `10605`, `402`…) where HTTP 403 means "queued, wait", not
 * "bad key". That divergence is documented in docs/providers.md.
 */
object HttpErrorClassifier {

    const val TAG = "provider-error"

    enum class Wire(val label: String) {
        OPENAI("openai"),
        ANTHROPIC("anthropic"),
        GEMINI("gemini"),
    }

    /**
     * OpenAI-compatible relays use 503 for "this upstream has no capacity for
     * that model". Retrying the same model cannot help; the group must switch.
     * `FallbackTriggerClassificationTest` pins this as a permanent 5xx.
     */
    val OPENAI_PERMANENT_503_MARKERS = listOf("no_available_providers", "model_not_found")

    /**
     * @param detail the provider's own error message, formatted by the adapter.
     *   Classification never rewrites it: overflow detection and the UI both
     *   read the leading `[code]` / `[error_type]` prefix.
     */
    fun classify(
        status: Int,
        body: String,
        headers: Headers?,
        wire: Wire,
        detail: String,
    ): LLMError {
        val retryAfter = RetryPolicy.retryAfterOf(headers, body)
        if (status == 401 || status == 403) return LLMError.InvalidApiKey()
        if (status == 429) return LLMError.RateLimited(retryAfter)

        if (wire == Wire.OPENAI && status == 503 &&
            OPENAI_PERMANENT_503_MARKERS.any { body.contains(it) }
        ) {
            return LLMError.ProviderError(detail, httpStatus = status, retryAfterMs = retryAfter)
        }

        // One table, shared with the loop: every 5xx except 501 (the explicit
        // "not implemented" carve-out in RetryPolicy) is transient in *every*
        // adapter. Before, 505 / 520 / 522 / 524 fell through to ProviderError
        // in all three copies even though the loop still treated their status
        // as retryable — two vocabularies for one failure.
        //
        // 408 / 409 / 425 stay ProviderError on purpose. They carry their
        // httpStatus, so the loop retries them via isRetryableStatus(statusCode)
        // and, once retries are exhausted, isFallbackable still switches model.
        // Reclassifying them as TransientError would silently drop that
        // fallback path. docs/providers.md documents the two channels.
        if (status in 500..599 && RetryPolicy.isRetryableStatus(status)) {
            return LLMError.TransientError(detail, httpStatus = status, retryAfterMs = retryAfter)
        }
        return LLMError.ProviderError(detail, httpStatus = status, retryAfterMs = retryAfter)
    }

    /** Category name for logging; keeps dashboards on stable ids, not prose. */
    fun category(error: LLMError): String = when (error) {
        is LLMError.InvalidApiKey -> "auth"
        is LLMError.RateLimited -> "rate-limit"
        is LLMError.TransientError -> "transient"
        is LLMError.ProviderError -> "permanent"
        else -> "other"
    }

    /** Single-line NDJSON so a bad classification is diagnosable after the fact. */
    fun line(wire: Wire, status: Int, error: LLMError): String = buildString(220) {
        append("{\"wire\":\"").append(wire.label).append('"')
        append(",\"status\":").append(status)
        append(",\"category\":\"").append(category(error)).append('"')
        append(",\"class\":\"").append(error.javaClass.simpleName).append('"')
        append(",\"http_status\":").append(error.statusCode ?: -1)
        append(",\"retry_after_ms\":").append(error.retryAfterHintMs ?: -1)
        append(",\"server_error\":").append(error.isHttpServerError)
        append('}')
    }
}
