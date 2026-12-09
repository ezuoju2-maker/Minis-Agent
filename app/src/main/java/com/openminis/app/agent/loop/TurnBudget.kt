package com.openminis.app.agent.loop

/**
 * How close a run is to the end of its allowance.
 *
 * Five resources are tracked per run — turns, tool calls, wall-clock time,
 * tokens and consecutive failures — collapsed into one pressure value. The
 * collapse takes the maximum utilisation rather than an average: a run at 99% of
 * its token allowance and 1% of its time allowance must not report 50%. That
 * single scalar is what makes graceful degradation a ladder instead of a pile of
 * nested conditionals.
 *
 * The pressure ladder is deliberately advisory first: WRAP_UP and CRITICAL inject a
 * note into the conversation so the model can choose a smaller ending, and only
 * EXHAUSTED stops the run (resumably, through the existing turn-limit finalizer).
 */
enum class BudgetPressure {
    NORMAL,
    WRAP_UP,
    CRITICAL,
    EXHAUSTED,
}

/** Immutable view of the budget at one turn boundary. */
data class BudgetSnapshot(
    val turn: Int,
    val maxTurns: Int,
    val toolCalls: Int,
    val maxToolCalls: Int,
    val elapsedMs: Long,
    val maxWallClockMs: Long,
    val tokensUsed: Long,
    val maxTokens: Long,
    val consecutiveFailures: Int,
    val maxConsecutiveFailures: Int,
    val pressure: BudgetPressure,
    val reason: String,
) {
    val turnsLeft: Int get() = (maxTurns - turn).coerceAtLeast(0)
    val toolCallsLeft: Int get() = (maxToolCalls - toolCalls).coerceAtLeast(0)
    val millisLeft: Long get() = (maxWallClockMs - elapsedMs).coerceAtLeast(0L)
    val tokensLeft: Long get() = (maxTokens - tokensUsed).coerceAtLeast(0L)
    val exhausted: Boolean get() = pressure == BudgetPressure.EXHAUSTED
}

/**
 * One budget per agent run (not per session): turns are counted by the loop, tool
 * calls and outcomes are reported by the tool dispatcher, tokens by the usage
 * chunks of each model turn, time comes from an injectable clock so the
 * thresholds are testable without sleeping.
 */
