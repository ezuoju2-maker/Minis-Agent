package com.openminis.app.agent.loop

/**
 * Explicit, interruptible turn state machine and stop arbitration.
 *
 * The loop body is a `for (turn in 0 until cap)` with many `break` / `continue`
 * branches. Without an explicit state, whichever branch runs last decides why
 * the run ended — a tool result can silently outrank a cancellation, and a
 * terminal decision can be rewritten by a later iteration. This object owns
 * the state and the stop ladder:
 *
 *  - [Phase] is the only set of states; [ALLOWED] is the only legal transition
 *    table. Illegal moves are counted, never silently applied.
 *  - [StopPriority] ordinal IS the precedence: CANCELLED > FATAL > BUDGET >
 *    GUARDRAIL > CONTEXT_UNRECOVERABLE > PROVIDER_UNAVAILABLE > MODEL_FINAL >
 *    CONTINUE. [arbitrate] takes the highest priority from all candidates, so
 *    a late CONTINUE can never displace an earlier CANCELLED.
 *  - [terminate] writes an immutable [Terminal]. Once sealed, no further
 *    transition or terminate call can change it; the attempt is recorded as
 *    an illegal transition instead.
 *
 * Pure JVM: no Android, no org.json, deterministic. The loop body calls
 * [initial], [advance], [arbitrate], [terminate] and [line]; everything else
 * is asserted by the acceptance tests.
 */
object LoopStateMachine {

    const val TAG = "loop-state"
    const val POLICY_VERSION = "board01-1"

    enum class Phase(val wire: String) {
        IDLE("idle"),
        PREFILL("prefill"),
        MODEL_REQUEST("model_request"),
        STREAM("stream"),
        TOOL_DISPATCH("tool_dispatch"),
        TOOL_RESULT("tool_result"),
        COMPACTION("compaction"),
        VERIFY("verify"),
        FINALIZING("finalizing"),
        TERMINAL("terminal"),
    }

    /** Declaration order is the stop precedence. Lower ordinal wins. */
    enum class StopPriority(val wire: String) {
        CANCELLED("cancelled"),
        FATAL("fatal"),
        BUDGET("budget"),
        GUARDRAIL("guardrail"),
        CONTEXT_UNRECOVERABLE("context_unrecoverable"),
        PROVIDER_UNAVAILABLE("provider_unavailable"),
        MODEL_FINAL("model_final"),
        CONTINUE("continue"),
    }

    data class Terminal(
        val priority: StopPriority,
        val detail: String,
        val resumable: Boolean,
    )

    data class State(
        val phase: Phase,
        val turn: Int = 0,
        val seq: Long = 0L,
        val terminal: Terminal? = null,
        val illegalTransitions: Int = 0,
    ) {
        val sealed: Boolean get() = phase == Phase.TERMINAL && terminal != null
    }

    /** Self-loops on MODEL_REQUEST / STREAM model retries, not loop bugs. */
    val ALLOWED: Map<Phase, Set<Phase>> = mapOf(
        Phase.IDLE to setOf(Phase.PREFILL, Phase.MODEL_REQUEST, Phase.COMPACTION, Phase.TERMINAL),
        Phase.PREFILL to setOf(Phase.MODEL_REQUEST, Phase.COMPACTION, Phase.TERMINAL),
        Phase.COMPACTION to setOf(Phase.MODEL_REQUEST, Phase.TERMINAL),
        Phase.MODEL_REQUEST to setOf(Phase.MODEL_REQUEST, Phase.STREAM, Phase.TERMINAL),
        Phase.STREAM to setOf(
            Phase.MODEL_REQUEST, Phase.TOOL_DISPATCH, Phase.VERIFY,
            Phase.FINALIZING, Phase.TERMINAL,
        ),
        Phase.TOOL_DISPATCH to setOf(Phase.TOOL_RESULT, Phase.TERMINAL),
        Phase.TOOL_RESULT to setOf(
            Phase.MODEL_REQUEST, Phase.COMPACTION, Phase.VERIFY, Phase.TERMINAL,
        ),
        Phase.VERIFY to setOf(Phase.MODEL_REQUEST, Phase.FINALIZING, Phase.TERMINAL),
        Phase.FINALIZING to setOf(Phase.TERMINAL),
        Phase.TERMINAL to emptySet(),
    )

    fun initial(): State = State(Phase.IDLE)

    fun canMove(from: Phase, to: Phase): Boolean = to in (ALLOWED[from] ?: emptySet())

    /** Never throws into the loop: an illegal move is counted and ignored. */
    fun advance(state: State, to: Phase, turn: Int = state.turn): State {
        if (state.sealed) return state.copy(illegalTransitions = state.illegalTransitions + 1)
        if (!canMove(state.phase, to)) {
            return state.copy(illegalTransitions = state.illegalTransitions + 1)
        }
        return State(phase = to, turn = turn, seq = state.seq + 1, terminal = state.terminal)
    }

    /** Highest-priority candidate wins; an empty list means keep going. */
    fun arbitrate(candidates: List<StopPriority>): StopPriority =
        candidates.minByOrNull { it.ordinal } ?: StopPriority.CONTINUE

    /**
     * Map a loop exit reason to the priority that must be sealed at the end of
     * the run. The loop body has many `break` paths; without this mapping only
     * budget exhaustion and the normal final answer ever reach [terminate].
     */
    fun stopPriorityFor(exitReason: String, exitedNormally: Boolean): StopPriority = when {
        exitReason == "cancelled" -> StopPriority.CANCELLED
        exitReason == "fatal" || exitReason == "error" -> StopPriority.FATAL
        exitReason.startsWith("budget-") || exitReason == "turn-cap" -> StopPriority.BUDGET
        exitReason == "context-full" -> StopPriority.CONTEXT_UNRECOVERABLE
        exitReason == "guardrail" || exitReason == "blocked" -> StopPriority.GUARDRAIL
        exitReason == "provider-unavailable" -> StopPriority.PROVIDER_UNAVAILABLE
        !exitedNormally -> StopPriority.BUDGET
        else -> StopPriority.MODEL_FINAL
    }

    fun arbitrate(vararg candidates: StopPriority): StopPriority = arbitrate(candidates.toList())

    /** Seal the terminal result. A second terminate cannot rewrite it. */
    fun terminate(
        state: State,
        priority: StopPriority,
        detail: String,
        resumable: Boolean,
    ): State {
        if (state.sealed) return state.copy(illegalTransitions = state.illegalTransitions + 1)
        return State(
            phase = Phase.TERMINAL,
            turn = state.turn,
            seq = state.seq + 1,
            terminal = Terminal(priority, detail.take(160), resumable),
        )
    }

    /** One bounded NDJSON line per state change, for the run report. */
    fun line(state: State): String = buildString {
        append("{\"event\":\"").append(TAG).append('"')
        append(",\"policy_version\":\"").append(POLICY_VERSION).append('"')
        append(",\"seq\":").append(state.seq)
        append(",\"turn\":").append(state.turn)
        append(",\"phase\":\"").append(state.phase.wire).append('"')
        append(",\"sealed\":").append(state.sealed)
        append(",\"illegal_transitions\":").append(state.illegalTransitions)
        append(",\"stop_priority\":\"").append(state.terminal?.priority?.wire ?: "none").append('"')
        append(",\"stop_detail\":\"").append(esc(state.terminal?.detail.orEmpty())).append('"')
        append(",\"resumable\":").append(state.terminal?.resumable ?: false)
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
