package com.openminis.app.sandbox

import com.openminis.app.observability.TraceRedaction

/**
 * One structured, single-line record per shell execution.
 *
 * Deliberately takes **no command text, no arguments, no environment values
 * and no output content**: those are exactly the fields a production trace
 * would leak into an eval dataset. Only the executable name and bounded
 * numeric/structural metadata are kept, which is enough to answer "what ran,
 * why did it stop, how much did it write". File paths and executable names
 * stay visible because they are required for an actionable run report.
 *
 * `traceId` / `spanId` link the line to the `RunTrace` span tree;
 * they are correlation pointers, never identities.
 */
object SandboxAuditLine {

    const val EVENT = "sandbox_exec"

    fun build(
        executable: String,
        strategy: String,
        termination: Termination,
        durationMs: Long,
        traceId: String? = null,
        spanId: String? = null,
        sessionId: String? = null,
        backend: String = "proot",
        queuedMs: Long = 0L,
        stdout: StreamStats? = null,
        stderr: StreamStats? = null,
        seccompFallback: Boolean = false,
        resource: String? = null,
    ): String = buildString(320) {
        append("{\"event\":\"").append(EVENT).append('"')
        append(",\"trace_id\":").append(nullable(traceId))
        append(",\"span_id\":").append(nullable(spanId))
        append(",\"session_id\":").append(nullable(sessionId))
        append(",\"executable\":\"").append(esc(TraceRedaction.safeText(executable).take(96))).append('"')
        append(",\"strategy\":\"").append(esc(TraceRedaction.safeText(strategy).take(32))).append('"')
        append(",\"backend\":\"").append(esc(TraceRedaction.safeText(backend).take(32))).append('"')
        append(",\"exit_code\":").append(termination.exitCode?.toString() ?: "null")
        append(",\"termination\":\"").append(termination.reason.wire).append('"')
        append(",\"supervisor_initiated\":").append(termination.supervisorInitiated)
        append(",\"signal\":").append(nullable(termination.signalName))
        append(",\"duration_ms\":").append(durationMs.coerceAtLeast(0L))
        append(",\"queued_ms\":").append(queuedMs.coerceAtLeast(0L))
        append(",\"seccomp_fallback\":").append(seccompFallback)
        append(",\"stdout\":").append(stream(stdout))
        append(",\"stderr\":").append(stream(stderr))
        append(",\"resource\":").append(resource ?: "null")
        append('}')
    }

    private fun stream(s: StreamStats?): String = if (s == null) "null" else buildString(96) {
        append("{\"total_bytes\":").append(s.totalBytes)
        append(",\"kept_bytes\":").append(s.keptBytes)
        append(",\"dropped_bytes\":").append(s.droppedBytes)
        append(",\"truncated\":").append(s.truncated)
        append(",\"cap_bytes\":").append(s.capBytes)
        append(",\"utf8_valid\":").append(s.utf8Valid)
        append('}')
    }

    private fun nullable(value: String?): String =
        if (value == null) "null" else "\"" + esc(value.take(64)) + "\""

    private fun esc(text: String): String {
        val sb = StringBuilder(text.length + 8)
        for (c in text) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c == '\n' -> sb.append("\\n")
                c == '\r' -> sb.append("\\r")
                c == '\t' -> sb.append("\\t")
                c < ' ' -> sb.append("\\u").append(String.format("%04x", c.code))
                else -> sb.append(c)
            }
        }
        return sb.toString()
    }
}
