package com.openminis.app.sandbox

/**
 * The runtime half of [ExecutionBudget].
 *
 * The contract is one monotonic deadline `D = start + totalMs`,
 * and every step gets `min(stepBudget, remaining(D, now))`. The runtime makes it
 * an actual clock inside `ExecutionCoordinator`: queue wait, the fresh-shell
 * attempt, a seccomp retry and the warm-shell call all draw from the same
 * `startedAtMs`, so a retry can never silently receive a fresh full timeout.
 *
 * Board 05 closes the wall-clock gap. `docs/sandbox-execution.md` used to list
 * "wall-clock deadline, not monotonic" as a known gap: a backwards NTP jump
 * inflated `remainingMs()` beyond the original budget, and a forwards jump
 * truncated a run that had barely started. The production factory
 * [forTimeout] now derives `nowMs()` from `System.nanoTime()` — a JVM
 * monotonic source — mapped into the epoch-ms domain that ExecutionBudget,
 * ShellTimeoutPolicy and the `sandbox_budget` NDJSON line all speak. The
 * public shape (epoch-ms `start_ms` / `now_ms` / `deadline_ms`) is unchanged;
 * only the source of elapsed time is.
 *
 * The injectable `clock` parameter is kept for the original composition tests
 * and for callers that deliberately want wall-clock semantics. Passing a
 * `monotonicNanos` source switches the clock to that source; the two are
 * never mixed. Duration *measurements* in ExecutionCoordinator still use
 * `System.currentTimeMillis()` and can be skewed by a jump, but they never
 * decide whether a step may start — the deadline does.
 */
class SandboxBudgetClock(
    val budget: ExecutionBudget = ExecutionBudget.DEFAULT,
    private val clock: () -> Long = { System.currentTimeMillis() },
    startMs: Long = clock(),
    private val monotonicNanos: (() -> Long)? = null,
) {

    private val epochOriginMs: Long = startMs
    private val monotonicOriginNanos: Long = monotonicNanos?.invoke() ?: 0L

    val startedAtMs: Long = startMs

    val deadlineMs: Long get() = budget.deadline(startedAtMs)

    val usesMonotonic: Boolean get() = monotonicNanos != null

    /**
     * Epoch-ms "now". In monotonic mode this is the start epoch plus the
     * elapsed monotonic delta, so a wall-clock adjustment cannot move it.
     */
    fun nowMs(): Long = if (monotonicNanos != null) {
        val deltaNanos = (monotonicNanos.invoke() - monotonicOriginNanos).coerceAtLeast(0L)
        epochOriginMs + deltaNanos / 1_000_000L
    } else {
        clock()
    }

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
        val monotonic: Boolean = false,
    ) {
        /** One bounded NDJSON line for the run report. */
        fun line(): String = buildString(180) {
            append("{\"event\":\"sandbox_budget\"")
            append(",\"start_ms\":").append(startedAtMs)
            append(",\"now_ms\":").append(nowMs)
            append(",\"elapsed_ms\":").append(elapsedMs)
            append(",\"deadline_ms\":").append(deadlineMs)
            append(",\"remaining_ms\":").append(remainingMs)
            append(",\"total_ms\":").append(totalMs)
            append(",\"expired\":").append(expired)
            append(",\"monotonic\":").append(monotonic)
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
            monotonic = usesMonotonic,
        )
    }

    companion object {
        /**
         * Build the production runtime clock for one call. Monotonic by
         * default: a wall-clock jump must not be able to shorten or extend
         * the run's budget. The name is kept so board-13 wiring contracts
         * (`SandboxRuntimeWiringTest`) stay authoritative.
         */
        fun forTimeout(timeoutMs: Long): SandboxBudgetClock =
            monotonic(
                epochMs = System.currentTimeMillis(),
                totalMs = timeoutMs.coerceAtLeast(1L),
            )

        /** Injectable monotonic clock, for tests that must not sleep. */
        fun monotonic(
            epochMs: Long,
            totalMs: Long,
            nanos: () -> Long = { System.nanoTime() },
        ): SandboxBudgetClock = SandboxBudgetClock(
            budget = ExecutionBudget(totalMs = totalMs.coerceAtLeast(1L)),
            clock = { epochMs },
            startMs = epochMs,
            monotonicNanos = nanos,
        )
    }
}
