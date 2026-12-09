package com.openminis.app.data.context

/**
 * Size-aware compaction trigger.
 *
 * A fixed percentage is the wrong shape. Claude Code subtracts an absolute
 * buffer (~33K = summary call + safety margin) from the window, which is why
 * 200K triggers near 83.5% and 1M near 96.7%. Anthropic's own guidance is to
 * reserve room for the summariser call, the next tool result and the final
 * reply. A phone agent has a harder version of the same problem: an 8K window
 * cannot afford to wait until 85% before compacting, because the reply and
 * the tool schema still have to fit.
 *
 * This object computes the trigger from fixed reserves instead of a ratio,
 * clamped so a tiny window still compacts early and a huge window never
 * crowds out the output. It is pure and side-effect free; the caller can use
 * it as a policy or as a diagnosis of an existing one.
 */
object AdaptiveCompactionThreshold {

    const val TAG = "ctx-threshold"

    /** Room for the compaction/summariser request itself. */
    const val SUMMARY_RESERVE = 20_000

    /** Room for the next tool result, retry and provider overhead. */
    const val SAFETY_MARGIN = 13_000

    const val MIN_TRIGGER = 4_000
    const val MAX_RATIO = 0.95
    const val DEFAULT_MAX_OUTPUT = 8_192

    data class Suggestion(
        val window: Int,
        val trigger: Int,
        val ratio: Double,
        val reserves: Int,
        val clampedBy: String,
    )

    fun suggest(
        window: Int,
        maxOutputTokens: Int = DEFAULT_MAX_OUTPUT,
        summaryReserve: Int = SUMMARY_RESERVE,
        safetyMargin: Int = SAFETY_MARGIN,
    ): Suggestion {
        require(window > 0) { "window must be positive" }
        val reserves = summaryReserve.coerceAtLeast(0) +
            safetyMargin.coerceAtLeast(0) +
            maxOutputTokens.coerceAtLeast(0)
        val raw = window - reserves
        val ceiling = (window * MAX_RATIO).toInt().coerceAtLeast(1)
        val floor = MIN_TRIGGER.coerceAtMost(ceiling)
        val trigger = raw.coerceIn(floor, ceiling)
        val clampedBy = when {
            raw < floor -> "min-trigger"
            raw > ceiling -> "max-ratio"
            else -> "reserves"
        }
        return Suggestion(
            window = window,
            trigger = trigger,
            ratio = trigger.toDouble() / window.toDouble(),
            reserves = reserves,
            clampedBy = clampedBy,
        )
    }

    /** How far an existing policy sits from the reserve-based trigger. */
    fun compare(policyThreshold: Int, suggestion: Suggestion): String {
        val delta = policyThreshold - suggestion.trigger
        return when {
            delta > suggestion.window / 10 -> "too-late-by-$delta"
            delta < -(suggestion.window / 10) -> "too-early-by-${-delta}"
            else -> "aligned"
        }
    }

    fun line(turn: Int, policyThreshold: Int, suggestion: Suggestion): String = buildString(200) {
        append("{\"seq\":").append(turn)
        append(",\"turn\":").append(turn)
        append(",\"window\":").append(suggestion.window)
        append(",\"policy\":").append(policyThreshold)
        append(",\"adaptive\":").append(suggestion.trigger)
        append(",\"ratio\":").append(String.format(java.util.Locale.US, "%.3f", suggestion.ratio))
        append(",\"reserves\":").append(suggestion.reserves)
        append(",\"clamped_by\":\"").append(suggestion.clampedBy).append('"')
        append(",\"diagnosis\":\"").append(compare(policyThreshold, suggestion)).append('"')
        append('}')
    }
}
