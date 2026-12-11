package com.openminis.app.devicecontrol

/**
 * An action is finished when the UI has settled, not when a fixed sleep ends.
 * Four failure signals from perturbed-UI studies drive a specific recovery.
 */
object WaitPolicy {
    enum class Phase { WAITING, SETTLED, FAILED }
    enum class Signal { NONE, STUCK_LOOP, SILENT_FAILURE, INTERFERENCE, GOAL_DRIFT }
    enum class Recovery { CONTINUE, REOBSERVE, CLOSE_INTERRUPT, RESTATE_GOAL, HAND_OFF }

    data class Budget(
        val eventTimeoutMs: Long = 1_500L,
        val pageTimeoutMs: Long = 5_000L,
        val coldStartTimeoutMs: Long = 10_000L,
        val stableFrames: Int = 2,
        val frameIntervalMs: Long = 120L,
    ) {
        fun timeoutFor(action: String): Long = when (action) {
            "launch", "start-activity", "cold-start" -> coldStartTimeoutMs
            "navigate", "page", "back", "home", "open" -> pageTimeoutMs
            else -> eventTimeoutMs
        }
    }

    data class Decision(
        val phase: Phase,
        val code: ActionCode,
        val signal: Signal = Signal.NONE,
        val recovery: Recovery = Recovery.CONTINUE,
        val stableFrames: Int = 0,
        val waitedMs: Long = 0L,
        val budgetMs: Long = 0L,
    ) {
        val settled: Boolean get() = phase == Phase.SETTLED
        val failed: Boolean get() = phase == Phase.FAILED
    }

    fun settle(
        action: String,
        eventArrived: Boolean,
        sameFingerprintFrames: Int,
        fingerprintChanged: Boolean,
        waitedMs: Long,
        consecutiveIdenticalResults: Int = 0,
        dialogInterrupt: Boolean = false,
        leftTargetPackage: Boolean = false,
        budget: Budget = Budget(),
    ): Decision {
        val limit = budget.timeoutFor(action)
        fun d(phase: Phase, code: ActionCode, signal: Signal, recovery: Recovery) =
            Decision(phase, code, signal, recovery, sameFingerprintFrames, waitedMs, limit)
        return when {
            dialogInterrupt -> d(Phase.FAILED, ActionCode.OCCLUDED, Signal.INTERFERENCE, Recovery.CLOSE_INTERRUPT)
            leftTargetPackage -> d(Phase.FAILED, ActionCode.UNKNOWN, Signal.GOAL_DRIFT, Recovery.RESTATE_GOAL)
            consecutiveIdenticalResults >= 3 && !fingerprintChanged ->
                d(Phase.FAILED, ActionCode.TIMEOUT_UNSTABLE, Signal.STUCK_LOOP, Recovery.HAND_OFF)
            waitedMs > limit -> d(
                Phase.FAILED, ActionCode.TIMEOUT_UNSTABLE,
                if (fingerprintChanged) Signal.NONE else Signal.SILENT_FAILURE,
                Recovery.REOBSERVE,
            )
            eventArrived && sameFingerprintFrames >= budget.stableFrames ->
                d(Phase.SETTLED, ActionCode.OK, Signal.NONE, Recovery.CONTINUE)
            else -> d(Phase.WAITING, ActionCode.UNKNOWN, Signal.NONE, Recovery.REOBSERVE)
        }
    }

    fun line(decision: Decision): String = buildString(220) {
        append("{\"event\":\"device-wait\"")
        append(",\"phase\":\"").append(decision.phase.name.lowercase()).append('"')
        append(",\"code\":\"").append(decision.code.wire).append('"')
        append(",\"signal\":\"").append(decision.signal.name.lowercase()).append('"')
        append(",\"recovery\":\"").append(decision.recovery.name.lowercase()).append('"')
        append(",\"stable_frames\":").append(decision.stableFrames)
        append(",\"waited_ms\":").append(decision.waitedMs)
        append(",\"budget_ms\":").append(decision.budgetMs)
        append('}')
    }
}
