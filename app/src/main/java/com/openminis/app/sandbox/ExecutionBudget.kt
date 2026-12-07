package com.openminis.app.sandbox

/**
 * One end-to-end budget for a shell execution.
 *
 * The pieces used to live apart: `ShellTimeoutPolicy` guessed a per-command
 * timeout, `FreshProcessShell` had its own quiet/idle windows, `StderrDrain`
 * had no byte cap at all, `TerminalSanitizer` capped characters *after* the
 * full string existed, and `GlobalShellThrottle` owned queueing and process
 * admission. A retry or a queue wait therefore did not consume the same
 * deadline as the command itself.
 *
 * The rule here: fix one monotonic deadline `D = start + totalMs`. Every step
 * (queue wait, start retries, output drain, idle window) gets
 * `min(stepBudget, remaining(D, now))`, never a fresh `totalMs`. A step that
 * wakes up after `D` must not start at all.
 */
data class ExecutionBudget(
    val totalMs: Long = ShellTimeoutPolicy.DEFAULT_TIMEOUT_MS,
    val idleMs: Long? = null,
    val maxStdoutBytes: Int = BoundedOutputAccumulator.DEFAULT_CAP_BYTES,
    val maxStderrBytes: Int = BoundedOutputAccumulator.DEFAULT_CAP_BYTES,
    /** Mirrors GlobalShellThrottle.PROCESSES_PER_COMMAND without loading that object. */
    val maxProcesses: Int = 4,
    /** Mirrors GlobalShellThrottle.MAX_QUEUE_WAIT_MS. */
    val queueWaitMs: Long = 600_000L,
) {
    init {
        require(totalMs > 0) { "totalMs must be positive: $totalMs" }
        require(maxStdoutBytes > 0 && maxStderrBytes > 0) { "output caps must be positive" }
        require(maxProcesses > 0) { "maxProcesses must be positive" }
        require(queueWaitMs >= 0) { "queueWaitMs must not be negative" }
        idleMs?.let { require(it > 0L) { "idleMs must be positive when set: $it" } }
    }

    fun deadline(startMs: Long): Long = startMs + totalMs

    fun remainingMs(startMs: Long, nowMs: Long): Long =
        (deadline(startMs) - nowMs).coerceAtLeast(0L)

    fun expired(startMs: Long, nowMs: Long): Boolean = remainingMs(startMs, nowMs) <= 0L

    /** Local ceiling for one step, clamped by the shared deadline. */
    fun clampStepMs(stepMs: Long, startMs: Long, nowMs: Long): Long =
        minOf(stepMs.coerceAtLeast(0L), remainingMs(startMs, nowMs))

    /** A per-command timeout becomes the total budget, other bounds unchanged. */
    fun forCommand(command: String): ExecutionBudget =
        copy(totalMs = ShellTimeoutPolicy.forCommand(command))

    companion object {
        val DEFAULT = ExecutionBudget()
    }
}
