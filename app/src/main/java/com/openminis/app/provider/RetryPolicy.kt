package com.openminis.app.provider

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Random

/**
 * One place that decides whether a failed request is worth another try and how
 * long to wait. Providers used to collapse every 429 into one label and retry on
 * a fixed 1/2/4s ladder, which ignores what the server actually asked for.
 */
object RetryPolicy {

    /** Retries after the first attempt, per turn. */
    const val MAX_RETRIES = 3

    private const val BASE_MS = 500L
    private const val CAP_MS = 8_000L
    private const val HINT_CAP_MS = 60_000L

    fun isRetryableStatus(status: Int?): Boolean {
        if (status == null) return false
        return status == 408 || status == 409 || status == 425 || status == 429 || (status >= 500 && status != 501)
    }

    /**
     * Server-side "when to come back", in ms: `retry-after-ms`, `retry-after`
     * (seconds or an HTTP date), or the gRPC `retryDelay` that Gemini embeds in
     * its error body. Null when the server said nothing.
     */
    fun retryAfterMs(
        headers: Map<String, String>?,
        body: String?,
        nowMs: Long = System.currentTimeMillis(),
    ): Long? {
        // Order matters: the millisecond hint is strictly more precise than the
        // second one, so it wins even if it appears later in the header map.
        headers?.entries?.firstOrNull { it.key.equals("retry-after-ms", ignoreCase = true) }?.value
            ?.trim()?.toDoubleOrNull()?.let { return it.toLong().coerceIn(0, HINT_CAP_MS) }
        headers?.entries?.firstOrNull { it.key.equals("retry-after", ignoreCase = true) }?.value
            ?.trim()?.let { raw ->
                raw.toDoubleOrNull()?.let { return (it * 1000).toLong().coerceIn(0, HINT_CAP_MS) }
                runCatching {
                    ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
                }.getOrNull()?.let { return (it - nowMs).coerceIn(0, HINT_CAP_MS) }
            }
        if (body == null) return null
        RETRY_DELAY.find(body)?.groupValues?.get(1)?.toDoubleOrNull()
            ?.let { return (it * 1000).toLong().coerceIn(0, HINT_CAP_MS) }
        return null
    }

    /** Convenience for OkHttp responses. */
    fun retryAfterOf(headers: okhttp3.Headers?, body: String?): Long? {
        if (headers == null) return retryAfterMs(null, body)
        val map = HashMap<String, String>()
        for (name in headers.names()) map[name] = headers.get(name).orEmpty()
        return retryAfterMs(map, body)
    }

    /**
     * Full jitter over an exponential ceiling, or exactly what the server asked
     * for. Attempt is 1-based.
     */
    fun delayMs(attempt: Int, retryAfterMs: Long? = null, random: Random = Random()): Long {
        if (retryAfterMs != null) return retryAfterMs.coerceIn(0, HINT_CAP_MS)
        val ceiling = (BASE_MS shl attempt.coerceIn(1, 5)).coerceAtMost(CAP_MS)
        // nextDouble() rather than nextLong(bound): the bounded overload is a
        // Java 17 API and is not present on older Android runtimes.
        return 1 + (random.nextDouble() * ceiling).toLong()
    }

    /**
     * Null means "do not retry this one" — either it is not a transient failure,
     * or the account itself is out (quota/billing), where waiting cannot help.
     */
    fun retryDelayFor(attempt: Int, error: Throwable?, random: Random = Random()): Long? {
        val llm = error as? com.openminis.app.data.model.LLMError ?: return null
        val retryable = llm is com.openminis.app.data.model.LLMError.NetworkError ||
            llm is com.openminis.app.data.model.LLMError.TransientError ||
            isRetryableStatus(llm.statusCode)
        if (!retryable) return null
        if (isTerminalQuotaError(llm)) return null
        return delayMs(attempt, llm.retryAfterHintMs, random)
    }

    private fun isTerminalQuotaError(error: com.openminis.app.data.model.LLMError): Boolean {
        val text = (error.message.orEmpty() + " " + (error as? com.openminis.app.data.model.LLMError.ProviderError)?.detail.orEmpty())
            .lowercase()
        return TERMINAL_QUOTA_MARKERS.any { text.contains(it) }
    }

    private val TERMINAL_QUOTA_MARKERS = listOf(
        "insufficient_quota", "quota_exceeded", "exceeded your current quota",
        "billing", "余额不足", "额度不足", "欠费",
    )

    private val RETRY_DELAY = Regex(""""retryDelay"\s*:\s*"(\d+(?:\.\d+)?)s"""")
}
