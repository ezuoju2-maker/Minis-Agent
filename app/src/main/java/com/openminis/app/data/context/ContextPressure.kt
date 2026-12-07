package com.openminis.app.data.context

/**
 * Context pressure changes how much raw tool output is worth sending.
 *
 * A fixed cap (240 lines / 24k chars) is right when the window is half empty
 * and wrong at 90% full: the same 40k shell log rides along for every later
 * turn of a long run, and the model re-reads it on each request. Scaling the
 * cap with the measured fill ratio is deterministic, costs no model call and
 * does not rewrite history, so it never invalidates a cached prefix.
 *
 * Error results are never tightened. A short failure with a stack trace is
 * load-bearing; shrinking it to save tokens is how a run loses its diagnosis.
 */
object ContextPressure {

    data class Limits(val maxLines: Int, val maxChars: Int)

    const val MIN_LINES = 24
    const val MIN_CHARS = 3_000
    const val LOW_HIT_THRESHOLD = 0.50

    private const val WARM = 0.55
    private const val TIGHT = 0.70
    private const val CRITICAL = 0.85

    /** 0.0..1.0+ fill ratio of the measured context window. */
    fun factor(fillRatio: Double): Double = when {
        !fillRatio.isFinite() || fillRatio <= 0.0 -> 1.0
        fillRatio < WARM -> 1.0
        fillRatio < TIGHT -> 0.75
        fillRatio < CRITICAL -> 0.55
        else -> 0.40
    }

    fun scale(fillRatio: Double, base: Limits, isError: Boolean = false): Limits {
        if (isError) return base
        val f = factor(fillRatio)
        if (f >= 1.0) return base
        return Limits(
            maxLines = (base.maxLines * f).toInt().coerceAtLeast(MIN_LINES),
            maxChars = (base.maxChars * f).toInt().coerceAtLeast(MIN_CHARS),
        )
    }

    fun band(fillRatio: Double): String = when {
        !fillRatio.isFinite() || fillRatio <= 0.0 -> "unknown"
        fillRatio < WARM -> "roomy"
        fillRatio < TIGHT -> "warm"
        fillRatio < CRITICAL -> "tight"
        else -> "critical"
    }
}
