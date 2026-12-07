package com.openminis.app.observability

/**
 * Token accounting for MODEL spans.
 *
 * `LLMUsage` is already normalised across the four provider dialects in
 * `usage/ProviderUsage.kt`; this object only turns it into redaction-safe
 * span attributes. There is deliberately **no built-in price table**: model
 * prices change faster than an APK ships, so a stale dollar figure is worse
 * than no figure. Callers that know the current rate pass a [TokenPricing]
 * and get an estimate in micros (1e-6 of the currency unit).
 */
data class TokenUsage(
    val inputTokens: Long = 0L,
    val outputTokens: Long = 0L,
    val cacheReadTokens: Long = 0L,
    val cacheWriteTokens: Long = 0L,
    val reasoningTokens: Long = 0L,
    val contextTokens: Long = 0L,
) {
    val totalTokens: Long
        get() = inputTokens + outputTokens + cacheReadTokens + cacheWriteTokens

    /** Keys match `TraceRedaction.SAFE_KEYS` so values survive verbatim. */
    fun attributes(): Map<String, String> = mapOf(
        "input_tokens" to inputTokens.toString(),
        "output_tokens" to outputTokens.toString(),
        "cache_read_tokens" to cacheReadTokens.toString(),
        "cache_write_tokens" to cacheWriteTokens.toString(),
        "reasoning_tokens" to reasoningTokens.toString(),
        "context_tokens" to contextTokens.toString(),
        "total_tokens" to totalTokens.toString(),
    )

    /** Streaming chunks repeat the merged total; identical payloads are one span. */
    fun key(): String =
        "$inputTokens/$outputTokens/$cacheReadTokens/$cacheWriteTokens/$reasoningTokens/$contextTokens"

    companion object {
        val ZERO = TokenUsage()
    }
}

/** Rates are micros per million tokens, never a hard-coded currency. */
data class TokenPricing(
    val inputPerMillionMicros: Long,
    val outputPerMillionMicros: Long,
    val cacheReadPerMillionMicros: Long = 0L,
    val cacheWritePerMillionMicros: Long = 0L,
) {
    init {
        require(inputPerMillionMicros >= 0L && outputPerMillionMicros >= 0L &&
            cacheReadPerMillionMicros >= 0L && cacheWritePerMillionMicros >= 0L) {
            "pricing rates must be non-negative"
        }
    }

    fun estimateMicros(usage: TokenUsage): Long =
        micros(usage.inputTokens, inputPerMillionMicros) +
            micros(usage.outputTokens, outputPerMillionMicros) +
            micros(usage.cacheReadTokens, cacheReadPerMillionMicros) +
            micros(usage.cacheWriteTokens, cacheWritePerMillionMicros)

    private fun micros(tokens: Long, rate: Long): Long =
        if (tokens <= 0L || rate <= 0L) 0L else (tokens * rate) / 1_000_000L
}

object CostAttribution {

    fun from(usage: com.openminis.app.data.model.LLMUsage?): TokenUsage {
        if (usage == null) return TokenUsage.ZERO
        return TokenUsage(
            inputTokens = nonNegative(usage.inputTokens),
            outputTokens = nonNegative(usage.outputTokens),
            cacheReadTokens = nonNegative(usage.cacheReadInputTokens),
            cacheWriteTokens = nonNegative(usage.cacheCreationInputTokens),
            reasoningTokens = nonNegative(usage.reasoningTokens),
            contextTokens = nonNegative(usage.latestContextTokens),
        )
    }

    fun estimatedMicros(usage: TokenUsage, pricing: TokenPricing): Long =
        pricing.estimateMicros(usage)

    private fun nonNegative(value: Int?): Long = (value ?: 0).toLong().coerceAtLeast(0L)
}
