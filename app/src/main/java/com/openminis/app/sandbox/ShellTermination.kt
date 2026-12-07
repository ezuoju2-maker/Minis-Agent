package com.openminis.app.sandbox

/**
 * Why a shell command ended. One vocabulary for every execution surface.
 *
 * Before this object the same numbers meant different things in different
 * files: `FreshProcessShell` wrote 124 on timeout, `ShellExecutor` wrote 124
 * on cancellation-timeout, `ExecutionCoordinator` used 130 for "never started",
 * `SeccompFallbackPolicy` owned 132/135/139/159, and `GlobalShellThrottle`
 * returned a `QueueTimedOut` object. Nothing could answer "did the sandbox
 * kill it or did the program fail?" without reading four files.
 *
 * The split that matters for the agent loop is [Termination.supervisorInitiated]:
 * a timeout, cancellation, queue rejection or output cap is *our* decision and
 * is not evidence that the command's logic is wrong; a non-zero exit or a
 * signal is the command's own result.
 */
enum class TerminationReason(val wire: String) {
    SUCCESS("success"),
    EXIT_NONZERO("exit_nonzero"),
    TIMEOUT("timeout"),
    CANCELLED("cancelled"),
    START_REJECTED("start_rejected"),
    OUTPUT_LIMIT("output_limit"),
    SIGNAL("signal"),
    SECCOMP_CRASH("seccomp_crash"),
    UNKNOWN("unknown"),
}

data class Termination(
    val reason: TerminationReason,
    val exitCode: Int?,
    val signalName: String?,
    /** True when the supervisor stopped/rejected it, not the command. */
    val supervisorInitiated: Boolean,
)

object ShellTermination {

    /** GNU timeout(1) convention, also used by FreshProcessShell / ShellExecutor. */
    const val TIMEOUT_EXIT = 124

    /** "fail-closed supervisor" convention (PRoot runtime / Vetto). */
    const val OUTPUT_LIMIT_EXIT = 125

    /** 128 + N means the child died on signal N. */
    const val SIGNAL_BASE = 128

    /** FreshProcessShell.CANCELLED_EXIT — kept as a literal so this object stays pure JVM. */
    const val CANCELLED_EXIT = 130

    /**
     * Early fatal signals that mean the seccomp filter killed the child before
     * it produced anything (GH#186). Kept in one place so the fallback policy,
     * the audit line and the tests cannot drift apart.
     */
    val SECCOMP_FATAL_SIGNALS: Map<Int, String> = linkedMapOf(
        132 to "SIGILL",   // 128 + 4
        135 to "SIGBUS",   // 128 + 7
        139 to "SIGSEGV",  // 128 + 11
        159 to "SIGSYS",   // 128 + 31
    )

    private val COMMON_SIGNALS: Map<Int, String> = mapOf(
        1 to "SIGHUP", 2 to "SIGINT", 3 to "SIGQUIT", 4 to "SIGILL",
        6 to "SIGABRT", 7 to "SIGBUS", 9 to "SIGKILL", 11 to "SIGSEGV",
        13 to "SIGPIPE", 15 to "SIGTERM", 31 to "SIGSYS",
    )

    /** General 128+N name, used for classification and the audit line. */
    fun genericSignalName(exitCode: Int?): String? {
        val code = exitCode ?: return null
        if (code <= SIGNAL_BASE) return null
        val n = code - SIGNAL_BASE
        return COMMON_SIGNALS[n] ?: "SIG$n"
    }

    /** Only the four retryable seccomp crashes have a name in the fallback policy. */
    fun seccompSignalName(exitCode: Int?): String? =
        exitCode?.let { SECCOMP_FATAL_SIGNALS[it] }

    fun isSeccompFatalSignal(exitCode: Int?): Boolean =
        exitCode != null && SECCOMP_FATAL_SIGNALS.containsKey(exitCode)

    /**
     * Explicit flags win over the numeric code: a timed-out run must not be
     * relabelled `SUCCESS` just because the process happened to return 0 while
     * being killed.
     */
    fun classify(
        exitCode: Int?,
        timedOut: Boolean = false,
        cancelled: Boolean = false,
        startRejected: Boolean = false,
        outputLimitHit: Boolean = false,
    ): Termination {
        if (startRejected) return Termination(TerminationReason.START_REJECTED, exitCode, null, true)
        if (cancelled) {
            return Termination(TerminationReason.CANCELLED, exitCode, genericSignalName(exitCode), true)
        }
        if (timedOut) return Termination(TerminationReason.TIMEOUT, exitCode ?: TIMEOUT_EXIT, null, true)
        if (outputLimitHit) {
            return Termination(TerminationReason.OUTPUT_LIMIT, exitCode ?: OUTPUT_LIMIT_EXIT, null, true)
        }
        val code = exitCode ?: return Termination(TerminationReason.UNKNOWN, null, null, false)
        return when {
            code == 0 -> Termination(TerminationReason.SUCCESS, 0, null, false)
            code == TIMEOUT_EXIT -> Termination(TerminationReason.TIMEOUT, TIMEOUT_EXIT, null, true)
            code == OUTPUT_LIMIT_EXIT -> Termination(TerminationReason.OUTPUT_LIMIT, OUTPUT_LIMIT_EXIT, null, true)
            code > SIGNAL_BASE && isSeccompFatalSignal(code) ->
                Termination(TerminationReason.SECCOMP_CRASH, code, seccompSignalName(code), false)
            code > SIGNAL_BASE ->
                Termination(TerminationReason.SIGNAL, code, genericSignalName(code), false)
            code < 0 -> Termination(TerminationReason.UNKNOWN, code, null, false)
            else -> Termination(TerminationReason.EXIT_NONZERO, code, null, false)
        }
    }

}
