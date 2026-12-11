package com.openminis.app.data.context

/**
 * A context-overflow self-heal must prove it freed room before the loop
 * retries. Offloading a part that was already a stub, or a summary that came
 * back as large as the history it replaced, sends the same oversized prompt
 * again and burns the same request twice.
 *
 * Pure JVM: the loop supplies two measurements, this object decides whether
 * a retry is worth it and writes one NDJSON line either way.
 */
object OverflowRecoveryProbe {

    const val TAG = "ctx-overflow-probe"
    const val POLICY_VERSION = "board02-3"

    /** After the heal, the outbound view must be below 90% of before. */
    const val MIN_SHRINK_RATIO = 0.90

    /** And it must free at least this much, so a token-scale rounding cannot pass. */
    const val MIN_ABSOLUTE_FREED_TOKENS = 256L

    data class Verdict(
        val beforeTokens: Long,
        val afterTokens: Long,
        val freedTokens: Long,
        val retry: Boolean,
        val reason: String,
    )

    fun judge(beforeTokens: Long, afterTokens: Long): Verdict {
        val before = beforeTokens.coerceAtLeast(0L)
        val after = afterTokens.coerceAtLeast(0L)
        val freed = before - after
        val shrank = after.toDouble() < before * MIN_SHRINK_RATIO
        val enough = freed >= MIN_ABSOLUTE_FREED_TOKENS
        val retry = shrank && enough
        val reason = when {
            before <= 0L -> "no-baseline"
            !enough -> "freed-too-little"
            !shrank -> "inflated-or-no-shrink"
            else -> "shrank"
        }
        return Verdict(before, after, freed, retry, reason)
    }

    fun line(v: Verdict): String = buildString(180) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"before\":").append(v.beforeTokens)
        append(",\"after\":").append(v.afterTokens)
        append(",\"freed\":").append(v.freedTokens)
        append(",\"retry\":").append(v.retry)
        append(",\"reason\":\"").append(v.reason).append('"')
        append('}')
    }
}
