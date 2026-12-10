package com.openminis.app.data.context

/**
 * Prompt-cache hit rate as a first-class, per-turn metric.
 *
 * Providers report cached input differently (Anthropic cache_read_input_tokens,
 * OpenAI prompt_tokens_details.cached_tokens, DeepSeek prompt_cache_hit_tokens).
 * The usage line alone does not say whether a run is actually reusing its
 * prefix. A hit rate near zero on a workload designed for caching means a
 * timestamp, an unsorted tool schema or a compaction moved into the front of
 * the prompt. This ledger turns that into a number and a diagnosis on every
 * turn, with a rolling window so one warm-up miss does not raise an alarm.
 *
 * Pure JVM, no Android, no org.json: safe to call on every turn and to assert
 * in a unit test.
 */
class CacheHitLedger(private val window: Int = 8) {

    init { require(window > 0) { "window must be positive" } }

    data class Sample(
        val turn: Int,
        val inputTokens: Int,
        val cacheReadTokens: Int,
        val cacheWriteTokens: Int,
        val hitRate: Double,
        val rollingHitRate: Double,
        val lowStreak: Int,
        val diagnosis: String,
        val usageMissing: Boolean = false,
    )

    private val rates = ArrayDeque<Double>()
    private var streak = 0
    private var samples = 0

    fun record(
        turn: Int,
        inputTokens: Int,
        cacheReadTokens: Int,
        cacheWriteTokens: Int,
    ): Sample {
        val input = inputTokens.coerceAtLeast(0)
        val read = cacheReadTokens.coerceAtLeast(0)
        val write = cacheWriteTokens.coerceAtLeast(0)
        val total = input + read + write
        val usageMissing = total <= 0
        val hit = if (total > 0) read.toDouble() / total.toDouble() else 0.0

        // A dropped stream may never deliver its final usage chunk. Treating
        // that missing data as a 0% hit rate both poisons the rolling mean and
        // advances the low-hit streak, so a transport fault looks like a broken
        // prompt prefix. Absent data is not evidence either way.
        if (!usageMissing) {
            if (rates.size >= window) rates.removeFirst()
            rates.addLast(hit)
        }
        val rolling = if (rates.isEmpty()) 0.0 else rates.average()

        val cacheReported = read > 0 || write > 0
        streak = when {
            usageMissing -> streak
            !cacheReported || (total > 0 && hit < LOW_HIT_THRESHOLD) -> streak + 1
            else -> 0
        }

        val diagnosis = when {
            usageMissing -> "no-usage"
            !cacheReported -> "cache-not-reported"
            streak >= 3 -> "sustained-low-hit-check-prefix"
            hit >= LOW_HIT_THRESHOLD -> "healthy"
            else -> "low-hit"
        }
        samples++
        return Sample(turn, input, read, write, hit, rolling, streak, diagnosis, usageMissing)
    }

    fun line(s: Sample): String = buildString(200) {
        append("{\"seq\":").append(s.turn)
        append(",\"turn\":").append(s.turn)
        append(",\"input\":").append(s.inputTokens)
        append(",\"cache_read\":").append(s.cacheReadTokens)
        append(",\"cache_write\":").append(s.cacheWriteTokens)
        append(",\"hit_rate\":").append(pct(s.hitRate))
        append(",\"rolling_hit_rate\":").append(pct(s.rollingHitRate))
        append(",\"low_streak\":").append(s.lowStreak)
        append(",\"usage_missing\":").append(s.usageMissing)
        append(",\"diagnosis\":\"").append(esc(s.diagnosis)).append('"')
        append('}')
    }

    val sampleCount: Int get() = samples

    private fun pct(v: Double): String = String.format(java.util.Locale.US, "%.3f", v)

    private fun esc(raw: String): String {
        val sb = StringBuilder(raw.length + 4)
        for (ch in raw) when (ch) {
            '"' -> sb.append("\\\"")
            '\\' -> sb.append("\\\\")
            '\n' -> sb.append("\\n")
            else -> sb.append(ch)
        }
        return sb.toString()
    }

    companion object {
        const val TAG = "ctx-cache"
        const val LOW_HIT_THRESHOLD = 0.50
        const val ALERT_STREAK = 3
    }
}
