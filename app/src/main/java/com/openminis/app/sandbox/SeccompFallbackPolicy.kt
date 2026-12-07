package com.openminis.app.sandbox

object SeccompFallbackPolicy {

    const val NO_SECCOMP_ENV = "PROOT_NO_SECCOMP"
    const val NO_SECCOMP_VALUE = "1"

    const val EARLY_DEATH_MS = 1_500L

    /** Single source: the four early fatal signals in [ShellTermination]. */
    val RETRYABLE_EXIT_CODES: Set<Int> = ShellTermination.SECCOMP_FATAL_SIGNALS.keys

    fun shouldRetryWithoutSeccomp(
        exitCode: Int?,
        durationMs: Long,
        producedOutput: Boolean,
        alreadyRetried: Boolean,
    ): Boolean {
        if (alreadyRetried) return false
        if (producedOutput) return false
        if (exitCode == null || exitCode !in RETRYABLE_EXIT_CODES) return false
        return durationMs < EARLY_DEATH_MS
    }

    /** Only the four retryable crashes have a name here; 137/143 stay anonymous. */
    fun signalName(exitCode: Int?): String? = ShellTermination.seccompSignalName(exitCode)

    fun retryLogLine(exitCode: Int?, durationMs: Long, what: String): String {
        val sig = signalName(exitCode) ?: "signal"
        return "[proot-retry] detected early $sig (exit=$exitCode) after ${durationMs}ms " +
            "in $what — retrying once with $NO_SECCOMP_ENV=$NO_SECCOMP_VALUE (GH#186)"
    }
}