class TurnBudget(
    private val maxTurns: Int,
    private val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
    private val maxWallClockMs: Long = DEFAULT_MAX_WALL_CLOCK_MS,
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_CONSECUTIVE_FAILURES,
    private val maxTokens: Long = DEFAULT_MAX_TOKENS,
    // Wall clock can jump (manual time set, NTP, carrier time), which would either
    // burn the allowance early or never exhaust it. A monotonic clock is the only
    // safe default; tests still inject their own millisecond clock.
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    startAt: Long = clock(),
) {

    init {
        require(maxTurns > 0) { "maxTurns must be positive" }
        require(maxToolCalls > 0) { "maxToolCalls must be positive" }
        require(maxWallClockMs > 0L) { "maxWallClockMs must be positive" }
        require(maxConsecutiveFailures > 0) { "maxConsecutiveFailures must be positive" }
        require(maxTokens > 0L) { "maxTokens must be positive" }
    }

    private val startedAt: Long = startAt
    private var toolCalls: Int = 0
    private var tokens: Long = 0L
    private var consecutiveFailures: Int = 0
    private var lastNotice: BudgetPressure = BudgetPressure.NORMAL

    fun noteToolCalls(count: Int) {
        if (count > 0) toolCalls += count
    }

    /** Billed tokens of one model turn: prompt + completion, cache reads included. */
    fun noteTokens(count: Long) {
        if (count > 0L) tokens += count
    }

    fun noteToolOutcome(success: Boolean) {
        consecutiveFailures = if (success) 0 else consecutiveFailures + 1
    }

    /**
     * A batch is collapsed to its tail: only a trailing run of failures counts, so
     * three parallel tools failing once do not look like a three-deep dead end.
     */
    fun noteToolOutcomes(outcomes: List<Boolean>) {
        for (ok in outcomes) noteToolOutcome(ok)
    }

    fun snapshot(turn: Int): BudgetSnapshot {
        val elapsed = (clock() - startedAt).coerceAtLeast(0L)
        val turnsLeft = (maxTurns - turn).coerceAtLeast(0)
        val turnRatio = turn.toDouble() / maxTurns.toDouble()
        val toolRatio = toolCalls.toDouble() / maxToolCalls.toDouble()
        val timeRatio = elapsed.toDouble() / maxWallClockMs.toDouble()
        val tokenRatio = tokens.toDouble() / maxTokens.toDouble()

        val reason = when {
            turnsLeft <= 0 -> "turn-cap"
            toolCalls >= maxToolCalls -> "tool-call-cap"
            elapsed >= maxWallClockMs -> "wall-clock-cap"
            tokens >= maxTokens -> "token-cap"
            consecutiveFailures >= maxConsecutiveFailures -> "failure-cap"
            else -> ""
        }

        // The binding resource decides: the maximum ratio, not the average.
        val highestRatio = maxOf(maxOf(turnRatio, toolRatio), maxOf(timeRatio, tokenRatio))
        val pressure = when {
            reason.isNotEmpty() -> BudgetPressure.EXHAUSTED
            turnsLeft <= 2 -> BudgetPressure.CRITICAL
            highestRatio >= 0.90 -> BudgetPressure.CRITICAL
            consecutiveFailures >= maxConsecutiveFailures - 1 -> BudgetPressure.CRITICAL
            highestRatio >= 0.70 -> BudgetPressure.WRAP_UP
            consecutiveFailures >= 3 -> BudgetPressure.WRAP_UP
            else -> BudgetPressure.NORMAL
        }

        return BudgetSnapshot(
            turn = turn,
            maxTurns = maxTurns,
            toolCalls = toolCalls,
            maxToolCalls = maxToolCalls,
            elapsedMs = elapsed,
            maxWallClockMs = maxWallClockMs,
            tokensUsed = tokens,
            maxTokens = maxTokens,
            consecutiveFailures = consecutiveFailures,
            maxConsecutiveFailures = maxConsecutiveFailures,
            pressure = pressure,
            reason = reason,
        )
    }

    /**
     * Returns the new pressure exactly once per escalation step, so a run at
     * CRITICAL does not get a note on every single turn. Never returns NORMAL.
     */
    fun takeNotice(snapshot: BudgetSnapshot): BudgetPressure? {
        val due = snapshot.pressure
        if (due == BudgetPressure.NORMAL || due == BudgetPressure.EXHAUSTED) return null
        if (due.ordinal <= lastNotice.ordinal) return null
        lastNotice = due
        return due
    }

    companion object {
        const val DEFAULT_MAX_TOOL_CALLS = 400
        const val DEFAULT_MAX_WALL_CLOCK_MS = 60L * 60_000L
        const val DEFAULT_MAX_CONSECUTIVE_FAILURES = 6
        const val DEFAULT_MAX_TOKENS = 5_000_000L
        const val SUBAGENT_MAX_TOOL_CALLS = 160
        const val SUBAGENT_MAX_WALL_CLOCK_MS = 20L * 60_000L
        const val SUBAGENT_MAX_TOKENS = 1_000_000L

        /** Model-facing note. English, like the rest of the system prompt. */
        fun noticeText(pressure: BudgetPressure, snapshot: BudgetSnapshot): String {
            val minutes = (snapshot.millisLeft / 60_000L).coerceAtLeast(0L)
            val tokens = compactTokens(snapshot.tokensLeft)
            return when (pressure) {
                BudgetPressure.WRAP_UP ->
                    "[budget] ${snapshot.turnsLeft} turns, ${snapshot.toolCallsLeft} tool calls and " +
                        "$tokens tokens left (~$minutes min). Finish the current step, keep partial work " +
                        "saved, and prefer verifying what already exists over starting new exploration."
                BudgetPressure.CRITICAL ->
                    "[budget] Nearly out of room: ${snapshot.turnsLeft} turns, ${snapshot.toolCallsLeft} " +
                        "tool calls, $tokens tokens, ~$minutes min. Do not start new work. Complete the " +
                        "smallest remaining step, then answer with what is done, what is not, and what the " +
                        "next run should do."
                BudgetPressure.EXHAUSTED ->
                    "[budget] Exhausted (${snapshot.reason}). Stop now and summarise."
                BudgetPressure.NORMAL -> ""
            }
        }

        /** 1_250_000 -> "1.2M"; 12_300 -> "12k". */
        fun compactTokens(value: Long): String {
            val v = value.coerceAtLeast(0L)
            return when {
                v >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", v / 1_000_000.0)
                v >= 1_000L -> String.format(java.util.Locale.US, "%.0fk", v / 1_000.0)
                else -> v.toString()
            }
        }
    }
}
