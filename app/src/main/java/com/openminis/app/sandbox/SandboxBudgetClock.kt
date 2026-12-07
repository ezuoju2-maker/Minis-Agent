package com.openminis.app.sandbox

/**
 * The runtime half of [ExecutionBudget].
 *
 * Board 8 shipped the *contract*: one monotonic deadline `D = start + totalMs`,
 * and every step gets `min(stepBudget, remaining(D, now))`. Board 13 makes it
 * an actual clock inside `ExecutionCoordinator`: queue wait, the fresh-shell
 * attempt, a seccomp retry and the warm-shell call all draw from the same
 * `startedAtMs`, so a retry can never silently receive a fresh full timeout.
 *
 * The clock is injectable so the composition rule is testable without sleeping.
 * Production uses `System.currentTimeMillis()`, matching the epoch-ms units of
 * `ExecutionBudget` and `ShellTimeoutPolicy`; a wall-clock jump is a known
 * limitation documented in `docs/sandbox-execution.md`.
 */
class SandboxBudgetClock(
    val budget: ExecutionBudget = ExecutionBudget.DEFAULT,
    private val clock: () -> Long = { System.currentTimeMillis() },
    startMs: Long = clock(),
) {

    val startedAtMs: Long = startMs

    val deadlineMs: Long get() = budget.deadline(startedAtMs)

    fun nowMs(): Long = clock()

    fun elapsedMs(): Long = (nowMs() - startedAtMs).coerceAtLeast(0L)

    fun remainingMs(): Long = budget.remainingMs(startedAtMs, nowMs())

    fun expired(): Boolean = budget.expired(startedAtMs, nowMs())

    /** Local ceiling for one step, clamped by the shared deadline. */
    fun clampStepMs(stepMs: Long): Long =
        budget.clampStepMs(stepMs, startedAtMs, nowMs())

    /**
     * The timeout handed to a shell execution. A queue wait has already
     * consumed part of `D`, so this is never larger than what remains.
     */
    fun clampTimeout(requestedMs: Long): Long = clampStepMs(requestedMs)

    data class Snapshot(
        val startedAtMs: Long,
        val nowMs: Long,
        val elapsedMs: Long,
        val deadlineMs: Long,
        val remainingMs: Long,
        val expired: Boolean,
        val totalMs: Long,
    ) {
        /** One bounded NDJSON line for the run report. */
        fun line(): String = buildString(160) {
            append("{\"event\":\"sandbox_budget\"")
            append(",\"start_ms\":").append(startedAtMs)
            append(",\"now_ms\":").append(nowMs)
            append(",\"elapsed_ms\":").append(elapsedMs)
            append(",\"deadline_ms\":").append(deadlineMs)
            append(",\"remaining_ms\":").append(remainingMs)
            append(",\"total_ms\":").append(totalMs)
            append(",\"expired\":").append(expired)
            append('}')
        }
    }

    fun snapshot(): Snapshot {
        val now = nowMs()
        return Snapshot(
            startedAtMs = startedAtMs,
            nowMs = now,
            elapsedMs = (now - startedAtMs).coerceAtLeast(0L),
            deadlineMs = deadlineMs,
            remainingMs = budget.remainingMs(startedAtMs, now),
            expired = budget.expired(startedAtMs, now),
            totalMs = budget.totalMs,
        )
    }

    companion object {
        /** Build the runtime clock for one call without shortening its timeout. */
        fun forTimeout(timeoutMs: Long): SandboxBudgetClock =
            SandboxBudgetClock(
                budget = ExecutionBudget(totalMs = timeoutMs.coerceAtLeast(1L)),
            )
    }
}
