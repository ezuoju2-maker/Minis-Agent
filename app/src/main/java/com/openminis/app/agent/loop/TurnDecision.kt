package com.openminis.app.agent.loop

/**
 * The no-tool-call exit ladder as a pure decision.
 *
 * The loop body still owns the UI side effect of each branch; this object owns
 * their order and their contract. A new branch cannot be inserted above
 * truncation by accident, and the ladder is asserted by behaviour instead of
 * by reading source text.
 *
 * Precedence follows docs/agent-loop.md section 3. The one addition is a
 * completion contract: a thread goal that has not been cleared is a
 * machine-checkable condition, so the model stopping is not the same as the
 * goal being satisfied.
 */
enum class TurnOutcome {
    CONTINUE,
    RETRY_SAME_REQUEST,
    STOP,
    STOP_RESUMABLE,
}

data class TurnSignals(
    val dsmlLeak: Boolean = false,
    val dsmlRetriesLeft: Boolean = true,
    val streamDroppedWithText: Boolean = false,
    val refusal: Boolean = false,
    val maxTokens: Boolean = false,
    val closingRequestDue: Boolean = false,
    val emptyTurn: Boolean = false,
    val scheduledResumeNudgeOwed: Boolean = false,
    val steerPending: Boolean = false,
    val verificationNeeded: Boolean = false,
    val planUnfinished: Boolean = false,
    val goalActive: Boolean = false,
    val goalSatisfied: Boolean = false,
    val verificationSent: Boolean = false,
)

data class TurnDecision(
    val outcome: TurnOutcome,
    val reason: String,
    val canResume: Boolean,
    val persistBeforeDecision: Boolean = true,
    val consumesToolCall: Boolean = false,
    val fallThrough: Boolean = false,
    val note: String? = null,
    val traceOutcome: String,
)

object TurnDecisionEngine {

    /** Ordered branch names, pinned by TurnDecisionEngineTest. */
    val PRECEDENCE: List<String> = listOf(
        "dsml-leak-retry",
        "dsml-retry-exhausted",
        "stream-dropped-partial",
        "refusal",
        "max-tokens",
        "empty-turn",
        "subagent-closing",
        "scheduled-resume",
        "steer",
        "completion-verification",
        "verification-unresolved",
        "no-tool-calls",
    )

    fun evaluate(s: TurnSignals): TurnDecision {
        // 1. Leaked tool-call markup is not an answer: retry, or stop resumably.
        if (s.dsmlLeak) {
            return if (s.dsmlRetriesLeft) {
                TurnDecision(
                    outcome = TurnOutcome.RETRY_SAME_REQUEST,
                    reason = "dsml-leak-retry",
                    canResume = false,
                    persistBeforeDecision = false,
                    traceOutcome = "continue:retry",
                )
            } else {
                stopResumable("dsml-retry-exhausted")
            }
        }
        // 2. Text arrived but the stream never gave a finish reason.
        if (s.streamDroppedWithText) return stopResumable("stream-dropped-partial")
        // 3. A refusal is content, not a transport failure. Never nudge it.
        if (s.refusal) return TurnDecision(
            outcome = TurnOutcome.STOP,
            reason = "refusal",
            canResume = false,
            traceOutcome = "stop:refusal",
        )
        // 4. Truncation is resumable: the partial text is already persisted.
        if (s.maxTokens && !s.closingRequestDue) return stopResumable("max-tokens")
        // 5. Empty turns keep their recovery path and may fall through to 6-9
        //    so a sub-agent can still receive its one-shot closing request.
        if (s.emptyTurn) return TurnDecision(
            outcome = TurnOutcome.STOP_RESUMABLE,
            reason = "empty-turn",
            canResume = true,
            fallThrough = true,
            traceOutcome = "stop:empty-turn",
        )
        // 6. One-shot closing request for a sub-agent; tools are withdrawn.
        if (s.closingRequestDue) return cont("subagent-closing", "Finish now; tools withdrawn.")
        // 7. A scheduled fire owed a resume nudge.
        if (s.scheduledResumeNudgeOwed && !s.emptyTurn) return cont("scheduled-resume")
        // 8. A steer arrived at the end of the turn.
        if (s.steerPending) return cont("steer")
        // 9. Completion gate. At most one verification turn per run: an active
        //    goal, a success claim over failed tools, or a plan the model itself
        //    left unfinished, is checked before the answer is accepted.
        if (!s.verificationSent &&
            (s.verificationNeeded || s.planUnfinished || (s.goalActive && !s.goalSatisfied))
        ) return cont("completion-verification")
        // 10. The verification turn was spent and the goal is still open. Ending
        //     normally here would report unfinished work as a clean success.
        if (s.verificationSent && s.goalActive && !s.goalSatisfied) {
            return stopResumable("verification-unresolved")
        }
        // 11. Normal completion.
        return TurnDecision(
            outcome = TurnOutcome.STOP,
            reason = "no-tool-calls",
            canResume = false,
            traceOutcome = if (s.emptyTurn) "stop:empty-turn" else "stop:no-tool-calls",
        )
    }

    private fun stopResumable(reason: String): TurnDecision = TurnDecision(
        outcome = TurnOutcome.STOP_RESUMABLE,
        reason = reason,
        canResume = true,
        traceOutcome = "stop:$reason",
    )

    private fun cont(reason: String, note: String? = null): TurnDecision = TurnDecision(
        outcome = TurnOutcome.CONTINUE,
        reason = reason,
        canResume = false,
        note = note,
        traceOutcome = "continue",
    )
}
