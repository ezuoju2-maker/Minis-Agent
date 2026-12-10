package com.openminis.app.sandbox

import com.openminis.app.observability.RunTraceCollector
import com.openminis.app.observability.TraceEvent
import com.openminis.app.observability.TraceIds
import com.openminis.app.observability.TraceLog
import com.openminis.app.observability.TraceRedaction

/**
 * Turns one shell execution into a live audit record .
 *
 * Before this, `SandboxAuditLine` was a pure builder with no call site: the
 * line existed in tests and in docs but was never written, and no sandbox
 * event ever reached the run trace. This object is the emission boundary:
 *
 *  1. classify the exit with the single `ShellTermination` vocabulary;
 *  2. build the redacted `SandboxAuditLine` NDJSON (no command text, no
 *     arguments, no environment values, no output content);
 *  3. emit one `sandbox` event into `TraceLog`, which the live
 *     `RunTraceCollector` lifts into a real SANDBOX span;
 *  4. optionally correlate `trace_id` / `span_id` with that live collector.
 *
 * Pure JVM. The default [emit] sink is `TraceLog.shared`, so production feeds
 * both `events.jsonl` and the live span tree; tests pass their own `TraceLog`.
 */
object SandboxRunAudit {

    const val TAG = "sandbox-audit"
    const val STRATEGY_FRESH = "fresh_process"
    const val STRATEGY_WARM = "warm_shell"

    /** Structured facts only. Deliberately no command line, argv, env or output. */
    data class Facts(
        val executable: String,
        val strategy: String,
        val exitCode: Int?,
        val durationMs: Long,
        val queuedMs: Long = 0L,
        val seccompFallback: Boolean = false,
        val timedOut: Boolean = false,
        val cancelled: Boolean = false,
        val startRejected: Boolean = false,
        val outputLimitHit: Boolean = false,
        val stdout: StreamStats? = null,
        val stderr: StreamStats? = null,
        val traceId: String? = null,
        val spanId: String? = null,
        val sessionId: String? = null,
        val backend: String = "proot",
        val resource: String? = null,
    )

    data class Report(
        val termination: Termination,
        val auditLine: String,
        val traceEvent: TraceEvent? = null,
    ) {
        val ok: Boolean get() = termination.reason == TerminationReason.SUCCESS
    }

    fun build(f: Facts): Report {
        val termination = ShellTermination.classify(
            exitCode = f.exitCode,
            timedOut = f.timedOut,
            cancelled = f.cancelled,
            startRejected = f.startRejected,
            outputLimitHit = f.outputLimitHit,
        )
        val line = SandboxAuditLine.build(
            executable = f.executable,
            strategy = f.strategy,
            termination = termination,
            durationMs = f.durationMs,
            traceId = f.traceId,
            spanId = f.spanId,
            sessionId = f.sessionId?.let { TraceRedaction.safeText(it).take(64) },
            backend = f.backend,
            queuedMs = f.queuedMs,
            stdout = f.stdout,
            stderr = f.stderr,
            seccompFallback = f.seccompFallback,
            resource = f.resource,
        )
        return Report(termination, line)
    }

    fun emit(f: Facts, log: TraceLog = TraceLog.shared): Report {
        val report = build(f)
        // Board 05: publish the *full* structured line before the TraceEvent is
        // dispatched, so the installEventSink writer can chain its digest and
        // runtime facts instead of only a thin TraceEvent summary.
        SandboxChainBridge.publish(report.auditLine)
        val event = log.emit(
            turn = 0,
            kind = "sandbox",
            name = TraceRedaction.safeText(f.executable).take(64),
            durationMs = f.durationMs.coerceAtLeast(0L),
            ok = report.ok,
            summary = report.termination.reason.wire,
        )
        return report.copy(traceEvent = event)
    }

    /**
     * Correlation pointers from the live collector, never identities.
     * Passing a collector explicitly keeps the pure-JVM tests free of global
     * state; production uses the default.
     */
    fun correlate(
        collector: RunTraceCollector? = TraceLog.liveCollector(),
    ): Pair<String?, String?> =
        collector?.let { it.traceId to TraceIds.newSpanId() } ?: (null to null)

    /**
     * Extract only the executable token from a command line. Leading
     * `VAR=value` assignments are environment, not an executable, and are
     * skipped so a secret can never become the `executable` field. Arguments,
     * shell operators and the rest of the line are never returned.
     */
    fun executableNameOf(commandLine: String): String {
        val token = commandLine.trim()
            .split(Regex("\\s+"))
            .map { it.trim().trim('\'', '"') }
            .firstOrNull { it.isNotEmpty() && !it.contains('=') }
            ?: return "shell"
        val safe = TraceRedaction.safeText(token).take(96)
        return safe.ifBlank { "shell" }
    }
}
