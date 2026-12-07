package com.openminis.app.sandbox

import com.openminis.app.observability.TraceLog

/**
 * One completed execution -> one redacted audit line -> one live SANDBOX span.
 *
 * Before board 13 `SandboxAuditLine` was a pure builder with no caller and
 * `ExecutionBudget` was a contract that no runtime clock consumed. This object
 * is the bridge: it assembles the facts, asks the shared [ShellTermination]
 * vocabulary why the run ended, emits the full line, and records a short
 * `TraceLog` event so the board-11 live collector produces a real SANDBOX
 * child span. `AppLogger` writes the complete line at the call site.
 *
 * The facts deliberately carry no command text, arguments, environment values
 * or output content. Only `argv[0]` survives as the executable name.
 */
object SandboxRunAudit {

    const val FRESH = "fresh_process"
    const val WARM = "warm_shell"

    data class Facts(
        val sessionId: String,
        val strategy: String,
        val executable: String,
        val exitCode: Int,
        val durationMs: Long,
        val queuedMs: Long = 0L,
        val seccompFallback: Boolean = false,
        val stdout: StreamStats? = null,
        val stderr: StreamStats? = null,
        val timedOut: Boolean = false,
        val cancelled: Boolean = false,
        val startRejected: Boolean = false,
        val outputLimitHit: Boolean = false,
        val traceId: String? = null,
        val spanId: String? = null,
        val backend: String = "proot",
    ) {
        val termination: Termination
            get() = ShellTermination.classify(
                exitCode = exitCode,
                timedOut = timedOut,
                cancelled = cancelled,
                startRejected = startRejected,
                outputLimitHit = outputLimitHit,
            )
        val ok: Boolean get() = exitCode == 0 && !timedOut && !cancelled && !startRejected
    }

    /**
     * `argv[0]` only. Leading `VAR=value` assignments are skipped, quotes are
     * stripped, and a path is reduced to its last segment so a session mount
     * never lands in a trace. Anything empty becomes `sh`.
     */
    fun executableOf(command: String): String {
        val first = command.trim()
            .split(Regex("\\s+"))
            .firstOrNull { it.isNotBlank() && !it.contains('=') }
            ?.trim('"', '\'')
            .orEmpty()
        val name = first.substringAfterLast('/').ifBlank { "sh" }
        return name.take(96)
    }

    fun build(facts: Facts): String = SandboxAuditLine.build(
        executable = facts.executable,
        strategy = facts.strategy,
        termination = facts.termination,
        durationMs = facts.durationMs,
        traceId = facts.traceId,
        spanId = facts.spanId,
        sessionId = facts.sessionId,
        backend = facts.backend,
        queuedMs = facts.queuedMs,
        stdout = facts.stdout,
        stderr = facts.stderr,
        seccompFallback = facts.seccompFallback,
    )

    /**
     * Build the line, record a short SANDBOX event for the live span tree, and
     * return the full line for the caller to log. The trace id comes from the
     * installed live collector; it is a correlation pointer, never an identity.
     */
    fun emit(facts: Facts): String {
        val line = build(facts)
        TraceLog.record(
            kind = "sandbox",
            name = facts.executable,
            durationMs = facts.durationMs,
            ok = facts.ok,
            summary = facts.termination.reason.wire,
        )
        return line
    }
}
