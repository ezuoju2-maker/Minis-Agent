package com.openminis.app.agent.loop

/**
 * How close a run is to the end of its allowance.
 *
 * The loop used to know exactly one brake — a turn cap of 500 — and nothing about
 * wall-clock time, tool-call volume or repeated failures. On a phone that means a
 * task can burn an hour of battery and hundreds of shell calls before anything
 * stops it, and the model is never told that it is running out of room.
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
    val consecutiveFailures: Int,
    val maxConsecutiveFailures: Int,
    val pressure: BudgetPressure,
    val reason: String,
) {
    val turnsLeft: Int get() = (maxTurns - turn).coerceAtLeast(0)
    val toolCallsLeft: Int get() = (maxToolCalls - toolCalls).coerceAtLeast(0)
    val millisLeft: Long get() = (maxWallClockMs - elapsedMs).coerceAtLeast(0L)
    val exhausted: Boolean get() = pressure == BudgetPressure.EXHAUSTED
}

/**
 * One budget per agent run (not per session): turns are counted by the loop, tool
 * calls and outcomes are reported by the tool dispatcher, time comes from an
 * injectable clock so the thresholds are testable without sleeping.
 */
class TurnBudget(
    private val maxTurns: Int,
    private val maxToolCalls: Int = DEFAULT_MAX_TOOL_CALLS,
    private val maxWallClockMs: Long = DEFAULT_MAX_WALL_CLOCK_MS,
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_CONSECUTIVE_FAILURES,
    private val clock: () -> Long = { System.currentTimeMillis() },
    startAt: Long = clock(),
) {

    init {
        require(maxTurns > 0) { "maxTurns must be positive" }
        require(maxToolCalls > 0) { "maxToolCalls must be positive" }
        require(maxWallClockMs > 0L) { "maxWallClockMs must be positive" }
        require(maxConsecutiveFailures > 0) { "maxConsecutiveFailures must be positive" }
    }

    private val startedAt: Long = startAt
    private var toolCalls: Int = 0
    private var consecutiveFailures: Int = 0
    private var lastNotice: BudgetPressure = BudgetPressure.NORMAL

    fun noteToolCalls(count: Int) {
        if (count > 0) toolCalls += count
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

        val reason = when {
            turnsLeft <= 0 -> "turn-cap"
            toolCalls >= maxToolCalls -> "tool-call-cap"
            elapsed >= maxWallClockMs -> "wall-clock-cap"
            consecutiveFailures >= maxConsecutiveFailures -> "failure-cap"
            else -> ""
        }

        val pressure = when {
            reason.isNotEmpty() -> BudgetPressure.EXHAUSTED
            turnsLeft <= 2 -> BudgetPressure.CRITICAL
            toolRatio >= 0.90 || timeRatio >= 0.90 -> BudgetPressure.CRITICAL
            consecutiveFailures >= maxConsecutiveFailures - 1 -> BudgetPressure.CRITICAL
            turnRatio >= 0.80 || toolRatio >= 0.70 || timeRatio >= 0.70 -> BudgetPressure.WRAP_UP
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
        const val SUBAGENT_MAX_TOOL_CALLS = 160
        const val SUBAGENT_MAX_WALL_CLOCK_MS = 20L * 60_000L

        /** Model-facing note. English, like the rest of the system prompt. */
        fun noticeText(pressure: BudgetPressure, snapshot: BudgetSnapshot): String {
            val minutes = (snapshot.millisLeft / 60_000L).coerceAtLeast(0L)
            return when (pressure) {
                BudgetPressure.WRAP_UP ->
                    "[budget] ${snapshot.turnsLeft} turns and ${snapshot.toolCallsLeft} tool calls left " +
                        "(~$minutes min). Finish the current step, keep partial work saved, and prefer " +
                        "verifying what already exists over starting new exploration."
                BudgetPressure.CRITICAL ->
                    "[budget] Nearly out of room: ${snapshot.turnsLeft} turns, ${snapshot.toolCallsLeft} " +
                        "tool calls, ~$minutes min. Do not start new work. Complete the smallest remaining " +
                        "step, then answer with what is done, what is not, and what the next run should do."
                BudgetPressure.EXHAUSTED ->
                    "[budget] Exhausted (${snapshot.reason}). Stop now and summarise."
                BudgetPressure.NORMAL -> ""
            }
        }
    }
}
