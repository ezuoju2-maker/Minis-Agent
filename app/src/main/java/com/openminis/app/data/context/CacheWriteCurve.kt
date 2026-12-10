package com.openminis.app.data.context

/**
 * Long-run cache-write curve check.
 *
 * A healthy prefix-cached run writes the frozen prefix once and then only
 * small incremental writes. The failure mode reported in the literature is a
 * staircase: from some step onward the stub boundary or the breakpoint moves
 * by one position every turn, so cache_write climbs while cache_read stops
 * growing (a 177-step session spent 83% of its cost on cache_write) [1].
 * A rolling mean hides it; only the per-step curve exposes it.
 *
 * [verify] is pure JVM and takes recorded points, so it can be driven by a
 * production run log or by a deterministic offline replay in CI.
 */
object CacheWriteCurve {

    const val TAG = "ctx-cache-curve"
    const val POLICY_VERSION = "board02-3"
    const val WARMUP_STEPS = 6
    const val STAIR_STREAK = 3
    const val DEFAULT_TOLERANCE = 1.2

    data class Point(
        val step: Int,
        val cacheWrite: Long,
        val cacheRead: Long,
        val invalidatedTokens: Long = 0L,
    )

    data class Verdict(
        val steps: Int,
        val firstWrite: Long,
        val maxWrite: Long,
        val stairSteps: Int,
        val readDropoutSteps: Int,
        val invalidatedTokens: Long,
        val valid: Boolean,
        val reasons: List<String>,
    )

    /**
     * @param tolerance allowed multiple of the first non-zero write after the
     * warm-up window. Sustained writes above it are a staircase, not warm-up.
     */
    fun verify(points: List<Point>, tolerance: Double = DEFAULT_TOLERANCE): Verdict {
        val reasons = mutableListOf<String>()
        val ordered = points.sortedBy { it.step }
        if (ordered.isEmpty()) {
            return Verdict(0, 0L, 0L, 0, 0, 0L, false, listOf("no-points"))
        }
        for (i in 1 until ordered.size) {
            if (ordered[i].step <= ordered[i - 1].step) {
                reasons.add("duplicate-or-descending-step:${ordered[i].step}")
                break
            }
        }
        if (ordered.any { it.cacheWrite < 0L || it.cacheRead < 0L }) {
            reasons.add("negative-usage")
        }

        val firstWrite = ordered.firstOrNull { it.cacheWrite > 0L }?.cacheWrite ?: 0L
        val ceiling = (firstWrite * tolerance).toLong().coerceAtLeast(firstWrite)
        var stairStreak = 0
        var stairSteps = 0
        var readDropout = 0
        var maxWrite = 0L
        var invalidated = 0L

        for ((index, p) in ordered.withIndex()) {
            maxWrite = maxOf(maxWrite, p.cacheWrite)
            invalidated += p.invalidatedTokens.coerceAtLeast(0L)
            if (index >= WARMUP_STEPS && firstWrite > 0L && p.cacheWrite > ceiling) {
                stairStreak++
                if (stairStreak >= STAIR_STREAK) stairSteps++
            } else {
                stairStreak = 0
            }
            if (index >= WARMUP_STEPS && p.cacheRead == 0L && firstWrite > 0L) {
                readDropout++
            }
        }

        if (stairSteps > 0) reasons.add("cache-write-staircase:$stairSteps")
        if (readDropout >= STAIR_STREAK) reasons.add("cache-read-dropout:$readDropout")
        if (invalidated > 0L) reasons.add("prefix-invalidated:$invalidated")

        return Verdict(
            steps = ordered.size,
            firstWrite = firstWrite,
            maxWrite = maxWrite,
            stairSteps = stairSteps,
            readDropoutSteps = readDropout,
            invalidatedTokens = invalidated,
            valid = reasons.isEmpty(),
            reasons = reasons.toList(),
        )
    }

    fun line(v: Verdict): String = buildString(220) {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"steps\":").append(v.steps)
        append(",\"first_write\":").append(v.firstWrite)
        append(",\"max_write\":").append(v.maxWrite)
        append(",\"stair_steps\":").append(v.stairSteps)
        append(",\"read_dropout_steps\":").append(v.readDropoutSteps)
        append(",\"invalidated_tokens\":").append(v.invalidatedTokens)
        append(",\"valid\":").append(v.valid)
        append(",\"reasons\":\"").append(esc(v.reasons.joinToString(","))).append('"')
        append('}')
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
