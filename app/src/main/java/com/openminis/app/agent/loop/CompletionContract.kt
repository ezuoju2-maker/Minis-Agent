package com.openminis.app.agent.loop

/**
 * A machine-checkable "done". The model saying it finished is not evidence;
 * an active thread goal (SessionGoals) that has been cleared is. This is the
 * deterministic form of a completion promise: no extra model call, no UI.
 */
data class GoalEvidence(
    val goalText: String,
    val explicitlyCleared: Boolean,
    val checkpointsComplete: Boolean,
    val recentFailures: Int,
)

enum class ContractState { SATISFIED, PENDING, BLOCKED }

object CompletionContract {

    fun evaluate(e: GoalEvidence): ContractState {
        if (e.goalText.isBlank()) return ContractState.SATISFIED
        if (e.recentFailures >= 2 && !e.explicitlyCleared) return ContractState.BLOCKED
        if (e.explicitlyCleared && e.checkpointsComplete && e.recentFailures == 0) {
            return ContractState.SATISFIED
        }
        return ContractState.PENDING
    }

    fun nudge(e: GoalEvidence): String = buildString {
        append("Before you finish: the thread goal is still active — \"")
        append(e.goalText.trim().take(400))
        append("\". ")
        if (e.recentFailures > 0) {
            append("The last tool results include failures; fix them or state plainly what still fails. ")
        }
        if (!e.checkpointsComplete) {
            append("Some checkpoints are still open. ")
        }
        append("Run one verification step, then either call session_goal with action=clear ")
        append("when the goal truly holds, or answer with what is not done and what the next run should do.")
    }
}
